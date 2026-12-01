package com.historytalk.service.gamification;

import com.historytalk.dto.gamification.CreateTierPlanRequest;
import com.historytalk.dto.gamification.TierPlanResponse;
import com.historytalk.entity.payment.Tier;
import com.historytalk.entity.payment.TierPlan;
import com.historytalk.exception.DataConflictException;
import com.historytalk.exception.InvalidRequestException;
import com.historytalk.repository.payment.TierPlanRepository;
import com.historytalk.repository.payment.TierRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TierPlanServiceImplTest {

    @Mock
    private TierRepository tierRepository;

    @Mock
    private TierPlanRepository tierPlanRepository;

    @InjectMocks
    private TierPlanServiceImpl service;

    private static Tier tier(String code, int level) {
        return Tier.builder().tierId(UUID.randomUUID()).code(code).title(code.toLowerCase())
                .level(level).dailyToken(5000).isActive(true).build();
    }

    private static CreateTierPlanRequest request(UUID tierId, int months, int price) {
        CreateTierPlanRequest r = new CreateTierPlanRequest();
        r.setTierId(tierId);
        r.setDurationMonths(months);
        r.setPrice(price);
        return r;
    }

    @Test
    @DisplayName("a plan under the free tier is refused")
    void planForFreeTierRefused() {
        Tier free = tier("FREE", 0);
        when(tierRepository.findById(free.getTierId())).thenReturn(Optional.of(free));

        assertThatThrownBy(() -> service.create(request(free.getTierId(), 1, 1000)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessage("Gói miễn phí không có gói thời hạn");
    }

    @Test
    @DisplayName("a duplicate (tier, duration) is refused")
    void duplicateDurationRefused() {
        Tier plus = tier("PLUS", 1);
        when(tierRepository.findById(plus.getTierId())).thenReturn(Optional.of(plus));
        when(tierPlanRepository.existsByTier_TierIdAndDurationMonthsAndDeletedAtIsNull(plus.getTierId(), 12))
                .thenReturn(true);

        assertThatThrownBy(() -> service.create(request(plus.getTierId(), 12, 499000)))
                .isInstanceOf(DataConflictException.class);
    }

    @Test
    @DisplayName("create saves the plan under its tier")
    void createSavesPlanUnderTier() {
        Tier pro = tier("PRO", 2);
        when(tierRepository.findById(pro.getTierId())).thenReturn(Optional.of(pro));
        when(tierPlanRepository.save(any(TierPlan.class))).thenAnswer(inv -> {
            TierPlan p = inv.getArgument(0);
            p.setPlanId(UUID.randomUUID());
            return p;
        });

        TierPlanResponse response = service.create(request(pro.getTierId(), 12, 549_000));

        ArgumentCaptor<TierPlan> saved = ArgumentCaptor.forClass(TierPlan.class);
        verify(tierPlanRepository).save(saved.capture());
        assertThat(saved.getValue().getTier()).isSameAs(pro);
        assertThat(saved.getValue().getDurationMonths()).isEqualTo(12);
        assertThat(saved.getValue().getPrice()).isEqualTo(549_000);
        assertThat(saved.getValue().getDisplayOrder()).isZero();
        assertThat(saved.getValue().getIsActive()).isTrue();
        assertThat(response.getTierId()).isEqualTo(pro.getTierId());
        assertThat(response.getPrice()).isEqualTo(549_000);
    }

    @Test
    @DisplayName("plan duration must be 1 or 12 months")
    void planDurationMustBeOneOrTwelve() {
        Tier plus = tier("PLUS", 1);
        when(tierRepository.findById(plus.getTierId())).thenReturn(Optional.of(plus));
        when(tierPlanRepository.save(any(TierPlan.class))).thenAnswer(inv -> inv.getArgument(0));

        assertThatThrownBy(() -> service.create(request(plus.getTierId(), 6, 100000)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessage("Gói thời hạn chỉ được là 1 tháng hoặc 12 tháng");
        assertThat(service.create(request(plus.getTierId(), 1, 49000)).getDurationMonths()).isEqualTo(1);
        assertThat(service.create(request(plus.getTierId(), 12, 499000)).getDurationMonths()).isEqualTo(12);
    }

    @Test
    @DisplayName("update also enforces the 1 or 12 month rule")
    void updateEnforcesDurationRule() {
        Tier plus = tier("PLUS", 1);
        TierPlan plan = TierPlan.builder().planId(UUID.randomUUID()).tier(plus).durationMonths(1).price(49000).build();
        when(tierPlanRepository.findById(plan.getPlanId())).thenReturn(Optional.of(plan));
        assertThatThrownBy(() -> service.update(plan.getPlanId().toString(), request(plus.getTierId(), 3, 100000)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("1 tháng hoặc 12 tháng");
    }
}
