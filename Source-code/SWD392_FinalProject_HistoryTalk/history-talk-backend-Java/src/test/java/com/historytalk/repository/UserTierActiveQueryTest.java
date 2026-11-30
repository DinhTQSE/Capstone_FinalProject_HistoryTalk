package com.historytalk.repository;

import com.historytalk.repository.payment.UserTierRepository;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.Query;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Repositories are mocked in service tests, so the JPQL text is the only place the free-tier rule can be pinned.
 * The free plan is permanent (BUS-SPEC §2.7): its user_tier row must count as active whatever its endTime.
 */
class UserTierActiveQueryTest {

    @Test
    void activeQueriesIgnoreEndTimeForFreeTier() {
        for (String name : List.of("findCurrentActiveByUid", "findAllActiveByUid", "findCurrentActiveByUidForUpdate")) {
            assertThat(queryOf(name)).as(name)
                    .containsPattern("(?s)AND\\s+\\(ut\\.endTime > :now OR t\\.amount = 0\\)");
        }
    }

    private static String queryOf(String methodName) {
        Method method = Arrays.stream(UserTierRepository.class.getDeclaredMethods())
                .filter(m -> m.getName().equals(methodName))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing repository method " + methodName));
        return method.getAnnotation(Query.class).value();
    }
}
