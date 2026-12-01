package com.historytalk.service.payment;

import com.historytalk.entity.enums.FeatureCode;
import com.historytalk.entity.enums.UserRole;
import com.historytalk.entity.payment.Tier;
import com.historytalk.entity.payment.UserTier;
import com.historytalk.entity.user.User;
import com.historytalk.exception.FeatureLockedException;
import com.historytalk.repository.UserRepository;
import com.historytalk.repository.payment.TierRepository;
import com.historytalk.repository.payment.UserTierRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.EnumSet;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FeatureAccessServiceTest {

    @Mock private UserRepository userRepository;
    @Mock private UserTierRepository userTierRepository;
    @Mock private TierRepository tierRepository;
    @InjectMocks private FeatureAccessService service;

    private final UUID uid = UUID.randomUUID();

    private void user(UserRole role) {
        when(userRepository.findById(uid)).thenReturn(Optional.of(User.builder().uid(uid).role(role).build()));
    }

    private Tier tier(FeatureCode... codes) {
        Tier t = Tier.builder().tierId(UUID.randomUUID()).title("t").build();
        t.setFeatures(EnumSet.copyOf(java.util.List.of(codes)));
        return t;
    }

    @Test
    void customerGetsCurrentTierFeatures() {
        user(UserRole.CUSTOMER);
        Tier plus = tier(FeatureCode.CHAT, FeatureCode.VOICE);
        when(userTierRepository.findCurrentActiveByUid(any(), any()))
                .thenReturn(Optional.of(UserTier.builder().tier(plus).build()));

        assertThat(service.featuresOf(uid)).containsExactlyInAnyOrder(FeatureCode.CHAT, FeatureCode.VOICE);
    }

    @Test
    void customerWithoutRowGetsFree() {
        user(UserRole.CUSTOMER);
        when(userTierRepository.findCurrentActiveByUid(any(), any())).thenReturn(Optional.empty());
        when(tierRepository.findByCodeAndIsActiveTrueAndDeletedAtIsNull("FREE"))
                .thenReturn(Optional.of(tier(FeatureCode.CHAT)));

        assertThat(service.featuresOf(uid)).containsExactly(FeatureCode.CHAT);
    }

    @Test
    void nonCustomerGetsAll() {
        user(UserRole.TEACHER);

        assertThat(service.featuresOf(uid)).hasSize(8).containsAll(EnumSet.allOf(FeatureCode.class));
    }

    @Test
    void removedFeatureIsGoneNextCall() {
        user(UserRole.CUSTOMER);
        Tier plus = tier(FeatureCode.CHAT, FeatureCode.VOICE);
        when(userTierRepository.findCurrentActiveByUid(any(), any()))
                .thenReturn(Optional.of(UserTier.builder().tier(plus).build()));

        assertThat(service.has(uid, FeatureCode.VOICE)).isTrue();
        plus.getFeatures().remove(FeatureCode.VOICE);
        assertThat(service.has(uid, FeatureCode.VOICE)).isFalse();
    }

    @Test
    void requireThrowsFeatureLocked() {
        user(UserRole.CUSTOMER);
        when(userTierRepository.findCurrentActiveByUid(any(), any()))
                .thenReturn(Optional.of(UserTier.builder().tier(tier(FeatureCode.CHAT)).build()));

        assertThatThrownBy(() -> service.require(uid, FeatureCode.EXAM))
                .isInstanceOf(FeatureLockedException.class)
                .hasMessageStartingWith("FEATURE_LOCKED:EXAM:")
                .extracting(e -> ((FeatureLockedException) e).getFeature()).isEqualTo(FeatureCode.EXAM);
    }
}
