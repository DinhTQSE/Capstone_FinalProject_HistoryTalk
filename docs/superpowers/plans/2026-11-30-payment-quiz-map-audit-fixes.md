# Payment / Quiz / Map Audit Fixes Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Fix 9 audit items the user picked:

| Item | Fix |
|---|---|
| P1 | The free plan never expires |
| P2 | At most one open tier checkout per user |
| P4 | `/payments/checkout` is CUSTOMER-only |
| P8 | The expiry scheduler no longer overwrites a just-paid order |
| Q2 | Quizzes of hidden contexts are hidden from learners |
| updateQuestion | Rejects soft-deleted questions |
| Local-context cascade | Teacher local-context delete/restore cascades like global contexts |
| Pin publish rule | Blocks only CUSTOMER and SCHOOL_STUDENT |
| `pinType` | Removed from code and DB |

**Architecture:** Each fix stays in its existing layer. Changes are queries in `repository/`, rules in `service/`, and one `@PreAuthorize` in a controller. Two Flyway migrations are added: a partial unique index on `payment_order`, and dropping `map_pin.pin_type`. The context soft-delete cascade moves into a new `ContextCascadeSoftDeleter` component. Global and local context deletes both use it, and it pairs with the existing `ContextCascadeRestorer`.

**Tech Stack:** Spring Boot 3.2, Java 21, Spring Data JPA (JPQL `@Query`, `@Lock`), Flyway, PostgreSQL, PayOS SDK `payos-java` 2.0.1, JUnit 5 + Mockito (strict stubs) + AssertJ.

**Spec:**
- User request (2026-11-30, chat): "bỏ qua P3, P5, P6, Q7 và Q1. P4 /payments/checkout -> role customer… còn lại hãy lên plan…". The scope is the user's earlier list of items, minus the skipped ones.
- Audit report: `docs/2026-11-28-quiz-map-payment-audit.docx`. Proposals are in the 2026-11-28/29 chat.
- Decisions taken in chat on 2026-11-30:

| Topic | Decision |
|---|---|
| P2 | Auto-cancel the old PENDING order at PayOS, then create the new one, plus a DB partial unique index |
| P4 | Only `/checkout` changes. `/upgrade-quote` and `/me` keep their current guards |
| P9 | Keep upgrade token behaviour and daily accumulation as they are. **No change** |
| P1 | Profile returns `subscriptionEndTime = null` when the current plan is free (`amount = 0`) |
| Pins: roles | Roles stay unchanged |
| Pins: publish rule | Unpublished context → block only **CUSTOMER and SCHOOL_STUDENT**. A soft-deleted context still blocks every non-manager. The same helper is used for `getPins`/`createPin`/`updatePin`/`deletePin` |
| Local context | Delete cascades like the global soft delete. Restore calls `ContextCascadeRestorer` |

- Project rules:
  - `history-talk-backend-Java/docs/historytalk-overall-business-spec.md` (BUS-SPEC-OVERALL-01)
  - `history-talk-backend-Java/docs/historytalk-overall-technical-guide.md` (TECH-GUIDE-OVERALL-01)
  - `AGENTS.md`

## Global Constraints

**Repository & process**
- Java root: `Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/`. All paths below are relative to it.
- Branch: `fix/payment-quiz-map-audit-fixes`, from `Bao-mainBranch` at commit **`9a32da1`**.
- **Change declaration (user rule):**
  - Each task has a *Change Manifest* table with: file, status, line range (**base `9a32da1` numbering**, shifted ranges noted), and estimated `+`/`−`.
  - Each task ends with a *Change Report* step. Paste the real `git diff --stat` and the `@@` hunk headers of that task's commit. Explain any file outside the manifest, and any `+`/`−` that is off by more than ±30 %.
- Validation (AGENTS.md):
  - Run `mvn -q -DskipTests compile`, then `mvn clean test` (plain `mvn test` gave stale-`target/` NoClassDefFound errors last time).
  - Verify changed endpoints in Swagger when the app can be started.
  - **Never** use `secretKey-prod.properties` to start the app.
- Commit style: `type(scope): description` (e.g. `fix(java): …`). One commit per task. **No push** unless the user asks.
- Shared-risk files (`SecurityConfig`, `JwtAuthenticationFilter`, `application.properties`, `pom.xml`) are **not touched**.

**Business rules (BUS-SPEC-OVERALL-01)**
- §2.7 / §3 "Purchase Tier via PayOS":
  - `/payments/checkout` becomes `hasRole('CUSTOMER')`. This deviates from the matrix, which also lists SCHOOL_ADMIN; the user decided it. SCHOOL_ADMIN keeps the school token top-up flow.
  - `/upgrade-quote` stays `hasAnyRole('CUSTOMER','SCHOOL_ADMIN')`.
- §2.7 FREE tier = "Basic token limit". It is a permanent plan, so the free `user_tier` row's `endTime` is ignored.
- §2.5 "Context-Bound Quizzes": a quiz belongs to its context, so a hidden context (unpublished or deleted) hides its quizzes from learners (Q2). Scoring, explanations and XP (§2.5/§2.6) are not touched.
- §2.9 System Trash: a restore brings back exactly what the soft delete took. This now holds for teacher local contexts too.
- §3 "View Public Contexts": learners see published, live content. Quizzes follow their context (Q2). Pins follow the per-role rule decided above.
- Role names in code: `CUSTOMER, CONTENT_ADMIN, SYSTEM_ADMIN, SCHOOL_ADMIN, TEACHER, SCHOOL_STUDENT` (`UserRole`). The string checks for `STAFF`/`ADMIN` in `MapPinServiceImpl.isAdminRole` are left as they are (roles unchanged).

**Technical rules: TECH-GUIDE-OVERALL-01**
- §1.1: Java is the single source of truth for business logic, RBAC and PayOS payments. **No Python AI-service change.** Every fix here is Java-only.
- §1.2: every table lives in PostgreSQL `historical_schema`. Both migrations qualify their tables with it.
- §2.1 package layering:
  - rules → `service/` (`PaymentService`, `PaymentExpiryScheduler`, `MapPinServiceImpl`, `QuizServiceImpl`, the new `ContextCascadeSoftDeleter`)
  - queries → `repository/`
  - `controller/` only gets the `@PreAuthorize` (T2), never logic
  - errors go through `exception/` (`DataConflictException` → 409, `ResourceNotFoundException` → 404) and `GlobalExceptionHandler`
- §2.2 RBAC: the guide lists `GUEST, STAFF, ADMIN`, but the real `UserRole` enum has only the 6 roles below. This plan follows the **enum**. It adds no role and removes none.
- §2.3 soft delete:
  - Manual filtering only (no `@Where`/`@SQLDelete`).
  - Regular-user queries filter `deletedAt IS NULL`. That is why Q2 adds `hc.deletedAt IS NULL` and why `updateQuestion` rejects deleted questions.
  - Trash/restore paths read deleted rows on purpose (`ContextCascadeRestorer`, `findTrashedByIdAndSchool`).
  - Lazy collections (`context.getQuizzes()`, `session.getMessages()`) are read only inside `@Transactional` methods.
- §4.1 PayOS:
  - "Prevents double-fulfillment and ensures transaction idempotency": this is the basis for T3 (one open tier order, so the upgrade credit can't be spent twice) and T4 (the scheduler must not overwrite a PAID order).
  - HMAC webhook verification (`payOS.webhooks().verify`) is not touched.
  - T3 talks to PayOS only through the SDK's authenticated `paymentRequests().cancel/get`.
- §4.2: the first-login gate and `JwtAuthenticationFilter` are not touched.

**Technical rules: user memory + AGENTS.md (not in TECH-GUIDE)**
- No `@Version`, no `@DynamicUpdate`, no `@Modifying` column-only UPDATE queries. Use plain load-modify-save. The only lock used is the **existing** `PaymentOrderRepository.findByOrderCodeForUpdate` (`PESSIMISTIC_WRITE`), which the webhook already uses.
- A row must be **first loaded by the locking query** in that transaction. Otherwise Hibernate returns the cached, stale instance. So finders that feed a lock return `orderCode` values (`List<Long>`), not entities.
- Flyway: `V<yyyyMMddHHmmss>__desc.sql` under `src/main/resources/db/migration/`. `ddl-auto=none`. This is the existing repo convention.
- Messages (exact copy):
  - `"Phiên thanh toán trước của bạn đang được xử lý. Vui lòng thử lại sau ít phút."` (409, PayOS refused to cancel the old order)
  - `"Bạn đang có một phiên thanh toán khác đang mở. Vui lòng thử lại."` (409, unique index hit)
  - `"Không tìm thấy câu hỏi: " + questionId` (404, soft-deleted question)
  - Pin 404 stays `"Không tìm thấy bối cảnh lịch sử với ID: " + contextId`.
  - PayOS cancellation reason: `"Thay bằng phiên thanh toán mới"`.

**Out of scope:** P3, P5, P6, P7, P9, P10, Q1, Q3–Q8, M1–M4 (except the local restore item and the pin item above), and redundant-code cleanup other than `pinType` and the finder that P8 replaces.

## Change Manifest (all tasks)

| # | File | Status | Lines (base `9a32da1`) | Est. + / − |
|---|---|---|---|---|
| T1 | `src/main/java/com/historytalk/repository/payment/UserTierRepository.java` | Modify | 17-21, 28, 35-38, 45, 50-53, 61 | +6 / −6 |
| T1 | `src/main/java/com/historytalk/service/user/UserServiceImpl.java` | Modify | 70 | +3 / −1 |
| T1 | `src/test/java/com/historytalk/repository/UserTierActiveQueryTest.java` | **Create** | 1-~40 | +40 / −0 |
| T1 | `src/test/java/com/historytalk/service/user/UserServiceImplTest.java` | Modify | after 203 | +28 / −0 |
| T2 | `src/main/java/com/historytalk/controller/payment/PaymentController.java` | Modify | 31-37 | +2 / −1 |
| T2 | `src/test/java/com/historytalk/controller/payment/PaymentControllerTest.java` | Modify | imports, end of class | +16 / −0 |
| T3 | `src/main/resources/db/migration/V20261130100000__one_pending_tier_order_per_user.sql` | **Create** | 1-~25 | +25 / −0 |
| T3 | `src/main/java/com/historytalk/repository/payment/PaymentOrderRepository.java` | Modify | after 28 | +10 / −0 |
| T3 | `src/main/java/com/historytalk/service/payment/PaymentService.java` | Modify | imports, after 70, 95, after 128 (new private method) | +50 / −1 |
| T3 | `src/test/java/com/historytalk/service/payment/PaymentServiceTest.java` | Modify | 117-145 (`save`→`saveAndFlush` stubs), after 166 | +120 / −2 |
| T4 | `src/main/java/com/historytalk/repository/payment/PaymentOrderRepository.java` | Modify | 33-44 (= 43-54 after T3) | +9 / −12 |
| T4 | `src/main/java/com/historytalk/service/payment/PaymentExpiryScheduler.java` | Modify | 38-63 | +16 / −15 |
| T4 | `src/test/java/com/historytalk/service/payment/PaymentSchedulersTest.java` | Modify | 37-67, after 67 | +40 / −12 |
| T5 | `src/main/java/com/historytalk/repository/QuizRepository.java` | Modify | 22-50 | +8 / −3 |
| T5 | `src/main/java/com/historytalk/service/quiz/QuizServiceImpl.java` | Modify | after 524 | +3 / −0 |
| T5 | `src/test/java/com/historytalk/repository/QuizCustomerVisibilityQueryTest.java` | **Create** | 1-~40 | +40 / −0 |
| T5 | `src/test/java/com/historytalk/service/quiz/QuizServiceImplTest.java` | Modify | after `updateQuestion_notLinkedToQuiz_rejected` (≈240) | +22 / −0 |
| T6 | `src/main/java/com/historytalk/service/map/MapPinServiceImpl.java` | Modify | 57-60, 122-129, 182, 222, 317-325 | +20 / −11 |
| T6 | `src/test/java/com/historytalk/service/map/MapPinServiceImplTest.java` | Modify | after 152 | +110 / −0 |
| T7 | `src/main/resources/db/migration/V20261130100100__drop_map_pin_pin_type.sql` | **Create** | 1-3 | +3 / −0 |
| T7 | `src/main/java/com/historytalk/service/map/MapPinServiceImpl.java` | Modify | 22, 33, 113-131, 142, 300 (shifted by T6) | +2 / −14 |
| T7 | `src/main/java/com/historytalk/entity/map/MapPin.java` | Modify | 51-57 | +0 / −7 |
| T7 | `src/main/java/com/historytalk/dto/map/CreateMapPinRequest.java` | Modify | 19-24 | +0 / −6 |
| T7 | `src/main/java/com/historytalk/dto/map/MapPinResponse.java` | Modify | 26-31 | +0 / −6 |
| T7 | `src/main/java/com/historytalk/service/map/MapPinService.java` | Modify | 22-25 | +3 / −4 |
| T7 | `src/main/java/com/historytalk/controller/map/MapPinController.java` | Modify | 73-74, 81-82 | +4 / −4 |
| T7 | `src/test/java/com/historytalk/service/map/MapPinServiceImplTest.java` | Modify | after `jsonDoesNotExposePathGeoJson` (base 90) | +12 / −0 |
| T8 | `src/main/java/com/historytalk/service/historicalContext/ContextCascadeSoftDeleter.java` | **Create** | 1-~60 | +60 / −0 |
| T8 | `src/main/java/com/historytalk/service/historicalContext/HistoricalContextServiceImpl.java` | Modify | 20, 23, 46-47, 278-301 | +3 / −29 |
| T8 | `src/main/java/com/historytalk/service/localcontent/LocalContentServiceImpl.java` | Modify | imports 49-50, after 98, 343-345, 1590-1593 | +9 / −2 |
| T8 | `src/test/java/com/historytalk/service/historicalContext/ContextCascadeSoftDeleterTest.java` | **Create** | 1-~120 | +120 / −0 |
| T8 | `src/test/java/com/historytalk/service/historicalContext/HistoricalContextServiceImplTest.java` | Modify | 128-189 | +22 / −62 |
| T8 | `src/test/java/com/historytalk/service/localcontent/LocalContentTrashTest.java` | Modify | imports, after 56 (mocks), end of class | +55 / −0 |
| | **Total** | 30 distinct files (6 new) | | **≈ +861 / −198** |

## Review Focus

These are the most likely ways the fixes break for a real user that the task tests would not catch otherwise. Each one has its test added to the owning task.

1. **The old order's link was already cancelled at PayOS, but our row is still PENDING.** This happens when new-link creation failed after the cancel and the transaction rolled back. Expected: the next checkout must not get stuck on 409 for 15 minutes. The cancel helper asks PayOS for the link status, sees `CANCELLED`/`EXPIRED`, marks the row, and proceeds. Pinned in T3 (`…cancelRefused_linkAlreadyCancelled_marksCancelledAndProceeds`).
2. **The old order is paid at PayOS while the user starts a new checkout.** Expected: 409. No new order is created and the old row is not touched, so the webhook can still fulfil it. Pinned in T3 (`…cancelRefused_linkPaid_throwsConflictAndCreatesNothing`).
3. **The webhook marks an order PAID between the scheduler's read and its write.** Expected: the order stays PAID, and its fulfillment fields are not overwritten with stale values. Pinned in T4 (`expirePendingOrders_orderPaidMeanwhile_staysPaid`).
4. **TEACHER pins on an unpublished global context (new rule).** Expected: they can list, create, update and delete their own USER pin. On a soft-deleted context they get 404. SCHOOL_STUDENT gets 404 on both. Pinned in T6.
5. **A user with only the free row, whose `endTime` passed long ago.** Expected: daily tokens are added again, and the profile shows the free tier with `subscriptionEndTime = null`. A paid plan still wins over the free row (`ORDER BY t.amount DESC`). Pinned in T1.

Manual checks (no unit test possible):
- The JPQL in T1, T4 and T5 parses at boot. Start the app against the dev DB with **dev** env vars.
- Both migrations apply on a copy of the dev DB.
- `LocalContentServiceImpl.findLocalContextOwned` / `requireLocalContext` exclude trashed rows. Otherwise `applyStatus(ACTIVE)` (`:809`) would revive a trashed context without its children. Read and confirm in T8, then report.

---

### Task 1: P1 — the free plan never expires

**Files:**
- Modify: `src/main/java/com/historytalk/repository/payment/UserTierRepository.java:17-61`
- Modify: `src/main/java/com/historytalk/service/user/UserServiceImpl.java:70`
- Create: `src/test/java/com/historytalk/repository/UserTierActiveQueryTest.java`
- Test: `src/test/java/com/historytalk/service/user/UserServiceImplTest.java`

**Interfaces:**
- Produces: signatures stay the same. `findCurrentActiveByUid`, `findAllActiveByUid` and `findCurrentActiveByUidForUpdate` now also return free rows (`t.amount = 0`) whatever their `endTime`.

| File | Status | Lines | + / − |
|---|---|---|---|
| UserTierRepository.java | Modify | 17-21, 28, 35-38, 45, 50-53, 61 | +6 / −6 |
| UserServiceImpl.java | Modify | 70 | +3 / −1 |
| UserTierActiveQueryTest.java | Create | 1-~40 | +40 / −0 |
| UserServiceImplTest.java | Modify | after 203 | +28 / −0 |

- [ ] **Step 1: Write the failing tests**

`UserTierActiveQueryTest` uses the same reflection style as `QuizNativeQueryColumnsTest`:
```java
@Test
void activeQueriesIgnoreEndTimeForFreeTier() {
    for (String name : List.of("findCurrentActiveByUid", "findAllActiveByUid", "findCurrentActiveByUidForUpdate")) {
        String jpql = queryOf(UserTierRepository.class, name);   // first declared method with that name
        assertThat(jpql).as(name).containsPattern("(?s)AND\\s+\\(ut\\.endTime > :now OR t\\.amount = 0\\)");
    }
}
```
`UserServiceImplTest`:
```java
@Test
void freeOnlyUserWithExpiredRow_getsDailyTokensAndNoEndTime() {
    // free Tier amount 0, limitedToken 20; UserTier endTime = now - 60 days, isActive true
    // user token 5, lastTokenResetAt yesterday
    // stub findCurrentActiveByUid -> Optional.of(freeSub), findAllActiveByUid -> List.of(freeSub)
    userService.getMyProfile(userId.toString());
    assertThat(user.getToken()).isEqualTo(25);
    verify(userMapper).toProfileResponse(eq(user), eq(free), isNull());   // or assert response.getSubscriptionEndTime() is null if the mapper is real
}

@Test
void paidUser_keepsSubscriptionEndTime() {
    // pro sub endTime = now + 29 days -> mapper receives that exact endTime
}
```

- [ ] **Step 2: Run them and confirm they fail**

Run: `mvn -q test -Dtest=UserTierActiveQueryTest,UserServiceImplTest`

Expected: FAIL. The pattern is missing, and the mapper receives the free row's `endTime`.

- [ ] **Step 3: Implement**

In each of the 3 queries, replace `AND ut.endTime > :now` with `AND (ut.endTime > :now OR t.amount = 0)`. Then update the three javadocs: "non-expired" becomes "non-expired (the free plan never expires)". Remove the stale "Used exclusively in PaymentWebhookService" claim at 51-52 and write "Currently unused".

In `UserServiceImpl:70`:
```java
LocalDateTime subEndTime = activeSubOpt
        .filter(ut -> ut.getTier() != null && ut.getTier().getAmount() != null && ut.getTier().getAmount() > 0)
        .map(UserTier::getEndTime).orElse(null);
```

- [ ] **Step 4: Run them and confirm they pass**

Run: `mvn -q test -Dtest=UserTierActiveQueryTest,UserServiceImplTest,PaymentFulfillmentServiceTest,PaymentServiceUpgradeTest`

Expected: PASS. The fulfillment and upgrade tests already filter `amount > 0`, so they are unchanged.

- [ ] **Step 5: Commit**

`fix(java): treat the free tier as non-expiring in active subscription queries`

- [ ] **Step 6: Change Report**

Paste `git show --stat HEAD` and the `@@` hunk headers. Compare them with the table above.

---

### Task 2: P4 — `/payments/checkout` is CUSTOMER-only

**Files:**
- Modify: `src/main/java/com/historytalk/controller/payment/PaymentController.java:31-37`
- Test: `src/test/java/com/historytalk/controller/payment/PaymentControllerTest.java`

| File | Status | Lines | + / − |
|---|---|---|---|
| PaymentController.java | Modify | 31-37 | +2 / −1 |
| PaymentControllerTest.java | Modify | imports, end of class | +16 / −0 |

- [ ] **Step 1: Write the failing test**

The MockMvc setup is standalone and does not enforce method security, so the test reads the annotation:
```java
@Test
void createCheckout_isCustomerOnly() throws Exception {
    Method m = PaymentController.class.getMethod("createCheckout", CreatePaymentRequest.class);
    assertThat(m.getAnnotation(PreAuthorize.class)).isNotNull()
            .extracting(PreAuthorize::value).isEqualTo("hasRole('CUSTOMER')");
}
```

- [ ] **Step 2: Run it and confirm it fails**

Run: `mvn -q test -Dtest=PaymentControllerTest`

Expected: FAIL (annotation is null).

- [ ] **Step 3: Implement**

Add `@PreAuthorize("hasRole('CUSTOMER')")` to `createCheckout`. `PreAuthorize` is already imported. Change the javadoc "Requires authentication" to "Requires CUSTOMER role (SCHOOL_ADMIN buys tokens through the school top-up flow)".

- [ ] **Step 4: Run it and confirm it passes**

Run: `mvn -q test -Dtest=PaymentControllerTest`

Expected: PASS. The existing IT-PAY tests use `ROLE_CUSTOMER` and still pass.

- [ ] **Step 5: Commit**

`fix(java): restrict PayOS tier checkout to CUSTOMER`

- [ ] **Step 6: Change Report**

Same format as Task 1.

---

### Task 3: P2 — one open tier checkout per user (auto-cancel the old one)

**Files:**
- Create: `src/main/resources/db/migration/V20261130100000__one_pending_tier_order_per_user.sql`
- Modify: `src/main/java/com/historytalk/repository/payment/PaymentOrderRepository.java` (after 28)
- Modify: `src/main/java/com/historytalk/service/payment/PaymentService.java:61-128`
- Test: `src/test/java/com/historytalk/service/payment/PaymentServiceTest.java`

**Interfaces:**
- Produces in `PaymentOrderRepository`:
  ```java
  @Query("SELECT o.orderCode FROM PaymentOrder o WHERE o.user.uid = :uid AND o.status = :status AND o.orderType = :orderType")
  List<Long> findOrderCodesByUserAndStatusAndType(@Param("uid") UUID uid,
          @Param("status") PaymentOrderStatus status, @Param("orderType") PaymentOrderType orderType);
  ```
- Produces (private) in `PaymentService`: `void closeOpenTierOrders(UUID uid, LocalDateTime now)`.

| File | Status | Lines | + / − |
|---|---|---|---|
| V20261130100000__one_pending_tier_order_per_user.sql | Create | 1-~25 | +25 / −0 |
| PaymentOrderRepository.java | Modify | after 28 | +10 / −0 |
| PaymentService.java | Modify | imports, after 70, 95, after 128 | +50 / −1 |
| PaymentServiceTest.java | Modify | 117-145, after 166 | +120 / −2 |

- [ ] **Step 1: Write the migration**

```sql
-- At most one open (PENDING) tier checkout per user: blocks two upgrade orders spending the same credit.
-- 1. Close PENDING tier orders whose link already expired.
UPDATE historical_schema.payment_order
   SET status = 'EXPIRED', updated_at = (now() AT TIME ZONE 'UTC')
 WHERE status = 'PENDING' AND order_type = 'TIER_SUBSCRIPTION'
   AND expired_at <= (now() AT TIME ZONE 'UTC');
-- 2. Keep only the newest remaining PENDING tier order per user.
WITH ranked AS (
    SELECT order_id, ROW_NUMBER() OVER (PARTITION BY uid ORDER BY created_at DESC) AS rn
      FROM historical_schema.payment_order
     WHERE status = 'PENDING' AND order_type = 'TIER_SUBSCRIPTION')
UPDATE historical_schema.payment_order p
   SET status = 'CANCELLED', updated_at = (now() AT TIME ZONE 'UTC')
  FROM ranked r
 WHERE p.order_id = r.order_id AND r.rn > 1;
-- 3. Enforce it.
CREATE UNIQUE INDEX IF NOT EXISTS ux_payment_order_one_pending_tier
    ON historical_schema.payment_order (uid)
 WHERE status = 'PENDING' AND order_type = 'TIER_SUBSCRIPTION';
```

- [ ] **Step 2: Write the failing tests** (in `PaymentServiceTest`)

```java
// all: valid paid tier, no active paid sub, payOS deep-stubbed create() returns a link
@Test void createPayOSCheckout_openOrderExists_cancelsItAtPayOSThenCreatesNew()
    // findOrderCodesByUserAndStatusAndType(userId, PENDING, TIER_SUBSCRIPTION) -> [111L]
    // findByOrderCodeForUpdate(111L) -> old PENDING, expiredAt now+10min
    // verify(payOS.paymentRequests()).cancel(111L, "Thay bằng phiên thanh toán mới")
    // old.getStatus() == CANCELLED; verify(paymentOrderRepository).save(old); new order saved via saveAndFlush
@Test void createPayOSCheckout_openOrderPastExpiry_marksExpiredWithoutPayOSCall()
    // old expiredAt now-1min -> EXPIRED; verify(payOS.paymentRequests(), never()).cancel(anyLong(), anyString())
@Test void createPayOSCheckout_openOrderAlreadyClosedMeanwhile_isSkipped()
    // lock returns status PAID -> untouched, no cancel call, new order created
@Test void createPayOSCheckout_cancelRefused_linkAlreadyCancelled_marksCancelledAndProceeds()
    // cancel throws RuntimeException; payOS.paymentRequests().get(111L).getStatus() == PaymentLinkStatus.CANCELLED
    // -> old CANCELLED, new order created
@Test void createPayOSCheckout_cancelRefused_linkPaid_throwsConflictAndCreatesNothing()
    // cancel throws; get(...).getStatus() == PAID
    // -> DataConflictException "Phiên thanh toán trước của bạn đang được xử lý. Vui lòng thử lại sau ít phút."
    // old status stays PENDING; verify(paymentOrderRepository, never()).saveAndFlush(any())
@Test void createPayOSCheckout_uniqueIndexHit_throwsConflictWithoutPayOSLink()
    // saveAndFlush throws DataIntegrityViolationException
    // -> DataConflictException "Bạn đang có một phiên thanh toán khác đang mở. Vui lòng thử lại."
    // verify(payOS.paymentRequests(), never()).create(any())
@Test void createPayOSCheckout_downgradeRejected_doesNotTouchOpenOrder()
    // quote throws InvalidRequestException -> findOrderCodesByUserAndStatusAndType never called
```
Update the existing happy-path test (117-145) so it stubs and verifies `saveAndFlush` for the first save.

- [ ] **Step 3: Run them and confirm they fail**

Run: `mvn -q test -Dtest=PaymentServiceTest`

Expected: FAIL (method missing, no cancel call).

- [ ] **Step 4: Implement**

Order inside `createPayOSCheckout`:
1. Load the user, the tier and the quote. The quote may throw; this happens **before** any order is touched.
2. Call `closeOpenTierOrders(uid, now)`.
3. Build the order, then call `saveAndFlush`. Catch `DataIntegrityViolationException` → throw `DataConflictException(<unique msg>)`.
4. Create the PayOS link, then `save` (unchanged).

`closeOpenTierOrders` does this for each code from the new finder:
- `findByOrderCodeForUpdate(code)`. Skip the order unless its status is still `PENDING`.
- If `expiredAt` is not after `now`, set it to `EXPIRED`.
- Otherwise call `payOS.paymentRequests().cancel(code, "Thay bằng phiên thanh toán mới")` and set it to `CANCELLED`.
- If `cancel` throws, read `payOS.paymentRequests().get(code).getStatus()`:
  - `CANCELLED` → set `CANCELLED`
  - `EXPIRED` → set `EXPIRED`
  - anything else, or if `get` throws → throw `DataConflictException(<processing msg>)`
- `save(order)` after each status change.

Log every closed order at INFO with orderCode, uid and the new status.

- [ ] **Step 5: Run them and confirm they pass**

Run: `mvn -q test -Dtest=PaymentServiceTest,PaymentServiceUpgradeTest,PaymentWebhookReplayTest`

Expected: PASS.

- [ ] **Step 6: Commit**

`fix(java): allow one open tier checkout per user and cancel the previous link`

- [ ] **Step 7: Change Report**

Same format as Task 1. Also say whether the migration was applied to a dev-DB copy, or why it couldn't be.

---

### Task 4: P8 — the expiry scheduler re-checks under the order lock

**Files:**
- Modify: `src/main/java/com/historytalk/repository/payment/PaymentOrderRepository.java:33-44` (≈43-54 after T3)
- Modify: `src/main/java/com/historytalk/service/payment/PaymentExpiryScheduler.java:38-63`
- Test: `src/test/java/com/historytalk/service/payment/PaymentSchedulersTest.java`

**Interfaces:**
- Consumes: `findByOrderCodeForUpdate(Long)` (existing).
- Produces: `List<Long> findExpiredOrderCodes(PaymentOrderStatus status, LocalDateTime now)`. It uses the same `WHERE` as the old query: `status = :status AND expiredAt <= :now AND deletedAt IS NULL`, and selects `o.orderCode`. It **replaces** `findExpiredPendingOrders`, which is deleted because the scheduler was its only caller.

| File | Status | Lines | + / − |
|---|---|---|---|
| PaymentOrderRepository.java | Modify | 33-44 (≈43-54 after T3) | +9 / −12 |
| PaymentExpiryScheduler.java | Modify | 38-63 | +16 / −15 |
| PaymentSchedulersTest.java | Modify | 37-67, after 67 | +40 / −12 |

- [ ] **Step 1: Write the failing tests**

Split the existing `paymentExpiryScheduler_ExpiresOrdersAndSubscriptions` into an order part and a subscription part. Keep the subscription assertions unchanged.
```java
@Test void expirePendingOrders_stillPending_marksExpired()
    // findExpiredOrderCodes(PENDING, any) -> [2026111299L]; findByOrderCodeForUpdate -> PENDING order
    // status EXPIRED; verify(paymentOrderRepository).save(order)
@Test void expirePendingOrders_orderPaidMeanwhile_staysPaid()
    // lock returns order with status PAID, fulfillmentStatus FULFILLED
    // status PAID, fulfillmentStatus FULFILLED; verify(paymentOrderRepository, never()).save(any())
```

- [ ] **Step 2: Run them and confirm they fail**

Run: `mvn -q test -Dtest=PaymentSchedulersTest`

Expected: FAIL to compile (`findExpiredOrderCodes` doesn't exist).

- [ ] **Step 3: Implement**

Add the finder and delete the old one.

In `expirePendingOrders`:
- Loop over the codes.
- `findByOrderCodeForUpdate(code)`, then `filter(status == PENDING)`, set `EXPIRED`, and `save`.
- Log the count actually expired.

Update the method javadoc so it states that the per-order lock is re-checked.

- [ ] **Step 4: Run them and confirm they pass**

Run: `mvn -q test -Dtest=PaymentSchedulersTest`

Expected: PASS.

- [ ] **Step 5: Commit**

`fix(java): re-check order status under lock before expiring it`

- [ ] **Step 6: Change Report**

Same format as Task 1.

---

### Task 5: Q2 + updateQuestion — hidden contexts hide their quizzes; deleted questions cannot be edited

**Files:**
- Modify: `src/main/java/com/historytalk/repository/QuizRepository.java:22-50`
- Modify: `src/main/java/com/historytalk/service/quiz/QuizServiceImpl.java:523-524`
- Create: `src/test/java/com/historytalk/repository/QuizCustomerVisibilityQueryTest.java`
- Test: `src/test/java/com/historytalk/service/quiz/QuizServiceImplTest.java`

**Interfaces:** signatures stay the same. `findAllActiveForCustomer` and `findActiveById` now also need `hc.isPublished = true AND hc.deletedAt IS NULL`. Their callers are `getAllQuizzesForCustomer:106`, `getQuizByIdForCustomer:127` and `startQuiz:141`. A hidden context gives the existing 404 "Không tìm thấy quiz: …".

| File | Status | Lines | + / − |
|---|---|---|---|
| QuizRepository.java | Modify | 22-50 | +8 / −3 |
| QuizServiceImpl.java | Modify | after 524 | +3 / −0 |
| QuizCustomerVisibilityQueryTest.java | Create | 1-~40 | +40 / −0 |
| QuizServiceImplTest.java | Modify | after ≈240 | +22 / −0 |

- [ ] **Step 1: Write the failing tests**

```java
// QuizCustomerVisibilityQueryTest (reflection, like QuizNativeQueryColumnsTest)
@Test void customerQueriesRequirePublishedLiveContext() {
    for (String name : List.of("findAllActiveForCustomer", "findActiveById")) {
        String jpql = queryOf(QuizRepository.class, name);
        assertThat(jpql).as(name).contains("hc.isPublished = true").contains("hc.deletedAt IS NULL");
    }
}
// QuizServiceImplTest
@Test void updateQuestion_softDeletedQuestion_throwsNotFoundAndSavesNothing()
    // quiz found + modifiable; question.deletedAt = now
    // -> ResourceNotFoundException "Không tìm thấy câu hỏi: " + questionId; verify(questionRepository, never()).save(any())
```

- [ ] **Step 2: Run them and confirm they fail**

Run: `mvn -q test -Dtest=QuizCustomerVisibilityQueryTest,QuizServiceImplTest`

Expected: FAIL.

- [ ] **Step 3: Implement**

- In `findActiveById`, alias the join: `LEFT JOIN FETCH q.historicalContext hc`.
- Add `AND hc.isPublished = true AND hc.deletedAt IS NULL` to both queries.
- Update both javadocs: "…of a published, non-deleted context".
- In `updateQuestion`, right after the question is loaded (`:524`):
  ```java
  if (question.getDeletedAt() != null) throw new ResourceNotFoundException("Không tìm thấy câu hỏi: " + questionId);
  ```

- [ ] **Step 4: Run them and confirm they pass**

Run: `mvn -q test -Dtest=QuizCustomerVisibilityQueryTest,QuizServiceImplTest,QuizServiceImplImportTest`

Expected: PASS.

- [ ] **Step 5: Commit**

`fix(java): hide quizzes of hidden contexts from learners and reject edits to deleted questions`

- [ ] **Step 6: Change Report**

Same format as Task 1.

---

### Task 6: Pin publish rule — only CUSTOMER and SCHOOL_STUDENT are blocked on unpublished contexts

**Files:**
- Modify: `src/main/java/com/historytalk/service/map/MapPinServiceImpl.java:57-60, 122-129, 182, 222, 317-325`
- Test: `src/test/java/com/historytalk/service/map/MapPinServiceImplTest.java`

**Interfaces:**
- Produces (private):
  - `void assertContextOpenToLearners(HistoricalContext context, String contextId, String role)`. It throws a 404 if `deletedAt != null`, **or** if the context is unpublished and `isPublishRestrictedRole(role)` is true.
  - `boolean isPublishRestrictedRole(String role)`: true for `CUSTOMER` / `SCHOOL_STUDENT`, case-insensitive.

  It replaces the 2-arg helper at 317-325. Who reaches the helper is unchanged: managers (`canManageOfficialPins`), admins (`isAdminRole`) and same-school edu managers in `getPins` still skip it.

| File | Status | Lines | + / − |
|---|---|---|---|
| MapPinServiceImpl.java | Modify | 57-60, 122-129, 182, 222, 317-325 | +20 / −11 |
| MapPinServiceImplTest.java | Modify | after 152 | +110 / −0 |

- [ ] **Step 1: Write the failing tests**

Use a global context (`school == null`), unpublished unless stated otherwise:
```java
@Test void getPins_teacherOnUnpublishedContext_returnsPins()            // TEACHER, no 404, repo finder called
@Test void getPins_schoolStudentOnUnpublishedContext_throwsNotFound()
@Test void createPin_teacherOnUnpublishedContext_savesUserPin()         // saved pinOwnerType == "USER"
@Test void createPin_schoolStudentOnUnpublishedContext_throwsNotFound() // verify(mapPinRepository, never()).save(any())
@Test void updatePin_teacherOwnPinOnUnpublishedContext_updates()
@Test void deletePin_teacherOwnPinOnSoftDeletedContext_throwsNotFound() // published=true, deletedAt set; never delete
```
Existing tests at 93-135 (CUSTOMER / SCHOOL_STUDENT) must stay green without edits.

- [ ] **Step 2: Run them and confirm they fail**

Run: `mvn -q test -Dtest=MapPinServiceImplTest`

Expected: the 3 TEACHER-allowed tests FAIL with 404.

- [ ] **Step 3: Implement**

Pass `role` to the helper at 59, 182 and 222. In `createPin`'s regular-user branch, replace the inline publish check (124-128) with `assertContextOpenToLearners(context, contextId, role)`. Keep the deleted check at 106-108, which applies to everyone. Update the helper javadoc to describe the per-role rule and say it was decided on 2026-11-30.

- [ ] **Step 4: Run them and confirm they pass**

Run: `mvn -q test -Dtest=MapPinServiceImplTest`

Expected: PASS.

- [ ] **Step 5: Commit**

`fix(java): block only customers and school students from pins on unpublished contexts`

- [ ] **Step 6: Change Report**

Same format as Task 1.

---

### Task 7: Remove `pinType` from code and DB

**Files:**
- Create: `src/main/resources/db/migration/V20261130100100__drop_map_pin_pin_type.sql`
- Modify: `MapPinServiceImpl.java`, `MapPin.java`, `CreateMapPinRequest.java`, `MapPinResponse.java`, `MapPinService.java`, `MapPinController.java` (lines in the table)
- Test: `src/test/java/com/historytalk/service/map/MapPinServiceImplTest.java`

| File | Status | Lines | + / − |
|---|---|---|---|
| V20261130100100__drop_map_pin_pin_type.sql | Create | 1-3 | +3 / −0 |
| MapPinServiceImpl.java | Modify | 22 (`Set` import), 33, 113-131 (the `pinType` local + 4 comment lines), 142, 300; shifted by T6 | +2 / −14 |
| MapPin.java | Modify | 51-57 | +0 / −7 |
| CreateMapPinRequest.java | Modify | 19-24 | +0 / −6 |
| MapPinResponse.java | Modify | 26-31 | +0 / −6 |
| MapPinService.java | Modify | 22-25 (javadoc) | +3 / −4 |
| MapPinController.java | Modify | 73-74, 81-82 (javadoc + `@Operation` text) | +4 / −4 |
| MapPinServiceImplTest.java | Modify | after base 90 | +12 / −0 |

- [ ] **Step 1: Write the failing test**

```java
@Test void jsonDoesNotExposePinType() throws Exception {
    String json = objectMapper.writeValueAsString(MapPinResponse.builder().pinId(UUID.randomUUID()).build());
    assertThat(json).doesNotContain("pinType");
}
```
Use the same `objectMapper` setup as `jsonDoesNotExposePathGeoJson`.

- [ ] **Step 2: Run it and confirm it fails**

Run: `mvn -q test -Dtest=MapPinServiceImplTest#jsonDoesNotExposePinType`

Expected: FAIL (`"pinType":null` is present).

- [ ] **Step 3: Implement**

Migration:
```sql
-- pin_type (ALLIED_FORCE / ENEMY_FORCE) was never set by any code path; the FE does not use it.
ALTER TABLE historical_schema.map_pin DROP COLUMN IF EXISTS pin_type;
```
Delete the field, its builder calls, `VALID_PIN_TYPES` and the `java.util.Set` import (T6 does not use `Set`). Remove `pinType` from the javadoc and Swagger text. Afterwards, `grep -rniE "pinType|pin_type" src/main/java src/test/java` must return nothing.

- [ ] **Step 4: Run them and confirm they pass**

Run: `mvn -q -DskipTests compile && mvn -q test -Dtest=MapPinServiceImplTest`

Expected: PASS, and the grep is empty.

- [ ] **Step 5: Commit**

`refactor(java): drop unused map pin pinType from code and schema`

- [ ] **Step 6: Change Report**

Same format as Task 1, plus the grep output.

---

### Task 8: Local context delete/restore uses the same cascade as global contexts

**Files:**
- Create: `src/main/java/com/historytalk/service/historicalContext/ContextCascadeSoftDeleter.java`
- Modify: `src/main/java/com/historytalk/service/historicalContext/HistoricalContextServiceImpl.java:20, 23, 46-47, 278-301`
- Modify: `src/main/java/com/historytalk/service/localcontent/LocalContentServiceImpl.java:49-50, after 98, 343-345, 1590-1593`
- Create: `src/test/java/com/historytalk/service/historicalContext/ContextCascadeSoftDeleterTest.java`
- Test: `HistoricalContextServiceImplTest.java`, `LocalContentTrashTest.java`

**Interfaces:**
- Consumes:
  - `ContextCascadeRestorer.restoreChildren(UUID contextId, LocalDateTime contextDeletedAt)` (existing)
  - `MapPinService.softDeleteAllPinsForContext(String, LocalDateTime)` (existing)
- Produces: `@Component ContextCascadeSoftDeleter`, which depends on `ChatSessionRepository` and `MapPinService`.
  - Method: `@Transactional public void softDeleteChildren(HistoricalContext context, LocalDateTime deletedAt)`.
  - Body: the current `HistoricalContextServiceImpl:278-301` moved **verbatim**. It stamps only live sessions, messages and quizzes, then calls the pins with `deletedAt`.
  - Documents stay in `softDeleteContext`. Local delete never touched documents, and local restore doesn't restore them.

| File | Status | Lines | + / − |
|---|---|---|---|
| ContextCascadeSoftDeleter.java | Create | 1-~60 | +60 / −0 |
| HistoricalContextServiceImpl.java | Modify | 20, 23, 46-47, 278-301 | +3 / −29 |
| LocalContentServiceImpl.java | Modify | 49-50 (add `ChronoUnit`), after 98 (2 fields), 343-345, 1590-1593 | +9 / −2 |
| ContextCascadeSoftDeleterTest.java | Create | 1-~120 | +120 / −0 |
| HistoricalContextServiceImplTest.java | Modify | 128-189 | +22 / −62 |
| LocalContentTrashTest.java | Modify | imports, after 56, end | +55 / −0 |

- [ ] **Step 1: Write the failing tests**

`ContextCascadeSoftDeleterTest` takes over the three behaviour tests from `HistoricalContextServiceImplTest:128-189`. Keep their assertions, but call `softDeleteChildren(context, ts)` directly:
```java
@Test void softDeleteChildren_softDeletesQuizzesButKeepsQuestions()
@Test void softDeleteChildren_stampsSessionsMessagesQuizzesAndPinsWithGivenTimestamp() // verify(mapPinService).softDeleteAllPinsForContext(contextId, ts)
@Test void softDeleteChildren_keepsTimestampOfChildrenDeletedEarlier()
```
`HistoricalContextServiceImplTest`: replace 128-189 with
```java
@Test void softDeleteContext_delegatesChildrenWithContextMicrosecondTimestamp()
    // captor on contextCascadeSoftDeleter.softDeleteChildren(eq(context), ts)
    // ts == context.getDeletedAt(); ts.getNano() % 1_000 == 0
```
`LocalContentTrashTest`: add `@Mock ContextCascadeSoftDeleter` and `@Mock ContextCascadeRestorer`.
```java
@Test void deleteLocalContext_cascadesChildrenWithContextMicrosecondTimestamp()
    // owned, unassigned ctx -> verify(contextCascadeSoftDeleter).softDeleteChildren(ctx, ctx.getDeletedAt()); nano % 1_000 == 0
@Test void restoreLocalContext_restoresChildrenWithTheTrashedTimestamp()
    // trashedContext.deletedAt = T -> verify(contextCascadeRestorer).restoreChildren(trashedContext.getContextId(), T)
@Test void restoreLocalContext_otherTeacher_restoresNothing()
    // existing forbidden path -> verifyNoInteractions(contextCascadeRestorer)
```
Check the stubs `deleteLocalContext` needs (`resolveSchool`, `findLocalContextOwned`, `ensureNotReferencedByAssignment`) against the mocks already in the class. Add only what is missing.

- [ ] **Step 2: Run them and confirm they fail**

Run: `mvn -q test -Dtest=ContextCascadeSoftDeleterTest,HistoricalContextServiceImplTest,LocalContentTrashTest`

Expected: FAIL (the class doesn't exist, no cascade calls).

- [ ] **Step 3: Implement**

1. Create the component with the moved body, and a javadoc that names both callers.
2. In `HistoricalContextServiceImpl`:
   - Replace 278-301 with `contextCascadeSoftDeleter.softDeleteChildren(context, now);`.
   - Replace the fields `chatSessionRepository` and `mapPinService` (their only uses were 281 and 301) with `private final ContextCascadeSoftDeleter contextCascadeSoftDeleter;`.
   - Delete the imports at 20 and 23.
3. In `LocalContentServiceImpl`:
   - Add the two fields after 98, written as fully-qualified types to match the file's style.
   - `deleteLocalContext`:
     ```java
     LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
     ctx.setDeletedAt(now); localContextRepo.save(ctx);
     contextCascadeSoftDeleter.softDeleteChildren(ctx, now);
     ```
   - `restoreLocalContext`: read `LocalDateTime deletedAt = ctx.getDeletedAt();` **before** `setDeletedAt(null)`. After the save, call `contextCascadeRestorer.restoreChildren(ctx.getContextId(), deletedAt)`.
4. Read `findLocalContextOwned` and `requireLocalContext`. Confirm they exclude trashed rows (Review Focus) and record the answer in the Change Report. Do **not** change them in this plan.

- [ ] **Step 4: Run them and confirm they pass**

Run: `mvn -q test -Dtest=ContextCascadeSoftDeleterTest,ContextCascadeRestorerTest,HistoricalContextServiceImplTest,LocalContentTrashTest,TrashServiceImplTest`

Expected: PASS.

- [ ] **Step 5: Commit**

`fix(java): cascade teacher local-context delete and restore like global contexts`

- [ ] **Step 6: Change Report**

Same format as Task 1, plus the trashed-row finder answer.

---

### Task 9: Full validation and final summary

- [ ] **Step 1:** `mvn -q -DskipTests compile`. Expected: no output, exit 0.
- [ ] **Step 2:** `mvn clean test`. Expected: `BUILD SUCCESS`. Record the test count: the baseline is 739, and this plan adds about 30.
- [ ] **Step 3:** If dev env vars are available (never `secretKey-prod.properties`), run `mvn spring-boot:run`. Confirm that Flyway applies `V20261130100000` and `V20261130100100`, and that Hibernate boots, which proves the JPQL from T1/T4/T5 parses. In Swagger, check:
  - `/payments/checkout` as CUSTOMER → 200, and as SCHOOL_ADMIN → 403
  - a second checkout cancels the first
  - `/quizzes` hides quizzes of an unpublished context
  - the map-pins create/update flows for TEACHER and SCHOOL_STUDENT

  If the app can't be started, say so and name the missing variable.
- [ ] **Step 4: Final Change Report.**
  - `git diff --stat 9a32da1..HEAD`
  - the manifest table with the real numbers next to the estimates
  - every deviation over ±30 %
  - the trashed-row finder answer from T8
- [ ] **Step 5:** Hand off with superpowers:finishing-a-development-branch. No push without the user's say-so.
