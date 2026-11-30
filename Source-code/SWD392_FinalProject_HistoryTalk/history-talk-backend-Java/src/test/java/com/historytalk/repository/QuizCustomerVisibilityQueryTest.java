package com.historytalk.repository;

import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.Query;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Repositories are mocked in service tests, so the JPQL text is the only place this rule can be pinned.
 * A quiz belongs to its context (BUS-SPEC §2.5): learners must not see or start quizzes of a context
 * that is unpublished or soft-deleted (TECH-GUIDE §2.3).
 */
class QuizCustomerVisibilityQueryTest {

    @Test
    void customerQueriesRequirePublishedLiveContext() {
        for (String name : List.of("findAllActiveForCustomer", "findActiveById")) {
            assertThat(queryOf(name)).as(name)
                    .contains("hc.isPublished = true")
                    .contains("hc.deletedAt IS NULL");
        }
    }

    private static String queryOf(String methodName) {
        Method method = Arrays.stream(QuizRepository.class.getDeclaredMethods())
                .filter(m -> m.getName().equals(methodName))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing repository method " + methodName));
        return method.getAnnotation(Query.class).value();
    }
}
