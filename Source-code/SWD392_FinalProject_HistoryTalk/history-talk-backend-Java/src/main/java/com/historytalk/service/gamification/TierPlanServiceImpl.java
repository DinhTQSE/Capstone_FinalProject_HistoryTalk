package com.historytalk.service.gamification;

import com.historytalk.dto.gamification.CreateTierPlanRequest;
import com.historytalk.dto.gamification.TierPlanResponse;
import com.historytalk.entity.payment.Tier;
import com.historytalk.entity.payment.TierPlan;
import com.historytalk.exception.DataConflictException;
import com.historytalk.exception.InvalidRequestException;
import com.historytalk.exception.ResourceNotFoundException;
import com.historytalk.repository.payment.TierPlanRepository;
import com.historytalk.repository.payment.TierRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TierPlanServiceImpl implements TierPlanService {

    private final TierPlanRepository tierPlanRepository;
    private final TierRepository tierRepository;

    @Override
    @Transactional(readOnly = true)
    public List<TierPlanResponse> getAll() {
        return tierPlanRepository.findAllNotDeleted().stream().map(this::toResponse).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public TierPlanResponse getById(String id) {
        return toResponse(findPlan(id));
    }

    @Override
    @Transactional
    public TierPlanResponse create(CreateTierPlanRequest request) {
        validateDuration(request.getDurationMonths());
        Tier tier = findPaidTier(request.getTierId());
        if (tierPlanRepository.existsByTier_TierIdAndDurationMonthsAndDeletedAtIsNull(
                tier.getTierId(), request.getDurationMonths())) {
            throw new DataConflictException("Gói hội viên đã có gói thời hạn " + request.getDurationMonths() + " tháng");
        }
        TierPlan plan = TierPlan.builder()
                .tier(tier)
                .durationMonths(request.getDurationMonths())
                .price(request.getPrice())
                .label(request.getLabel())
                .displayOrder(request.getDisplayOrder() != null ? request.getDisplayOrder() : 0)
                .isActive(request.getIsActive() != null ? request.getIsActive() : true)
                .build();
        return toResponse(tierPlanRepository.save(plan));
    }

    @Override
    @Transactional
    public TierPlanResponse update(String id, CreateTierPlanRequest request) {
        TierPlan plan = findPlan(id);
        validateDuration(request.getDurationMonths());
        Tier tier = findPaidTier(request.getTierId());
        if (tierPlanRepository.existsByTier_TierIdAndDurationMonthsAndDeletedAtIsNullAndPlanIdNot(
                tier.getTierId(), request.getDurationMonths(), plan.getPlanId())) {
            throw new DataConflictException("Gói hội viên đã có gói thời hạn " + request.getDurationMonths() + " tháng");
        }
        plan.setTier(tier);
        plan.setDurationMonths(request.getDurationMonths());
        plan.setPrice(request.getPrice());
        plan.setLabel(request.getLabel());
        if (request.getDisplayOrder() != null) plan.setDisplayOrder(request.getDisplayOrder());
        if (request.getIsActive() != null) plan.setIsActive(request.getIsActive());
        return toResponse(tierPlanRepository.save(plan));
    }

    @Override
    @Transactional
    public void delete(String id) {
        TierPlan plan = findPlan(id);
        plan.setDeletedAt(LocalDateTime.now(ZoneOffset.UTC));
        tierPlanRepository.save(plan);
    }

    private static void validateDuration(Integer months) {
        if (months == null || (months != 1 && months != 12)) {
            throw new InvalidRequestException("Gói thời hạn chỉ được là 1 tháng hoặc 12 tháng");
        }
    }

    private TierPlan findPlan(String id) {
        return tierPlanRepository.findById(UUID.fromString(id))
                .filter(p -> p.getDeletedAt() == null)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy gói thời hạn: " + id));
    }

    private Tier findPaidTier(UUID tierId) {
        Tier tier = tierRepository.findById(tierId)
                .filter(t -> t.getDeletedAt() == null)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy gói hội viên: " + tierId));
        if ("FREE".equalsIgnoreCase(tier.getCode()) || !tier.isPaid()) {
            throw new InvalidRequestException("Gói miễn phí không có gói thời hạn");
        }
        return tier;
    }

    private TierPlanResponse toResponse(TierPlan p) {
        return TierPlanResponse.builder()
                .planId(p.getPlanId())
                .tierId(p.getTier().getTierId())
                .durationMonths(p.getDurationMonths())
                .price(p.getPrice())
                .label(p.getLabel())
                .displayOrder(p.getDisplayOrder())
                .isActive(p.getIsActive())
                .build();
    }
}
