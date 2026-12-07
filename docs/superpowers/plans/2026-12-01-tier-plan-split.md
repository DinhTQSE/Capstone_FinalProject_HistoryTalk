# Tier / Plan Split Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Split `tier` into a **tier** (level and benefits) and a **tier_plan** (duration and price). Every purchase becomes one `user_tier` row. A renewal queues after the current period, an upgrade replaces it with prorated credit, and a downgrade is refused while a paid period is still running.

**Architecture:**
- **Data:** a Flyway migration adds `tier_plan`, `tier.code`/`level`/`daily_token`, `payment_order.plan_id`, and `user_tier.plan_id`/`ended_at`/`ended_reason`/`replaced_by_id`. Old paid `tier` rows become plans **with the same UUID**, so old `tierId` values sent by clients still resolve as `planId`.
- **Purchase rules:** paid vs free and upgrade order are decided by `tier.level` (FREE = 0) instead of `amount` or `title`. `TierUpgradeCalculator` classifies each purchase as NEW, RENEWAL or UPGRADE against the user's **paid chain** (running and queued paid rows).
- **Status:** a row's status comes from its times plus `ended_reason`. No new scheduler is added.

**Tech Stack:** Spring Boot 3.2, Java 21, Spring Data JPA (JPQL + native `@Query`), Flyway, PostgreSQL, PayOS `payos-java` 2.0.1, JUnit 5 + Mockito (strict stubs) + AssertJ.

**Spec:** chat decisions of 2026-12-01 (proposal and follow-ups):

| Topic | Decision |
|---|---|
| Model | `tier` = level + benefits (`code`, `title`, `level`, `daily_token`). `tier_plan` = `duration_months` + `price` |
| Snapshot columns on `payment_order` | **Not added.** Fulfillment reads `tier_plan`/`tier` as today |
| One purchase = one row | Every fulfilled order creates a new `user_tier` row. `end_time` of an existing row is never extended |
| Same level while paid is running | RENEWAL: new row starts at the last `end_time` of the paid chain, full price, no credit |
| Higher level while paid is running | UPGRADE: new row starts now, credit = unused value of the chain, old rows → `REPLACED` |
| Lower level while paid is running | Refused |
| No paid period running (never bought, or expired) | NEW: starts now, any level, full price |
| Daily tokens | Each day adds only the `daily_token` of the **highest-level** active tier (no more FREE + paid stacking) |
| Status | Derived: `start_time > now` SCHEDULED, `start ≤ now < end` ACTIVE, `end ≤ now` EXPIRED. Only `REPLACED`/`CANCELLED` are stored |
| Free row | `plan_id = NULL`, `end_time = NULL` (never expires) |
| No auto-renew | Prepaid only. Each period is paid separately |

Project rules: `history-talk-backend-Java/docs/historytalk-overall-business-spec.md`, `history-talk-backend-Java/docs/historytalk-overall-technical-guide.md`.

## Global Constraints

- All Java commands run from `Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/`.
- **All times are UTC, everywhere:**
  - Java uses only `LocalDateTime.now(ZoneOffset.UTC)`. Never call `LocalDateTime.now()` without a zone, and never use `ZoneId.systemDefault()`.
  - SQL in migrations uses `(now() AT TIME ZONE 'UTC')` for both defaults and backfills. Never use `CURRENT_TIMESTAMP` or bare `now()`, including for `tier_plan.created_at`.
  - API responses format times with the existing `formatUtcIso` (ISO-8601 with `Z`). That covers `startTime`, `endTime`, `endedAt` and the quote's `startTime`/`currentEndTime`.
  - Tests build times as UTC values and pass `now` explicitly where the signature takes it.
- User-facing exception messages are Vietnamese, matching the existing style.
- No `@Version`, `@DynamicUpdate` or column-only update queries. Use plain load-modify-save.
- Do not touch `pom.xml`. The one exception allowed in `SecurityConfig` is the single `permitAll` line in Task 4, which must be flagged in the PR as a shared-risk edit.
- FREE tier: `code = 'FREE'`, `level = 0`. A tier is paid exactly when `level > 0`. No Java or SQL code may use `tier.amount`, `tier.no_month` or `tier.title` to decide paid/free or ordering after this plan.
- Seed and migration UUIDs: tiers FREE `…0001`, PLUS `…0002`, PRO `…0003`. Plans: PLUS 1 month `…0002` (49 000), PRO 1 month `…0003` (99 000), PLUS 12 months `…0004` (499 000), PRO 12 months `…0005` (999 000). All share the prefix `00000000-0000-0000-0000-00000000000`. Daily tokens: FREE 1500, PLUS 5000, PRO 10000.
- `tier.amount` and `tier.no_month` stay in the DB (made nullable) but are no longer mapped. They will be dropped in a later migration that is not part of this plan.

## Review Focus

1. **Webhook replay for a queued renewal:** a second webhook or reconciliation for an already-fulfilled RENEWAL order must not create a second row or grant tokens. Test in Task 5.
2. **Renewal when a queued row already exists:** it starts after the **last** queued row, not after the running one. Tests in Task 3 (quote) and Task 5 (fulfillment).
3. **Upgrade while a renewal is queued:** credit includes the full value of the queued row, and every chain row becomes `REPLACED` with `replaced_by_id` set. Tests in Task 3 and Task 5.
4. **Old client sends `tierId`:** a paid tier id from before the migration still checks out (it is now a plan id). The FREE tier id is refused with a not-found message. Test in Task 4.
5. **Queued row counted early:** a SCHEDULED row must not count as active in the profile, the daily refill or `countActiveSubscriptions`. Tests in Task 2 (JPQL) and Task 6 (refill).

---

### Task 1: Migration, entities, repositories, seed

**Files:**
- Create: `src/main/resources/db/migration/V20261201100000__split_tier_and_plan.sql`
- Create: `src/main/java/com/historytalk/entity/payment/TierPlan.java`
- Create: `src/main/java/com/historytalk/entity/enums/SubscriptionEndReason.java`
- Create: `src/main/java/com/historytalk/entity/enums/SubscriptionStatus.java`
- Create: `src/main/java/com/historytalk/repository/payment/TierPlanRepository.java`
- Modify: `src/main/java/com/historytalk/entity/payment/Tier.java`, `UserTier.java`, `PaymentOrder.java`
- Modify: `src/main/java/com/historytalk/repository/payment/TierRepository.java:15-16`
- Modify: `src/main/java/com/historytalk/service/gamification/TierServiceImpl.java:25-79` (seed)
- Test: `src/test/java/com/historytalk/entity/SubscriptionStatusTest.java`, `src/test/java/com/historytalk/service/gamification/TierServiceImplTest.java`

**Interfaces:**
- Produces:
  - `Tier`: `UUID tierId`, `String code`, `String title`, `Integer level`, `Integer dailyToken`, `Boolean isActive`, timestamps, `List<TierPlan> plans`, and `boolean isPaid()` (returns `level != null && level > 0`). Fields `amount`, `noMonth` and `limitedToken` are **removed**.
  - `TierPlan` (table `tier_plan`): `UUID planId`, `Tier tier` (LAZY, not null), `Integer durationMonths`, `Integer price`, `String label`, `Integer displayOrder`, `Boolean isActive`, `createdAt`, `updatedAt`, `deletedAt`.
  - `UserTier`: adds `TierPlan plan` (nullable), `LocalDateTime endedAt`, `SubscriptionEndReason endedReason` (`@Enumerated(STRING)`), `UserTier replacedBy` (LAZY self FK `replaced_by_id`). `endTime` becomes nullable.
  - `PaymentOrder`: adds `TierPlan plan` (LAZY, `plan_id`).
  - `enum SubscriptionEndReason { REPLACED, CANCELLED }`
  - `enum SubscriptionStatus { SCHEDULED, ACTIVE, EXPIRED, REPLACED, CANCELLED; static SubscriptionStatus of(UserTier ut, LocalDateTime now) }`
  - `TierRepository.findByCodeAndIsActiveTrueAndDeletedAtIsNull(String code): Optional<Tier>` replaces the title lookup.
  - `TierPlanRepository extends JpaRepository<TierPlan, UUID>` with `@Query` `findPurchasable(): List<TierPlan>`. It uses `JOIN FETCH p.tier t`, keeps only plans and tiers that are active and not deleted, keeps only `t.level > 0`, and orders by `t.level, p.durationMonths`. It also has `existsByTier_TierIdAndDurationMonthsAndDeletedAtIsNull(UUID, Integer): boolean`.

- [ ] **Step 1: Write the failing tests**

```java
// SubscriptionStatusTest
@Test void endedReasonWinsOverTimes() {
    UserTier ut = row(at(2026,11,1), at(2026,12,1)); ut.setEndedReason(SubscriptionEndReason.REPLACED);
    assertThat(SubscriptionStatus.of(ut, at(2026,11,15))).isEqualTo(SubscriptionStatus.REPLACED);
}
@Test void futureStartIsScheduled()  { assertThat(SubscriptionStatus.of(row(at(2026,12,1), at(2027,1,1)), at(2026,11,15))).isEqualTo(SubscriptionStatus.SCHEDULED); }
@Test void insideWindowIsActive()    { assertThat(SubscriptionStatus.of(row(at(2026,11,1), at(2026,12,1)), at(2026,11,15))).isEqualTo(SubscriptionStatus.ACTIVE); }
@Test void pastEndIsExpired()        { assertThat(SubscriptionStatus.of(row(at(2026,10,1), at(2026,11,1)), at(2026,11,15))).isEqualTo(SubscriptionStatus.EXPIRED); }
@Test void nullEndNeverExpires()     { assertThat(SubscriptionStatus.of(row(at(2020,1,1), null), at(2026,11,15))).isEqualTo(SubscriptionStatus.ACTIVE); }

// TierServiceImplTest
@Test void seedCreatesThreeTiersAndFourPlansWithFixedIds() {
    // tierRepository.count() == 0 → saveAll tiers FREE/PLUS/PRO (levels 0/1/2, daily 1500/5000/10000)
    // tierPlanRepository.saveAll: …0002 PLUS 1m 49000, …0003 PRO 1m 99000, …0004 PLUS 12m 499000, …0005 PRO 12m 999000
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `mvn -q test -Dtest=SubscriptionStatusTest,TierServiceImplTest`
Expected: compile FAIL (`SubscriptionStatus`, `TierPlan` not defined).

- [ ] **Step 3: Write the migration `V20261201100000__split_tier_and_plan.sql`**

Run these steps in order in one file. Comment each step like `V20261130100000__one_pending_tier_order_per_user.sql`.

1. `tier`: add `code varchar(30)` and `level integer`. Rename `limited_token` → `daily_token`. `amount` and `no_month` → `DROP NOT NULL`.
2. Create `tier_plan`:
   - `plan_id uuid PK default gen_random_uuid()`
   - `tier_id uuid NOT NULL FK tier`
   - `duration_months int NOT NULL CHECK (> 0)`
   - `price int NOT NULL CHECK (> 0)`
   - `label varchar(100)`
   - `display_order int NOT NULL DEFAULT 0`
   - `is_active boolean NOT NULL DEFAULT true`
   - `created_at timestamp NOT NULL DEFAULT (now() AT TIME ZONE 'UTC')`, `updated_at`, `deleted_at`
3. Canonical tier per `lower(title)`: `DISTINCT ON (lower(title))` ordered by `(deleted_at IS NOT NULL), no_month, created_at`. Keep it in a temp table `tier_canon(old_tier_id, canon_tier_id)` that covers **every** tier row.
4. Insert one `tier_plan` per tier row with `amount > 0`: `plan_id = tier_id`, `tier_id = canon`, `duration_months = no_month`, `price = amount`. Copy `is_active`, `deleted_at` and `created_at`.
5. Canonical rows get `code = upper(title)`, `level = 0/1/2` for `FREE`/`PLUS`/`PRO`, and any other code gets `100 + row_number() over (order by amount)`. Non-canonical rows get `deleted_at = now() at time zone 'UTC'`, `is_active = false` and `code = NULL`.
6. `payment_order`: add `plan_id uuid FK tier_plan`. Backfill `plan_id = tier_id` where that id exists in `tier_plan`, then set `tier_id = canon`.
7. `user_tier`:
   - Add `plan_id uuid FK tier_plan`, `ended_at timestamp`, `ended_reason varchar(20)`, `replaced_by_id uuid FK user_tier`.
   - Backfill `plan_id`, then `tier_id = canon`.
   - `end_time DROP NOT NULL`. Set `end_time = NULL` for rows whose tier is FREE.
   - Mark replaced rows: `ended_reason = 'REPLACED'`, `ended_at = end_time` and `replaced_by_id` = the `user_tier` of the order whose `upgrade_from_user_tier_id` points at the row.
8. Partial unique indexes on `tier(code)` and `tier(level)` `WHERE deleted_at IS NULL`. Then `level SET NOT NULL` and `code` NOT NULL via `CHECK (deleted_at IS NOT NULL OR code IS NOT NULL)`. Partial unique index `tier_plan(tier_id, duration_months) WHERE deleted_at IS NULL`.

- [ ] **Step 4: Implement the entities, enums and repositories** with the signatures in Interfaces.
  - `SubscriptionStatus.of` checks in this order: `endedReason` first, then `startTime.isAfter(now)` → SCHEDULED, then `endTime != null && !endTime.isAfter(now)` → EXPIRED, else ACTIVE.
  - Rewrite `seedDefaultTiers()` to the ids and values in Global Constraints. Inject `TierPlanRepository`.

- [ ] **Step 5: Run the tests and a compile check**

Run: `mvn -q test -Dtest=SubscriptionStatusTest,TierServiceImplTest`
Expected: PASS. `mvn -q -DskipTests compile` will still fail in callers of the removed fields. Tasks 2–7 fix those. Commit only after the compile passes (see Step 6).

- [ ] **Step 6: Make every remaining call site compile, then commit**
  - **Temporary bridges, only until the owning task lands:** `isPaid()` stands in for `getAmount() > 0`. `findByCodeAndIsActiveTrueAndDeletedAtIsNull("FREE")` stands in for the title lookup. Use `plan.getDurationMonths()`/`getPrice()` where an order now has a plan.
  - Run `mvn -q -DskipTests compile` until it passes.

```bash
git add -A src/main src/test
git commit -m "feat(java): split tier into tier and tier_plan"
```

---

### Task 2: Active-row queries use level, start time and nullable end

**Files:**
- Modify: `src/main/java/com/historytalk/repository/payment/UserTierRepository.java` (all queries)
- Modify: native queries in `repository/payment/TierRepository.java:22-84`, `repository/payment/PaymentOrderRepository.java:282-308`, `repository/MessageRepository.java:224-256`, `repository/UserRepository.java:355-379`
- Test: `src/test/java/com/historytalk/repository/UserTierActiveQueryTest.java`

**Interfaces:**
- Produces: `UserTierRepository.findPaidChainByUid(UUID uid, LocalDateTime now): List<UserTier>`. It returns paid rows that are running **or** queued: `isActive = true`, `deletedAt IS NULL`, `t.level > 0`, `ut.endTime > :now`, `JOIN FETCH ut.tier t LEFT JOIN FETCH ut.plan LEFT JOIN FETCH ut.paymentOrder`, `ORDER BY ut.startTime ASC`.
- Changes: `findCurrentActiveByUid`, `findAllActiveByUid` and `findCurrentActiveByUidForUpdate` require `ut.startTime <= :now AND (ut.endTime IS NULL OR ut.endTime > :now)`. The current-row queries order by `t.level DESC`. `findExpiredPaidSubscriptions`, `countActiveSubscriptions` and `countExpiringSoonSubscriptions` use `t.level > 0`, and both counts add `ut.startTime <= :now`.

- [ ] **Step 1: Replace the test assertions**

```java
@Test void activeQueriesRequireStartedAndNotEnded() {
    for (String n : List.of("findCurrentActiveByUid", "findAllActiveByUid", "findCurrentActiveByUidForUpdate")) {
        assertThat(queryOf(n)).as(n)
            .contains("ut.startTime <= :now")
            .containsPattern("\\(ut\\.endTime IS NULL OR ut\\.endTime > :now\\)");
    }
}
@Test void currentRowPrefersHighestLevel() {
    assertThat(queryOf("findCurrentActiveByUid")).contains("ORDER BY t.level DESC");
    assertThat(queryOf("findCurrentActiveByUidForUpdate")).contains("ORDER BY t.level DESC");
}
@Test void paidChainIncludesQueuedRowsInStartOrder() {
    assertThat(queryOf("findPaidChainByUid")).contains("t.level > 0").contains("ut.endTime > :now")
        .doesNotContain("startTime <= :now").contains("ORDER BY ut.startTime");
}
@Test void subscriptionCountsIgnoreQueuedRows() {
    assertThat(queryOf("countActiveSubscriptions")).contains("ut.startTime <= :now").contains("t.level > 0");
    assertThat(queryOf("countExpiringSoonSubscriptions")).contains("ut.startTime <= :now").contains("t.level > 0");
}
@Test void noTierQueryUsesTierAmount() {
    for (Class<?> repo : List.of(UserTierRepository.class, TierRepository.class, PaymentOrderRepository.class,
                                 MessageRepository.class, UserRepository.class)) {
        allQueries(repo).forEach(q -> assertThat(q).as(repo.getSimpleName()).doesNotContainPattern("\\bt\\.amount\\b"));
    }
}
```

The old test `activeQueriesIgnoreEndTimeForFreeTier` is removed. `allQueries(Class)` collects every `@Query.value()` declared on the class.

- [ ] **Step 2: Run to verify it fails**

Run: `mvn -q test -Dtest=UserTierActiveQueryTest`
Expected: FAIL on every new assertion.

- [ ] **Step 3: Rewrite the queries**
  - JPQL: as in Interfaces.
  - Native: `t.amount > 0` → `t.level > 0`, `t.amount = 0` → `t.level = 0`, `ORDER BY t.amount DESC` → `ORDER BY t.level DESC`.
  - Where a native query picks a user's current row by `end_time`, add `ut.start_time <= :now` and treat `ut.end_time IS NULL` as not ended.
  - `PaymentOrderRepository` must keep `t` as the tier alias. Check that `t.amount` in its queries always means the tier before you replace it.

- [ ] **Step 4: Run tests**

Run: `mvn -q test -Dtest=UserTierActiveQueryTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git commit -am "fix(java): pick active subscriptions by level and start time"
```

---

### Task 3: Purchase classification in `TierUpgradeCalculator`

**Files:**
- Create: `src/main/java/com/historytalk/service/payment/PurchaseKind.java`
- Modify: `src/main/java/com/historytalk/service/payment/TierUpgradeCalculator.java`, `UpgradeQuote.java`
- Test: `src/test/java/com/historytalk/service/payment/TierUpgradeCalculatorTest.java` (rewrite helpers, keep the money cases)

**Interfaces:**
- Consumes: `Tier.getLevel()`, `TierPlan`, and the paid chain as returned by `findPaidChainByUid` (Task 2).
- Produces:
  - `enum PurchaseKind { NEW, RENEWAL, UPGRADE }`
  - `record UpgradeQuote(PurchaseKind kind, List<UserTier> replacedSubscriptions, int originalAmount, int creditAmount, int amountToPay, LocalDateTime startTime)`. `replacedSubscriptions` is empty unless the kind is UPGRADE.
  - `UpgradeQuote quote(List<UserTier> paidChain, TierPlan target, LocalDateTime now)`
  - `int subscriptionValue(UserTier sub)`: order `amount + upgradeCreditAmount`. Falls back to `sub.getPlan().getPrice()`, else 0.
  - `int credit(UserTier sub, LocalDateTime now)`: unchanged formula. A queued row (`now < start`) clamps to its full value.
  - `rank`, `isUpgrade` and `months` are **removed**.
- Rules:
  - chainLevel = max `tier.level` in the chain.
  - Empty chain → NEW, start `now`.
  - `target.level == chainLevel` → RENEWAL, start = max `endTime` of the chain, credit 0.
  - `target.level > chainLevel` → UPGRADE, start `now`, credit = Σ `credit(row, now)`. If credit ≥ price, throw the existing "đã đủ để chi trả" message.
  - `target.level < chainLevel` → `InvalidRequestException("Không thể chuyển xuống gói thấp hơn khi gói hiện tại còn hạn. Gói hiện tại: '<title>', hết hạn <endTime>.")`.

- [ ] **Step 1: Rewrite the tests.** Helpers: `tier(code, level)`, `plan(tier, months, price)`, `sub(plan, order(amount, credit), start, end)`.

```java
@Test void emptyChainIsNewAtFullPrice() {
    UpgradeQuote q = calc.quote(List.of(), plan(PRO, 1, 99_000), at(2026,11,16));
    assertThat(q.kind()).isEqualTo(PurchaseKind.NEW);
    assertThat(q.amountToPay()).isEqualTo(99_000);
    assertThat(q.startTime()).isEqualTo(at(2026,11,16));
}
@Test void sameLevelRenewalStartsAfterLastQueuedRow() {
    var running = sub(plan(PLUS,1,49_000), order(49_000,null), at(2026,11,1), at(2026,12,1));
    var queued  = sub(plan(PLUS,1,49_000), order(49_000,null), at(2026,12,1), at(2027,1,1));
    UpgradeQuote q = calc.quote(List.of(running, queued), plan(PLUS, 12, 499_000), at(2026,11,16));
    assertThat(q.kind()).isEqualTo(PurchaseKind.RENEWAL);
    assertThat(q.creditAmount()).isZero();
    assertThat(q.amountToPay()).isEqualTo(499_000);
    assertThat(q.startTime()).isEqualTo(at(2027,1,1));
    assertThat(q.replacedSubscriptions()).isEmpty();
}
@Test void plusMonthlyToProMonthlyHalfwayCredits24500() { /* kind UPGRADE, credit 24_500, pay 74_500, replaced = [sub] */ }
@Test void upgradeCreditIncludesFullValueOfQueuedRow() {
    // running PLUS 49_000 Nov1–Dec1 + queued PLUS 49_000 Dec1–Jan1, target PRO 12m 999_000 at Nov16
    // credit = 24_500 + 49_000 = 73_500, pay 925_500, replaced = [running, queued]
}
@Test void lowerLevelWhileRunningIsRefused() { /* chain PRO, target PLUS → InvalidRequestException containing "thấp hơn" */ }
@Test void plusYearlyToProYearlyCredits250183() { /* unchanged numbers */ }
@Test void plusYearlyToProMonthlyRejectedWhenCreditCoversPrice() { /* unchanged */ }
@Test void previouslyUpgradedSubscriptionValuedAtPaidPlusCredit() { /* unchanged: value 99_000 */ }
```

- [ ] **Step 2: Run to verify it fails**

Run: `mvn -q test -Dtest=TierUpgradeCalculatorTest`
Expected: compile FAIL (`PurchaseKind`, new `quote` signature).

- [ ] **Step 3: Implement** the signatures and rules above.

- [ ] **Step 4: Run tests**

Run: `mvn -q test -Dtest=TierUpgradeCalculatorTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git commit -am "feat(java): classify tier purchases as new, renewal or upgrade by level"
```

---

### Task 4: Checkout and quote by plan, plan catalog

**Files:**
- Modify: `src/main/java/com/historytalk/service/payment/PaymentService.java:64-138, 194-239, 300-312`
- Modify: `src/main/java/com/historytalk/controller/payment/PaymentController.java:36-60, 91-95`
- Modify: `src/main/java/com/historytalk/dto/payment/CreatePaymentRequest.java`, `UpgradeQuoteResponse.java`
- Create: `src/main/java/com/historytalk/dto/gamification/TierPlanResponse.java`
- Modify: `src/main/java/com/historytalk/dto/gamification/TierResponse.java`
- Modify: `src/main/java/com/historytalk/config/SecurityConfig.java:117-118` (one `permitAll` line, shared-risk, flag in PR)
- Test: `src/test/java/com/historytalk/service/payment/PaymentServiceUpgradeTest.java`, `PaymentServiceTest.java`, `src/test/java/com/historytalk/controller/payment/PaymentControllerTest.java`

**Interfaces:**
- Consumes: `TierUpgradeCalculator.quote(List<UserTier>, TierPlan, LocalDateTime)` (Task 3), `findPaidChainByUid` (Task 2), `TierPlanRepository.findPurchasable()` (Task 1).
- Produces:
  - `CreatePaymentRequest { String planId; @Deprecated String tierId; String resolvedPlanId() }`. `resolvedPlanId()` returns `planId` if it is not blank, else `tierId`.
  - `PaymentService.createPayOSCheckout(UUID uid, String planId)` and `getUpgradeQuote(UUID uid, String planId)`. The new order sets `tier = plan.tier` and `plan = plan`. `upgradeFromUserTier` is the **first** row of `replacedSubscriptions` for UPGRADE, else null. `upgradeCreditAmount` is the credit for UPGRADE, else null.
  - `loadPurchasablePlan(String planId)`: refuses a missing, deleted or inactive plan with "Không tìm thấy gói hội viên: <id>" / "Gói hội viên đã ngừng hoạt động hoặc đã bị xóa". Refuses a plan whose tier is not paid or is inactive the same way.
  - `UpgradeQuoteResponse` adds `String kind`, `String targetPlanId`, `String targetTierCode`, `String startTime`. Existing fields keep their **client-side meaning**: `targetTierId` = the plan id the client sent, `targetTierNoMonth` = `plan.durationMonths`, `currentTierNoMonth` = the running row's `plan.durationMonths`. `upgrade` = `kind == UPGRADE`.
  - `GET /api/v1/payments/upgrade-quote?planId=` also accepts `tierId` (deprecated alias). Exactly one of the two must be present, else `InvalidRequestException`.
  - `GET /api/v1/payments/tiers` (compat, public): a flat list built from `findPurchasable()`. Mapping: `tierId = planId`, `title = tier.title`, `amount = price`, `noMonth = durationMonths`, `limitedToken = tier.dailyToken`.
  - `GET /api/v1/payments/plans` (new, public): `List<TierResponse>` holding the active paid tiers, each with active `plans: List<TierPlanResponse>`, ordered by level then duration.
  - `TierResponse { tierId, code, title, level, dailyToken, isActive, List<TierPlanResponse> plans }`
  - `TierPlanResponse { planId, tierId, durationMonths, price, label, displayOrder, isActive }`

- [ ] **Step 1: Write the failing tests**

```java
// PaymentServiceUpgradeTest
@Test void oldPaidTierIdChecksOutAsPlan() { /* tierPlanRepository.findById(…0003) → PRO 1m; checkout saves order with plan …0003, tier PRO, amount 99_000 */ }
@Test void freeTierIdIsNotAPlan()         { /* findById(…0001) empty → ResourceNotFoundException "Không tìm thấy gói hội viên" */ }
@Test void renewalOrderHasNoUpgradeLink() { /* chain = [PLUS running]; target PLUS 12m → order.upgradeFromUserTier null, upgradeCreditAmount null, amount 499_000 */ }
@Test void upgradeOrderLinksRunningRow()  { /* chain = [running, queued]; target PRO → upgradeFromUserTier == running, credit = sum */ }
@Test void quoteReportsKindAndStart()     { /* renewal quote: kind "RENEWAL", startTime = last endTime ISO string, upgrade false */ }

// PaymentServiceTest
@Test void compatTierListMapsPlansToOldShape() { /* PRO 12m → tierId …0005, title "pro"/"PRO" title, amount 999_000, noMonth 12, limitedToken 10_000 */ }
@Test void planCatalogGroupsPlansUnderTiers()  { /* 4 plans → 2 TierResponse (PLUS, PRO) each with 2 plans ordered 1m,12m */ }

// PaymentControllerTest
@Test void upgradeQuoteAcceptsDeprecatedTierIdParam() { /* GET ?tierId=X → service.getUpgradeQuote(uid, "X") */ }
@Test void checkoutPrefersPlanIdOverTierId()          { /* body {planId:A, tierId:B} → service called with A */ }
```

- [ ] **Step 2: Run to verify they fail**

Run: `mvn -q test -Dtest=PaymentServiceUpgradeTest,PaymentServiceTest,PaymentControllerTest`
Expected: FAIL.

- [ ] **Step 3: Implement** the service, controller and DTO signatures above. `resolveQuote` becomes `tierUpgradeCalculator.quote(userTierRepository.findPaidChainByUid(uid, now), plan, now)`. Add `permitAll` for `GET /api/v1/payments/plans` and its `/Historical-tell` twin next to the existing `/tiers` lines.

- [ ] **Step 4: Run tests**

Run: `mvn -q test -Dtest=PaymentServiceUpgradeTest,PaymentServiceTest,PaymentControllerTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git commit -am "feat(java): check out and quote by plan with tier catalog"
```

---

### Task 5: Fulfillment creates queued or replacing rows

**Files:**
- Modify: `src/main/java/com/historytalk/service/payment/PaymentFulfillmentService.java:92-182`
- Test: `src/test/java/com/historytalk/service/payment/PaymentFulfillmentServiceTest.java`, `PaymentWebhookReplayTest.java`

**Interfaces:**
- Consumes: `findPaidChainByUid` (Task 2), `order.getPlan()` (Task 1).
- Rule (needs no stored kind; the single-pending-order index keeps the chain stable between quote and fulfillment):

```
plan = order.plan (missing or deleted → IllegalStateException "Gói hội viên của đơn hàng không tồn tại hoặc đã bị xóa")
chain = findPaidChainByUid(uid, now); chainLevel = max level (or -1)
start = (chain non-empty && chainLevel >= plan.tier.level) ? max(chain.endTime) : now
newSub = save(UserTier{tier=plan.tier, plan, order, startTime=start, endTime=start.plusMonths(plan.durationMonths), isActive=true})
if chainLevel < plan.tier.level: each row → isActive=false, endedAt=now, endedReason=REPLACED, replacedBy=newSub (endTime unchanged)
if start == now: user.token += plan.tier.dailyToken; user.lastTokenResetAt = now
```

- Removes `deactivateActivePaidSubscriptions`, `resolveMonths` and `resolveLimitedToken`. The idempotency check `findByPaymentOrder_OrderId` stays first.

- [ ] **Step 1: Write the failing tests**

```java
@Test void newPurchaseStartsNowForPlanMonthsAndGrantsDailyToken() { /* empty chain, PRO 12m → start now, end now+12m, token +10_000, lastTokenResetAt now */ }
@Test void renewalQueuesAfterLastChainRowAndGrantsNothing() {
    // chain [PLUS Nov1–Dec1, PLUS Dec1–Jan1], order PLUS 1m at Nov16 → new row Jan1–Feb1; old rows untouched;
    // user token and lastTokenResetAt unchanged
}
@Test void upgradeReplacesWholeChainKeepingPlannedEnd() {
    // chain [PLUS running Nov1–Dec1, PLUS queued Dec1–Jan1], order PRO 1m at Nov16 →
    // new row Nov16–Dec16; both old rows isActive=false, endedReason REPLACED, endedAt Nov16, replacedBy new row,
    // endTime still Dec1 / Jan1; token +10_000
}
// PaymentWebhookReplayTest
@Test void replayedWebhookForQueuedRenewalCreatesNoSecondRow() { /* findByPaymentOrder_OrderId present → no userTierRepository.save, user not saved, order marked fulfilled */ }
```

- [ ] **Step 2: Run to verify they fail**

Run: `mvn -q test -Dtest=PaymentFulfillmentServiceTest,PaymentWebhookReplayTest`
Expected: FAIL.

- [ ] **Step 3: Implement** the rule above.

- [ ] **Step 4: Run tests**

Run: `mvn -q test -Dtest=PaymentFulfillmentServiceTest,PaymentWebhookReplayTest,PaymentSchedulersTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git commit -am "feat(java): queue renewals and replace the paid chain on upgrade"
```

---

### Task 6: Free row at signup, highest-tier daily refill, profile end time

**Files:**
- Modify: `src/main/java/com/historytalk/service/authentication/AuthServiceImpl.java:123-142`, `GoogleOAuthServiceImpl.java:178-196`
- Modify: `src/main/java/com/historytalk/service/user/UserServiceImpl.java:66-101, ~306`
- Test: `src/test/java/com/historytalk/service/authentication/AuthServiceImplTest.java`, `GoogleOAuthServiceImplTest.java`, `src/test/java/com/historytalk/service/user/UserServiceImplTest.java`

**Interfaces:**
- Consumes: `TierRepository.findByCodeAndIsActiveTrueAndDeletedAtIsNull("FREE")` (Task 1), `findCurrentActiveByUid` and `findPaidChainByUid` (Task 2).
- Signup: the FREE row is created with `tier = FREE`, `plan = null`, `startTime = now`, `endTime = null`. The initial token is `freeTier.getDailyToken()`.
- Daily refill: on a new UTC day, `user.token += findCurrentActiveByUid(uid, now).tier.dailyToken` (0 if absent). `findAllActiveByUid` is no longer called from `UserServiceImpl`.
- Profile `subscriptionEndTime` = `endTime` of the **last** row of `findPaidChainByUid`. Null when the chain is empty.

- [ ] **Step 1: Write the failing tests**

```java
// AuthServiceImplTest and GoogleOAuthServiceImplTest
@Test void signupCreatesFreeRowWithoutEndTime() { /* captured UserTier: tier code FREE, plan null, endTime null; user token 1500 */ }
// UserServiceImplTest
@Test void dailyRefillAddsOnlyHighestActiveTierToken() { /* current = PRO row; token 100 → 10_100; verify(userTierRepository, never()).findAllActiveByUid(any(), any()) */ }
@Test void dailyRefillDoesNotCountQueuedRenewal()      { /* current = PLUS row (queued PLUS not returned by findCurrentActiveByUid) → +5_000 only */ }
@Test void profileEndTimeIsEndOfPaidChain()            { /* chain [Nov1–Dec1, Dec1–Jan1] → subscriptionEndTime Jan1 */ }
@Test void profileEndTimeNullOnFreeOnly()              { /* chain empty → null */ }
```

- [ ] **Step 2: Run to verify they fail**

Run: `mvn -q test -Dtest=AuthServiceImplTest,GoogleOAuthServiceImplTest,UserServiceImplTest`
Expected: FAIL.

- [ ] **Step 3: Implement** as in Interfaces.

- [ ] **Step 4: Run tests**

Run: `mvn -q test -Dtest=AuthServiceImplTest,GoogleOAuthServiceImplTest,UserServiceImplTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git commit -am "feat(java): refill daily tokens from the highest active tier only"
```

---

### Task 7: Admin CRUD for tiers and plans

**Files:**
- Modify: `src/main/java/com/historytalk/dto/gamification/CreateTierRequest.java`, `service/gamification/TierService.java`, `TierServiceImpl.java:81-140`, `mapper/payment/TierMapper.java`
- Create: `src/main/java/com/historytalk/dto/gamification/CreateTierPlanRequest.java`, `service/gamification/TierPlanService.java`, `TierPlanServiceImpl.java`, `controller/gamification/TierPlanController.java`
- Test: `src/test/java/com/historytalk/service/gamification/TierServiceImplTest.java`, `TierPlanServiceImplTest.java`

**Interfaces:**
- Consumes: `TierResponse`, `TierPlanResponse` (Task 4), `TierPlanRepository` (Task 1).
- `CreateTierRequest { @NotBlank code; @NotBlank title; @NotNull @Min(0) level; @NotNull @Min(1) dailyToken; Boolean isActive = true }`. The admin request shape changes; note it in the PR for the frontend.
- `TierService` keeps its method names. Create and update uppercase `code` and refuse a duplicate `code` or `level` among non-deleted tiers with `DataConflictException`. `deleteTier` refuses `code = 'FREE'` with `InvalidRequestException`, and soft-deletes the tier together with its plans.
- `CreateTierPlanRequest { @NotNull tierId; @NotNull @Min(1) durationMonths; @NotNull @Min(1) price; label; displayOrder = 0; Boolean isActive = true }`
- `TierPlanService`: `List<TierPlanResponse> getAll()`, `TierPlanResponse getById(String)`, `create(CreateTierPlanRequest)`, `update(String, CreateTierPlanRequest)`, `void delete(String)` (soft delete). Create and update refuse a FREE or level-0 tier with `InvalidRequestException("Gói miễn phí không có gói thời hạn")`, and refuse a duplicate `(tierId, durationMonths)` with `DataConflictException`.
- `TierPlanController` at `/api/v1/system-admin/tier-plans`: GET list, GET `/{id}`, POST, PUT `/{id}`, DELETE `/{id}`. Every endpoint is `@PreAuthorize("hasRole('SYSTEM_ADMIN')")` and returns `ApiResponse` like `TierController`.

- [ ] **Step 1: Write the failing tests**

```java
// TierServiceImplTest
@Test void createRejectsDuplicateLevel()  { /* existing PRO level 2; create level 2 → DataConflictException */ }
@Test void deleteFreeTierRefused()        { /* code FREE → InvalidRequestException */ }
@Test void deleteTierSoftDeletesItsPlans(){ /* tier PLUS with 2 plans → all deletedAt set */ }
// TierPlanServiceImplTest
@Test void planForFreeTierRefused()       { /* tier level 0 → InvalidRequestException "Gói miễn phí không có gói thời hạn" */ }
@Test void duplicateDurationRefused()     { /* exists(PLUS, 12) → DataConflictException */ }
@Test void createSavesPlanUnderTier()     { /* PRO, 6 months, 549_000 → saved plan fields match */ }
```

- [ ] **Step 2: Run to verify they fail**

Run: `mvn -q test -Dtest=TierServiceImplTest,TierPlanServiceImplTest`
Expected: FAIL.

- [ ] **Step 3: Implement** as in Interfaces.

- [ ] **Step 4: Run tests**

Run: `mvn -q test -Dtest=TierServiceImplTest,TierPlanServiceImplTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git commit -am "feat(java): admin CRUD for tiers and tier plans"
```

---

### Task 8: My subscription timeline endpoint

**Files:**
- Create: `src/main/java/com/historytalk/dto/payment/SubscriptionResponse.java`
- Modify: `src/main/java/com/historytalk/repository/payment/UserTierRepository.java`, `service/payment/PaymentService.java`, `controller/payment/PaymentController.java`
- Test: `src/test/java/com/historytalk/service/payment/PaymentServiceTest.java`

**Interfaces:**
- Consumes: `SubscriptionStatus.of` (Task 1).
- `UserTierRepository.findTimelineByUid(UUID uid): List<UserTier>`. JPQL with `JOIN FETCH ut.tier LEFT JOIN FETCH ut.plan LEFT JOIN FETCH ut.paymentOrder LEFT JOIN FETCH ut.replacedBy`, filtered by `deletedAt IS NULL`, `ORDER BY ut.startTime DESC`.
- `SubscriptionResponse { id, tierCode, tierTitle, planId, durationMonths, startTime, endTime, status, endedAt, endedReason, replacedById, orderCode }`. Times use the existing `formatUtcIso`.
- `PaymentService.getMySubscriptions(UUID uid): List<SubscriptionResponse>`
- `GET /api/v1/payments/me/subscriptions` with `@PreAuthorize("hasRole('CUSTOMER')")`.

- [ ] **Step 1: Write the failing test**

```java
@Test void timelineDerivesStatusPerRow() {
    // rows: queued PLUS Dec1–Jan1, running PLUS Nov1–Dec1, replaced PLUS (endedReason REPLACED), FREE (endTime null) at Nov16
    // → statuses SCHEDULED, ACTIVE, REPLACED, ACTIVE; FREE row has planId null, endTime null
}
```

- [ ] **Step 2: Run to verify it fails**

Run: `mvn -q test -Dtest=PaymentServiceTest#timelineDerivesStatusPerRow`
Expected: FAIL.

- [ ] **Step 3: Implement** as in Interfaces.

- [ ] **Step 4: Full validation**

Run: `mvn test`
Expected: BUILD SUCCESS.

Then run `mvn spring-boot:run` against the local DB to check that Flyway applies `V20261201100000`. In Swagger (`http://localhost:8080/Historical-tell/api/v1/swagger-ui`), call `GET /payments/plans`, `GET /payments/tiers`, `GET /payments/upgrade-quote?planId=…0005` and `GET /payments/me/subscriptions`. If there is no local DB, report that this step was not run.

- [ ] **Step 5: Commit**

```bash
git commit -am "feat(java): expose the customer subscription timeline"
```
