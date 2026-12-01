package com.historytalk.service.payment;

import com.historytalk.entity.enums.FeatureCode;
import com.historytalk.entity.enums.UserRole;
import com.historytalk.entity.payment.Tier;
import com.historytalk.entity.user.User;
import com.historytalk.exception.FeatureLockedException;
import com.historytalk.repository.UserRepository;
import com.historytalk.repository.payment.TierRepository;
import com.historytalk.repository.payment.UserTierRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Resolves which features a user currently has. Nothing is cached, so tier edits apply on the next call. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class FeatureAccessService {

    private final UserRepository userRepository;
    private final UserTierRepository userTierRepository;
    private final TierRepository tierRepository;

    /**
     * A current row pointing to an inactive or soft-deleted tier still grants that tier's features until the row
     * ends (intentional; matches the profile activeTier).
     */
    public Set<FeatureCode> featuresOf(UUID uid) {
        Optional<User> user = userRepository.findById(uid);
        if (user.isEmpty() || user.get().getRole() != UserRole.CUSTOMER) {
            return EnumSet.allOf(FeatureCode.class);
        }
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        Optional<Tier> tier = userTierRepository.findCurrentActiveByUid(uid, now)
                .map(ut -> ut.getTier());
        if (tier.isEmpty()) {
            tier = tierRepository.findByCodeAndIsActiveTrueAndDeletedAtIsNull("FREE");
        }
        Set<FeatureCode> features = tier.map(Tier::getFeatures).orElse(null);
        return features == null || features.isEmpty()
                ? EnumSet.noneOf(FeatureCode.class)
                : EnumSet.copyOf(features);
    }

    public boolean has(UUID uid, FeatureCode code) {
        return featuresOf(uid).contains(code);
    }

    public void require(UUID uid, FeatureCode code) {
        if (!has(uid, code)) {
            throw new FeatureLockedException(code);
        }
    }
}
