package com.historytalk.service.gamification;

import com.historytalk.dto.gamification.CreateTierPlanRequest;
import com.historytalk.dto.gamification.TierPlanResponse;

import java.util.List;

public interface TierPlanService {
    List<TierPlanResponse> getAll();
    TierPlanResponse getById(String id);
    TierPlanResponse create(CreateTierPlanRequest request);
    TierPlanResponse update(String id, CreateTierPlanRequest request);
    void delete(String id);
}
