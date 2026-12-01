package com.historytalk.repository;

import com.historytalk.repository.payment.PaymentOrderRepository;
import com.historytalk.repository.payment.TierRepository;
import com.historytalk.repository.payment.UserTierRepository;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.Query;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Repositories are mocked in service tests, so the query text is the only place the active-row rule can be pinned.
 */
class UserTierActiveQueryTest {

    @Test
    void activeQueriesRequireStartedAndNotEnded() {
        for (String n : List.of("findCurrentActiveByUid", "findAllActiveByUid", "findCurrentActiveByUidForUpdate")) {
            assertThat(queryOf(n)).as(n)
                    .contains("ut.startTime <= :now")
                    .containsPattern("\\(ut\\.endTime IS NULL OR ut\\.endTime > :now\\)");
        }
    }

    @Test
    void activeQueriesDoNotFilterTierIsActive() {
        for (String n : List.of("findCurrentActiveByUid", "findAllActiveByUid", "findPaidChainByUid")) {
            assertThat(queryOf(n)).as(n).doesNotContainPattern("\\bt\\.isActive");
        }
    }

    @Test
    void currentRowPrefersHighestLevel() {
        assertThat(queryOf("findCurrentActiveByUid")).contains("ORDER BY t.level DESC");
        assertThat(queryOf("findCurrentActiveByUidForUpdate")).contains("ORDER BY t.level DESC");
    }

    @Test
    void paidChainIncludesQueuedRowsInStartOrder() {
        assertThat(queryOf("findPaidChainByUid")).contains("t.level > 0").contains("ut.endTime > :now")
                .doesNotContain("startTime <= :now").contains("ORDER BY ut.startTime");
    }

    @Test
    void subscriptionCountsIgnoreQueuedRows() {
        assertThat(queryOf("countActiveSubscriptions")).contains("ut.startTime <= :now").contains("t.level > 0");
        assertThat(queryOf("countExpiringSoonSubscriptions")).contains("ut.startTime <= :now").contains("t.level > 0");
    }

    @Test
    void nativeActiveRowQueriesCompareInUtc() {
        Object[][] cases = {
                {TierRepository.class, "countCustomerUsersByTier"},
                {TierRepository.class, "countCurrentPaidCustomers"},
                {TierRepository.class, "countCurrentFreeCustomers"},
                {MessageRepository.class, "findTopTokenUsers"},
                {UserRepository.class, "countTokenBalanceByTier"}};
        for (Object[] c : cases) {
            Class<?> repo = (Class<?>) c[0];
            String name = (String) c[1];
            String q = Arrays.stream(repo.getDeclaredMethods()).filter(m -> m.getName().equals(name)).findFirst()
                    .orElseThrow(() -> new AssertionError("Missing " + name)).getAnnotation(Query.class).value();
            assertThat(q).as(name).contains("now() AT TIME ZONE 'UTC'");
            assertThat(q.toLowerCase()).as(name).doesNotContain("current_timestamp");
        }
    }

    @Test
    void noTierQueryUsesTierAmount() {
        for (Class<?> repo : List.of(UserTierRepository.class, TierRepository.class, PaymentOrderRepository.class,
                MessageRepository.class, UserRepository.class)) {
            allQueries(repo).forEach(q -> assertThat(q).as(repo.getSimpleName())
                    .doesNotContainPattern("\\bt\\.amount\\b"));
        }
    }

    private static List<String> allQueries(Class<?> repo) {
        return Arrays.stream(repo.getDeclaredMethods())
                .map(m -> m.getAnnotation(Query.class))
                .filter(q -> q != null)
                .map(Query::value)
                .toList();
    }

    private static String queryOf(String methodName) {
        Method method = Arrays.stream(UserTierRepository.class.getDeclaredMethods())
                .filter(m -> m.getName().equals(methodName))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing repository method " + methodName));
        return method.getAnnotation(Query.class).value();
    }
}
