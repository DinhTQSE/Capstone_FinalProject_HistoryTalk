package com.historytalk.exception;

import com.historytalk.entity.enums.FeatureCode;
import lombok.Getter;

/** Thrown when the caller's current tier does not include the requested feature. Maps to HTTP 403. */
@Getter
public class FeatureLockedException extends ForbiddenException {

    private final FeatureCode feature;

    public FeatureLockedException(FeatureCode feature) {
        super("FEATURE_LOCKED:" + feature.name()
                + ": Gói hiện tại của bạn chưa có tính năng này. Vui lòng nâng cấp gói.");
        this.feature = feature;
    }
}
