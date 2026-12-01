package com.historytalk.service.gamification;

import com.historytalk.dto.gamification.CreateTierRequest;
import com.historytalk.dto.gamification.TierResponse;
import com.historytalk.dto.gamification.UpdateTierFeaturesRequest;
import com.historytalk.entity.enums.FeatureCode;
import com.historytalk.entity.payment.Tier;
import com.historytalk.entity.payment.TierPlan;
import com.historytalk.exception.DataConflictException;
import com.historytalk.exception.InvalidRequestException;
import com.historytalk.exception.ResourceNotFoundException;
import com.historytalk.repository.payment.TierPlanRepository;
import com.historytalk.repository.payment.TierRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TierServiceImplTest {

    @Mock
    private TierRepository tierRepository;

    @Mock
    private TierPlanRepository tierPlanRepository;

    @InjectMocks
    private TierServiceImpl tierService;

    private static UUID id(int n) {
        return UUID.fromString("00000000-0000-0000-0000-00000000000" + n);
    }

    @Test
    @DisplayName("seed creates three tiers and four plans with fixed ids")
    @SuppressWarnings("unchecked")
    void seedCreatesThreeTiersAndFourPlansWithFixedIds() {
        when(tierRepository.count()).thenReturn(0L);

        tierService.seedDefaultTiers();

        ArgumentCaptor<List<Tier>> tiers = ArgumentCaptor.forClass(List.class);
        verify(tierRepository).saveAll(tiers.capture());
        assertThat(tiers.getValue()).extracting(Tier::getTierId).containsExactly(id(1), id(2), id(3));
        assertThat(tiers.getValue()).extracting(Tier::getCode).containsExactly("FREE", "PLUS", "PRO");
        assertThat(tiers.getValue()).extracting(Tier::getLevel).containsExactly(0, 1, 2);
        assertThat(tiers.getValue()).extracting(Tier::getDailyToken).containsExactly(1500, 5000, 10000);

        ArgumentCaptor<List<TierPlan>> plans = ArgumentCaptor.forClass(List.class);
        verify(tierPlanRepository).saveAll(plans.capture());
        assertThat(plans.getValue()).extracting(TierPlan::getPlanId).containsExactly(id(2), id(3), id(4), id(5));
        assertThat(plans.getValue()).extracting(p -> p.getTier().getCode())
                .containsExactly("PLUS", "PRO", "PLUS", "PRO");
        assertThat(plans.getValue()).extracting(TierPlan::getDurationMonths).containsExactly(1, 1, 12, 12);
        assertThat(plans.getValue()).extracting(TierPlan::getPrice).containsExactly(49000, 99000, 499000, 999000);
    }

    @Test
    @DisplayName("getAllTiers and getTierById return mapped tier responses")
    void getAllTiersAndGetById_Success() {
        UUID tierId = UUID.randomUUID();
        Tier tier = Tier.builder()
                .tierId(tierId)
                .code("PLUS")
                .title("plus")
                .level(1)
                .dailyToken(5000)
                .isActive(true)
                .build();

        when(tierRepository.findAllNotDeletedWithPlans()).thenReturn(List.of(tier));
        when(tierRepository.findNotDeletedWithPlansById(tierId)).thenReturn(Optional.of(tier));

        List<TierResponse> all = tierService.getAllTiers();
        TierResponse single = tierService.getTierById(tierId.toString());

        assertThat(all).hasSize(1);
        assertThat(single.getTitle()).isEqualTo("plus");
        assertThat(single.getCode()).isEqualTo("PLUS");
        assertThat(single.getLevel()).isEqualTo(1);
        assertThat(single.getDailyToken()).isEqualTo(5000);
        assertThat(single.getPlans()).isEmpty();
    }

    @Test
    @DisplayName("seed gives default features to each tier")
    @SuppressWarnings("unchecked")
    void seedGivesDefaultFeatures() {
        when(tierRepository.count()).thenReturn(0L);

        tierService.seedDefaultTiers();

        ArgumentCaptor<List<Tier>> tiers = ArgumentCaptor.forClass(List.class);
        verify(tierRepository).saveAll(tiers.capture());
        Tier free = tiers.getValue().get(0);
        Tier plus = tiers.getValue().get(1);
        Tier pro = tiers.getValue().get(2);
        assertThat(free.getFeatures()).containsExactlyInAnyOrder(
                FeatureCode.VIDEO, FeatureCode.CHAT, FeatureCode.QUIZ, FeatureCode.MAP);
        assertThat(plus.getFeatures()).containsExactlyInAnyOrder(
                FeatureCode.VIDEO, FeatureCode.VISUAL_NOVEL, FeatureCode.CHAT,
                FeatureCode.VOICE, FeatureCode.QUIZ, FeatureCode.MAP);
        assertThat(pro.getFeatures()).containsExactlyInAnyOrder(FeatureCode.values());
    }

    @Test
    @DisplayName("tier response lists features in catalog order")
    void tierResponseListsFeaturesInCatalogOrder() {
        UUID tierId = UUID.randomUUID();
        Tier pro = Tier.builder().tierId(tierId).code("PRO").title("pro").level(2).dailyToken(10000)
                .isActive(true).build();
        pro.setFeatures(new java.util.HashSet<>(List.of(FeatureCode.values())));
        when(tierRepository.findNotDeletedWithPlansById(tierId)).thenReturn(Optional.of(pro));

        TierResponse response = tierService.getTierById(tierId.toString());

        assertThat(response.getFeatures()).containsExactly("VIDEO", "VISUAL_NOVEL", "CHAT", "EXAM",
                "VOICE", "VIDEO_CALL", "QUIZ", "MAP");
    }

    @Test
    @DisplayName("createTier, updateTier, and deleteTier manage subscription catalog")
    void createUpdateAndDeleteTier_Success() {
        UUID tierId = UUID.randomUUID();
        CreateTierRequest createReq = new CreateTierRequest("PRO", "pro", 2, 10000, true);

        when(tierRepository.save(any(Tier.class))).thenAnswer(inv -> {
            Tier t = inv.getArgument(0);
            if (t.getTierId() == null) {
                t.setTierId(tierId);
            }
            return t;
        });

        TierResponse created = tierService.createTier(createReq);
        assertThat(created.getTitle()).isEqualTo("pro");
        assertThat(created.getCode()).isEqualTo("PRO");
        assertThat(created.getLevel()).isEqualTo(2);

        Tier existing = Tier.builder()
                .tierId(tierId)
                .code("PRO")
                .title("pro")
                .level(2)
                .dailyToken(10000)
                .isActive(true)
                .build();
        when(tierRepository.findNotDeletedWithPlansById(tierId)).thenReturn(Optional.of(existing));

        CreateTierRequest updateReq = new CreateTierRequest("PRO", "pro-max", 2, 12000, false);
        TierResponse updated = tierService.updateTier(tierId.toString(), updateReq);
        assertThat(updated.getTitle()).isEqualTo("pro-max");
        assertThat(updated.getDailyToken()).isEqualTo(12000);
        assertThat(updated.getIsActive()).isFalse();

        tierService.deleteTier(tierId.toString());
        verify(tierRepository, org.mockito.Mockito.times(2)).save(existing);
        assertThat(existing.getDeletedAt()).isNotNull();
    }

    private Tier freeTier() {
        UUID tierId = UUID.randomUUID();
        Tier free = Tier.builder().tierId(tierId).code("FREE").title("free").level(0).dailyToken(1500).isActive(true).build();
        when(tierRepository.findNotDeletedWithPlansById(tierId)).thenReturn(Optional.of(free));
        return free;
    }

    @Test
    @DisplayName("updateTier refuses changing the FREE tier level")
    void updateTier_freeLevelChangeRefused() {
        Tier free = freeTier();
        assertThatThrownBy(() -> tierService.updateTier(free.getTierId().toString(),
                new CreateTierRequest("FREE", "free", 3, 1500, true)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("gói miễn phí");
    }

    @Test
    @DisplayName("updateTier refuses deactivating the FREE tier")
    void updateTier_freeDeactivateRefused() {
        Tier free = freeTier();
        assertThatThrownBy(() -> tierService.updateTier(free.getTierId().toString(),
                new CreateTierRequest("FREE", "free", 0, 1500, false)))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    @DisplayName("updateTier allows editing the FREE tier daily token")
    void updateTier_freeDailyTokenAllowed() {
        Tier free = freeTier();
        when(tierRepository.save(any(Tier.class))).thenAnswer(inv -> inv.getArgument(0));
        TierResponse r = tierService.updateTier(free.getTierId().toString(),
                new CreateTierRequest("free", "free", 0, 2000, true));
        assertThat(r.getDailyToken()).isEqualTo(2000);
    }

    @Test
    @DisplayName("getTierById throws ResourceNotFoundException when tier does not exist")
    void getTierById_NotFound_ThrowsException() {
        UUID tierId = UUID.randomUUID();
        when(tierRepository.findNotDeletedWithPlansById(tierId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> tierService.getTierById(tierId.toString()))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("createTier refuses a duplicate level")
    void createRejectsDuplicateLevel() {
        when(tierRepository.existsByLevelAndDeletedAtIsNull(2)).thenReturn(true);

        assertThatThrownBy(() -> tierService.createTier(new CreateTierRequest("max", "max", 2, 20000, true)))
                .isInstanceOf(DataConflictException.class);
    }

    @Test
    @DisplayName("createTier uppercases the code and refuses a duplicate code")
    void createUppercasesAndRejectsDuplicateCode() {
        when(tierRepository.existsByCodeAndDeletedAtIsNull("PRO")).thenReturn(true);

        assertThatThrownBy(() -> tierService.createTier(new CreateTierRequest("pro", "pro", 5, 20000, true)))
                .isInstanceOf(DataConflictException.class);
    }

    @Test
    @DisplayName("deleteTier refuses the FREE tier")
    void deleteFreeTierRefused() {
        UUID tierId = UUID.randomUUID();
        Tier free = Tier.builder().tierId(tierId).code("FREE").title("free").level(0).dailyToken(1500).build();
        when(tierRepository.findNotDeletedWithPlansById(tierId)).thenReturn(Optional.of(free));

        assertThatThrownBy(() -> tierService.deleteTier(tierId.toString()))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    @DisplayName("deleteTier soft-deletes the tier together with its plans")
    void deleteTierSoftDeletesItsPlans() {
        UUID tierId = UUID.randomUUID();
        Tier plus = Tier.builder().tierId(tierId).code("PLUS").title("plus").level(1).dailyToken(5000).build();
        TierPlan p1 = TierPlan.builder().planId(UUID.randomUUID()).tier(plus).durationMonths(1).price(49000).build();
        TierPlan p2 = TierPlan.builder().planId(UUID.randomUUID()).tier(plus).durationMonths(12).price(499000).build();
        plus.setPlans(List.of(p1, p2));
        when(tierRepository.findNotDeletedWithPlansById(tierId)).thenReturn(Optional.of(plus));

        tierService.deleteTier(tierId.toString());

        assertThat(plus.getDeletedAt()).isNotNull();
        assertThat(p1.getDeletedAt()).isNotNull();
        assertThat(p2.getDeletedAt()).isNotNull();
        verify(tierRepository).save(plus);
    }

    private static UpdateTierFeaturesRequest featuresRequest(FeatureCode... codes) {
        UpdateTierFeaturesRequest r = new UpdateTierFeaturesRequest();
        EnumSet<FeatureCode> set = EnumSet.noneOf(FeatureCode.class);
        set.addAll(List.of(codes));
        r.setFeatureCodes(set);
        return r;
    }

    private Tier tierWithFeatures(String code, int level, FeatureCode... codes) {
        UUID tierId = UUID.randomUUID();
        Tier t = Tier.builder().tierId(tierId).code(code).title(code.toLowerCase()).level(level)
                .dailyToken(5000).isActive(true).build();
        EnumSet<FeatureCode> set = EnumSet.noneOf(FeatureCode.class);
        set.addAll(List.of(codes));
        t.setFeatures(set);
        when(tierRepository.findNotDeletedWithPlansById(tierId)).thenReturn(Optional.of(t));
        return t;
    }

    @Test
    @DisplayName("updateTierFeatures replaces the feature set")
    void updateTierFeaturesReplacesSet() {
        Tier plus = tierWithFeatures("PLUS", 1, FeatureCode.CHAT, FeatureCode.QUIZ);
        when(tierRepository.save(any(Tier.class))).thenAnswer(inv -> inv.getArgument(0));

        TierResponse r = tierService.updateTierFeatures(plus.getTierId().toString(),
                featuresRequest(FeatureCode.CHAT, FeatureCode.EXAM));

        assertThat(plus.getFeatures()).containsExactlyInAnyOrder(FeatureCode.CHAT, FeatureCode.EXAM);
        assertThat(r.getFeatures()).containsExactly("CHAT", "EXAM");
    }

    @Test
    @DisplayName("updateTierFeatures allows an empty set")
    void updateTierFeaturesAllowsEmpty() {
        Tier plus = tierWithFeatures("PLUS", 1, FeatureCode.CHAT);
        when(tierRepository.save(any(Tier.class))).thenAnswer(inv -> inv.getArgument(0));

        TierResponse r = tierService.updateTierFeatures(plus.getTierId().toString(), featuresRequest());

        assertThat(plus.getFeatures()).isEmpty();
        assertThat(r.getFeatures()).isEmpty();
    }

    @Test
    @DisplayName("updateTierFeatures works on the FREE tier")
    void updateTierFeaturesOnFreeAllowed() {
        Tier free = tierWithFeatures("FREE", 0, FeatureCode.VIDEO);
        when(tierRepository.save(any(Tier.class))).thenAnswer(inv -> inv.getArgument(0));

        tierService.updateTierFeatures(free.getTierId().toString(), featuresRequest(FeatureCode.CHAT));

        assertThat(free.getFeatures()).containsExactly(FeatureCode.CHAT);
        verify(tierRepository).save(free);
    }

    @Test
    @DisplayName("updateTierFeatures refuses a deleted or unknown tier")
    void updateTierFeaturesNotFound() {
        UUID tierId = UUID.randomUUID();
        when(tierRepository.findNotDeletedWithPlansById(tierId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> tierService.updateTierFeatures(tierId.toString(), featuresRequest(FeatureCode.CHAT)))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("createTier stores the requested features")
    void createTierWithFeatures() {
        when(tierRepository.save(any(Tier.class))).thenAnswer(inv -> inv.getArgument(0));
        CreateTierRequest req = new CreateTierRequest("MAX", "max", 5, 20000, true);
        req.setFeatureCodes(EnumSet.of(FeatureCode.VIDEO, FeatureCode.MAP));

        TierResponse r = tierService.createTier(req);

        assertThat(r.getFeatures()).containsExactly("VIDEO", "MAP");
    }

    @Test
    @DisplayName("createTier without featureCodes gives an empty set")
    void createTierWithoutFeatures() {
        when(tierRepository.save(any(Tier.class))).thenAnswer(inv -> inv.getArgument(0));

        TierResponse r = tierService.createTier(new CreateTierRequest("MAX", "max", 5, 20000, true));

        assertThat(r.getFeatures()).isEmpty();
    }

    @Test
    @DisplayName("updateTier with null featureCodes leaves the set unchanged")
    void updateTierNullFeaturesKeepsSet() {
        Tier plus = tierWithFeatures("PLUS", 1, FeatureCode.CHAT, FeatureCode.QUIZ);
        when(tierRepository.save(any(Tier.class))).thenAnswer(inv -> inv.getArgument(0));

        tierService.updateTier(plus.getTierId().toString(), new CreateTierRequest("PLUS", "plus", 1, 5000, true));

        assertThat(plus.getFeatures()).containsExactlyInAnyOrder(FeatureCode.CHAT, FeatureCode.QUIZ);
    }

    @Test
    @DisplayName("updateTier with featureCodes replaces the set")
    void updateTierWithFeaturesReplacesSet() {
        Tier plus = tierWithFeatures("PLUS", 1, FeatureCode.CHAT);
        when(tierRepository.save(any(Tier.class))).thenAnswer(inv -> inv.getArgument(0));
        CreateTierRequest req = new CreateTierRequest("PLUS", "plus", 1, 5000, true);
        req.setFeatureCodes(EnumSet.of(FeatureCode.MAP));

        tierService.updateTier(plus.getTierId().toString(), req);

        assertThat(plus.getFeatures()).containsExactly(FeatureCode.MAP);
    }
}
