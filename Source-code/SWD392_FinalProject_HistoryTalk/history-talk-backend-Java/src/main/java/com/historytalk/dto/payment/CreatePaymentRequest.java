package com.historytalk.dto.payment;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreatePaymentRequest {
    private String planId;

    /** @deprecated old clients send the plan id under this name; use {@code planId}. */
    @Deprecated
    private String tierId;

    /** The plan to buy: {@code planId} when it is not blank, else the deprecated {@code tierId}. */
    public String resolvedPlanId() {
        return planId != null && !planId.isBlank() ? planId : tierId;
    }
}
