package com.historytalk.service.gamification;

import com.historytalk.dto.gamification.CreateTierRequest;
import com.historytalk.dto.gamification.FeatureResponse;
import com.historytalk.dto.gamification.TierResponse;
import com.historytalk.dto.gamification.UpdateTierFeaturesRequest;

import java.util.List;
import java.util.UUID;

public interface TierService {
    List<TierResponse> getAllTiers();
    TierResponse getTierById(String id);
    TierResponse createTier(CreateTierRequest request);
    TierResponse updateTier(String id, CreateTierRequest request);
    TierResponse updateTierFeatures(String id, UpdateTierFeaturesRequest request);
    List<FeatureResponse> getFeatureCatalog();
    void deleteTier(String id);
}
