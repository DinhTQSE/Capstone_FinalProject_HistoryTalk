package com.historytalk.service.gamification;

import com.historytalk.dto.gamification.CreateTierRequest;
import com.historytalk.dto.gamification.TierPlanResponse;
import com.historytalk.dto.gamification.FeatureResponse;
import com.historytalk.dto.gamification.TierResponse;
import com.historytalk.dto.gamification.UpdateTierFeaturesRequest;
import com.historytalk.entity.enums.FeatureCode;
import com.historytalk.entity.payment.Tier;
import com.historytalk.entity.payment.TierPlan;
import com.historytalk.exception.DataConflictException;
import com.historytalk.exception.InvalidRequestException;
import com.historytalk.exception.ResourceNotFoundException;
import com.historytalk.repository.payment.FeatureRepository;
import com.historytalk.repository.payment.TierPlanRepository;
import com.historytalk.repository.payment.TierRepository;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class TierServiceImpl implements TierService {

    private final TierRepository tierRepository;
    private final TierPlanRepository tierPlanRepository;
    private final FeatureRepository featureRepository;

    @PostConstruct
    public void seedDefaultTiers() {
        try {
            if (tierRepository.count() == 0) {
                Tier free = seedTier(1, "FREE", "free", 0, 1500);
                Tier plus = seedTier(2, "PLUS", "plus", 1, 5000);
                Tier pro = seedTier(3, "PRO", "pro", 2, 10000);
                free.setFeatures(EnumSet.of(FeatureCode.VIDEO, FeatureCode.CHAT, FeatureCode.QUIZ, FeatureCode.MAP));
                plus.setFeatures(EnumSet.of(FeatureCode.VIDEO, FeatureCode.VISUAL_NOVEL, FeatureCode.CHAT,
                        FeatureCode.VOICE, FeatureCode.QUIZ, FeatureCode.MAP));
                pro.setFeatures(EnumSet.allOf(FeatureCode.class));
                tierRepository.saveAll(List.of(free, plus, pro));
                tierPlanRepository.saveAll(List.of(
                        seedPlan(2, plus, 1, 49000),
                        seedPlan(3, pro, 1, 99000),
                        seedPlan(4, plus, 12, 499000),
                        seedPlan(5, pro, 12, 999000)
                ));
                log.info("Default tiers (FREE, PLUS, PRO) and 4 plans seeded successfully");
            }
        } catch (Exception e) {
            log.warn("Failed to seed default tiers: {}", e.getMessage());
        }
    }

    private static UUID seedId(int n) {
        return UUID.fromString("00000000-0000-0000-0000-00000000000" + n);
    }

    private static Tier seedTier(int n, String code, String title, int level, int dailyToken) {
        return Tier.builder()
                .tierId(seedId(n))
                .code(code)
                .title(title)
                .level(level)
                .dailyToken(dailyToken)
                .isActive(true)
                .build();
    }

    private static TierPlan seedPlan(int n, Tier tier, int months, int price) {
        return TierPlan.builder()
                .planId(seedId(n))
                .tier(tier)
                .durationMonths(months)
                .price(price)
                .displayOrder(months)
                .isActive(true)
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public List<TierResponse> getAllTiers() {
        return tierRepository.findAllNotDeletedWithPlans().stream()
                .map(this::mapToResponse)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public TierResponse getTierById(String id) {
        return mapToResponse(findTier(id));
    }

    @Override
    @Transactional
    public TierResponse createTier(CreateTierRequest request) {
        String code = request.getCode().trim().toUpperCase();
        if (tierRepository.existsByCodeAndDeletedAtIsNull(code)) {
            throw new DataConflictException("Mã gói hội viên đã tồn tại: " + code);
        }
        if (tierRepository.existsByLevelAndDeletedAtIsNull(request.getLevel())) {
            throw new DataConflictException("Cấp độ gói hội viên đã tồn tại: " + request.getLevel());
        }
        Tier tier = Tier.builder()
                .code(code)
                .title(request.getTitle())
                .level(request.getLevel())
                .dailyToken(request.getDailyToken())
                .isActive(request.getIsActive() != null ? request.getIsActive() : true)
                .build();
        tier.setFeatures(copyOf(request.getFeatureCodes()));
        Tier saved = tierRepository.save(tier);
        return mapToResponse(saved);
    }

    @Override
    @Transactional
    public TierResponse updateTier(String id, CreateTierRequest request) {
        Tier tier = findTier(id);
        if ("FREE".equals(tier.getCode())) {
            boolean codeChanged = request.getCode() != null && !request.getCode().isBlank()
                    && !"FREE".equals(request.getCode().trim().toUpperCase());
            boolean levelChanged = request.getLevel() != null && request.getLevel() != 0;
            boolean deactivated = Boolean.FALSE.equals(request.getIsActive());
            if (codeChanged || levelChanged || deactivated) {
                throw new InvalidRequestException("Không thể thay đổi mã, cấp độ hoặc tắt gói miễn phí");
            }
        }
        if (request.getCode() != null && !request.getCode().isBlank()) {
            String code = request.getCode().trim().toUpperCase();
            if (tierRepository.existsByCodeAndDeletedAtIsNullAndTierIdNot(code, tier.getTierId())) {
                throw new DataConflictException("Mã gói hội viên đã tồn tại: " + code);
            }
            tier.setCode(code);
        }
        if (request.getLevel() != null) {
            if (tierRepository.existsByLevelAndDeletedAtIsNullAndTierIdNot(request.getLevel(), tier.getTierId())) {
                throw new DataConflictException("Cấp độ gói hội viên đã tồn tại: " + request.getLevel());
            }
            tier.setLevel(request.getLevel());
        }
        if (request.getTitle() != null && !request.getTitle().isBlank()) tier.setTitle(request.getTitle());
        if (request.getDailyToken() != null) tier.setDailyToken(request.getDailyToken());
        if (request.getIsActive() != null) tier.setIsActive(request.getIsActive());
        if (request.getFeatureCodes() != null) tier.setFeatures(copyOf(request.getFeatureCodes()));
        Tier saved = tierRepository.save(tier);
        return mapToResponse(saved);
    }

    @Override
    @Transactional
    public void deleteTier(String id) {
        Tier tier = findTier(id);
        if ("FREE".equalsIgnoreCase(tier.getCode())) {
            throw new InvalidRequestException("Không thể xóa gói miễn phí");
        }
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        if (tier.getPlans() != null) {
            tier.getPlans().stream()
                    .filter(p -> p.getDeletedAt() == null)
                    .forEach(p -> p.setDeletedAt(now));
        }
        tier.setDeletedAt(now);
        tierRepository.save(tier);
    }

    @Override
    @Transactional
    public TierResponse updateTierFeatures(String id, UpdateTierFeaturesRequest request) {
        Tier tier = findTier(id);
        tier.setFeatures(copyOf(request.getFeatureCodes()));
        return mapToResponse(tierRepository.save(tier));
    }

    @Override
    @Transactional(readOnly = true)
    public List<FeatureResponse> getFeatureCatalog() {
        return featureRepository.findAllByOrderByDisplayOrderAsc().stream()
                .map(f -> FeatureResponse.builder()
                        .code(f.getCode())
                        .name(f.getName())
                        .description(f.getDescription())
                        .displayOrder(f.getDisplayOrder())
                        .build())
                .toList();
    }

    private static Set<FeatureCode> copyOf(Set<FeatureCode> codes) {
        Set<FeatureCode> copy = EnumSet.noneOf(FeatureCode.class);
        if (codes != null) copy.addAll(codes);
        return copy;
    }

    private Tier findTier(String id) {
        return tierRepository.findNotDeletedWithPlansById(UUID.fromString(id))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy gói hội viên: " + id));
    }

    private TierResponse mapToResponse(Tier t) {
        List<TierPlanResponse> plans = t.getPlans() == null ? List.of() : t.getPlans().stream()
                .filter(p -> p.getDeletedAt() == null)
                .map(p -> TierPlanResponse.builder()
                        .planId(p.getPlanId())
                        .tierId(t.getTierId())
                        .durationMonths(p.getDurationMonths())
                        .price(p.getPrice())
                        .label(p.getLabel())
                        .displayOrder(p.getDisplayOrder())
                        .isActive(p.getIsActive())
                        .build())
                .toList();
        return TierResponse.builder()
                .tierId(t.getTierId())
                .code(t.getCode())
                .title(t.getTitle())
                .level(t.getLevel())
                .dailyToken(t.getDailyToken())
                .isActive(t.getIsActive())
                .plans(plans)
                .features(featureCodes(t.getFeatures()))
                .build();
    }

    /** Feature codes in FeatureCode declaration order (the catalog order). */
    public static List<String> featureCodes(Set<FeatureCode> features) {
        if (features == null || features.isEmpty()) return List.of();
        return Arrays.stream(FeatureCode.values())
                .filter(features::contains)
                .map(Enum::name)
                .toList();
    }
}
