package com.historytalk.security;

import com.historytalk.service.payment.FeatureAccessService;
import com.historytalk.utils.SecurityUtils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.UUID;

/** Rejects requests to {@link RequiresFeature} handlers when the caller's tier lacks the feature. */
@Component
@RequiredArgsConstructor
public class FeatureGuardInterceptor implements HandlerInterceptor {

    private final FeatureAccessService featureAccessService;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod handlerMethod)) {
            return true;
        }
        RequiresFeature required = handlerMethod.getMethodAnnotation(RequiresFeature.class);
        if (required == null) {
            return true;
        }
        String userIdStr = SecurityUtils.getUserId();
        if (userIdStr == null || userIdStr.isBlank()) {
            return true;
        }
        UUID uid;
        try {
            uid = UUID.fromString(userIdStr);
        } catch (IllegalArgumentException e) {
            return true;
        }
        featureAccessService.require(uid, required.value());
        return true;
    }
}
