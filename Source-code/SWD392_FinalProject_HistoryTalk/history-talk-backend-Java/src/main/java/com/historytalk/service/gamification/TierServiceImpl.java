package com.historytalk.service.gamification;

import com.historytalk.dto.gamification.CreateTierRequest;
import com.historytalk.dto.gamification.TierPlanResponse;
import com.historytalk.dto.gamification.TierResponse;
import com.historytalk.entity.payment.Tier;
import com.historytalk.entity.payment.TierPlan;
import com.historytalk.exception.ResourceNotFoundException;
import com.historytalk.repository.payment.TierPlanRepository;
import com.historytalk.repository.payment.TierRepository;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class TierServiceImpl implements TierService {

    private final TierRepository tierRepository;
    private final TierPlanRepository tierPlanRepository;

    @PostConstruct
    public void seedDefaultTiers() {
        try {
            if (tierRepository.count() == 0) {
                Tier free = seedTier(1, "FREE", "free", 0, 1500);
                Tier plus = seedTier(2, "PLUS", "plus", 1, 5000);
                Tier pro = seedTier(3, "PRO", "pro", 2, 10000);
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
        return tierRepository.findAll().stream()
                .map(this::mapToResponse)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public TierResponse getTierById(String id) {
        Tier tier = tierRepository.findById(UUID.fromString(id))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy gói hội viên: " + id));
        return mapToResponse(tier);
    }

    @Override
    @Transactional
    public TierResponse createTier(CreateTierRequest request) {
        Tier tier = Tier.builder()
                .code(request.getCode())
                .title(request.getTitle())
                .level(request.getLevel())
                .dailyToken(request.getDailyToken())
                .isActive(request.getIsActive() != null ? request.getIsActive() : true)
                .build();
        Tier saved = tierRepository.save(tier);
        return mapToResponse(saved);
    }

    @Override
    @Transactional
    public TierResponse updateTier(String id, CreateTierRequest request) {
        Tier tier = tierRepository.findById(UUID.fromString(id))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy gói hội viên: " + id));
        if (request.getCode() != null && !request.getCode().isBlank()) tier.setCode(request.getCode());
        if (request.getTitle() != null && !request.getTitle().isBlank()) tier.setTitle(request.getTitle());
        if (request.getLevel() != null) tier.setLevel(request.getLevel());
        if (request.getDailyToken() != null) tier.setDailyToken(request.getDailyToken());
        if (request.getIsActive() != null) tier.setIsActive(request.getIsActive());
        Tier saved = tierRepository.save(tier);
        return mapToResponse(saved);
    }

    @Override
    @Transactional
    public void deleteTier(String id) {
        Tier tier = tierRepository.findById(UUID.fromString(id))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy gói hội viên: " + id));
        tierRepository.delete(tier);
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
                .build();
    }
}
