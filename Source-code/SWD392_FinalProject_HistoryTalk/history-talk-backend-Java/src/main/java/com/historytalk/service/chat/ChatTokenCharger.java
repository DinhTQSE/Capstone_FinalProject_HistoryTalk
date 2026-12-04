package com.historytalk.service.chat;

import com.historytalk.entity.enums.UserRole;
import com.historytalk.entity.user.User;
import com.historytalk.repository.UserRepository;
import com.historytalk.service.school.token.DailyTokenAllowanceService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.UUID;
import java.util.function.Supplier;

@Component
@RequiredArgsConstructor
public class ChatTokenCharger {

    private final UserRepository userRepository;
    private final DailyTokenAllowanceService dailyTokenAllowanceService;

    /** Locks the managed user row first so role and balance checks see committed state before charging. */
    public int chargeForUser(UUID userUid, Supplier<User> fallbackUser, int totalTokens) {
        User user = null;
        if (userUid != null && userRepository != null) {
            user = userRepository.findByIdForUpdate(userUid).orElse(null);
        }
        if (user == null && fallbackUser != null) {
            user = fallbackUser.get();
        }
        if (user == null) {
            return 0;
        }
        return charge(user, totalTokens);
    }

    /** Charges a managed user for an AI reply and returns the tokens they have left. */
    public int charge(User user, int totalTokens) {
        int remainingTokens = user.getToken() != null ? user.getToken() : 0;
        if (totalTokens <= 0) {
            return remainingTokens;
        }
        if (user.getRole() == UserRole.CUSTOMER) {
            userRepository.deductTokens(user.getUid(), totalTokens);
            remainingTokens = Math.max(0, remainingTokens - totalTokens);
            user.setToken(remainingTokens);
        } else if (user.getRole() == UserRole.SCHOOL_STUDENT || user.getRole() == UserRole.TEACHER) {
            remainingTokens = dailyTokenAllowanceService.recordStudentTokenUsage(user, totalTokens);
        }
        return remainingTokens;
    }
}
