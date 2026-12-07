# Tier Features and Upgrade Rules Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:**
- A system admin chooses which features each tier has (tick boxes over a fixed catalog). The backend enforces them for B2C customers.
- Purchases follow new rules:
  - no buying ahead;
  - mid-cycle only upgrades to a tier with strictly more features;
  - plans are 1 or 12 months only.

**Architecture:**
- **Data:** a fixed `feature` catalog plus a `tier_feature` join table, seeded by a Flyway migration. `Tier` exposes `Set<FeatureCode> features` (`@ElementCollection` over `tier_feature`).
- **Access check:** `FeatureAccessService` resolves a user's features. A CUSTOMER gets the current tier's live feature set (FREE when there is no paid row). Every other role gets all features.
- **Enforcement:**
  - `@RequiresFeature` + `FeatureGuardInterceptor` cover endpoints whose feature is fixed.
  - Services check endpoints whose feature depends on data (chat CHAT vs EXAM).
  - Context detail strips `videoUrl` / `storyScript` when the feature is missing.
- **Purchase:** `TierUpgradeCalculator` drops RENEWAL and decides upgrades by feature superset. Fulfillment always starts now.

**Tech Stack:** Spring Boot 3.2, Java 21, Spring Data JPA, Flyway, PostgreSQL, PayOS `payos-java` 2.0.1, JUnit 5 + Mockito (strict stubs) + AssertJ.

**Spec:** chat decisions of 2026-12-01. This builds on branch `feature/tier-plan-split` (tier/plan split, reviewed). The earlier follow-up (bonus days, purchase-time tokens, 0đ upgrade) was **reverted** at the user's request.

| Topic | Decision |
|---|---|
| Model | `tier` = package (FREE / PLUS / PRO …). `tier_plan` = duration + price. Both already exist on the branch |
| Feature catalog | Fixed: `VIDEO` (xem video), `VISUAL_NOVEL`, `CHAT`, `EXAM` (vấn đáp), `VOICE`, `VIDEO_CALL` (2D lip-synced model), `QUIZ`, `MAP` |
| Admin | CRUD tiers and choose each tier's features with tick boxes |
| Feature removed from a tier | Users of that tier lose it **immediately** (live read, no snapshot) |
| Who is limited | Only B2C customers (`UserRole.CUSTOMER`). School users, staff and admins are not limited |
| VIDEO_CALL | Enforced on the frontend only. The backend gates TTS by `VOICE`. FE hides the 2D call without `VIDEO_CALL` |
| Default features | FREE: VIDEO, CHAT, QUIZ, MAP · PLUS: VIDEO, VISUAL_NOVEL, CHAT, VOICE, QUIZ, MAP (**no EXAM**) · PRO: all 8 |
| Buying ahead | Not allowed. A same-tier or other non-upgrade purchase while a paid plan runs is refused. A new plan can be bought after expiry |
| Mid-cycle | Only upgrade, and only to a tier whose features are a **strict superset** of the current tier's |
| Plan durations | Only 1 month or 12 months |
| Credit ≥ price on upgrade | Refused as today ("Vui lòng chọn gói dài hạn hơn"). The 12-month plan of the higher tier is the way out |

## Global Constraints

- All Java commands run from `Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/`.
- **All times UTC:** Java uses only `LocalDateTime.now(ZoneOffset.UTC)`. SQL uses `(now() AT TIME ZONE 'UTC')`. API times are ISO-8601 with `Z`.
- User-facing messages are Vietnamese.
- No `@Version`, `@DynamicUpdate`, column-only update queries or pessimistic locks. Use plain load-modify-save.
- Do not touch `pom.xml` or `application.properties`. Leave `SecurityConfig` untouched too: new admin endpoints sit under `/api/v1/system-admin/**` with `@PreAuthorize("hasRole('SYSTEM_ADMIN')")`.
- FREE: `code = 'FREE'`, `level = 0`. Paid exactly when `level > 0`. `level` stays for display order and for picking the current row. Upgrades are decided by features, not level.
- `enum FeatureCode { VIDEO, VISUAL_NOVEL, CHAT, EXAM, VOICE, VIDEO_CALL, QUIZ, MAP }`. Codes are stored as the enum name, and the DB table `feature` holds the same eight codes.
- Feature-locked error: HTTP 403, message `"FEATURE_LOCKED:<CODE>: Gói hiện tại của bạn chưa có tính năng này. Vui lòng nâng cấp gói."`, and `errors = {"feature": "<CODE>"}` in `ErrorResponse`.
- Migration file: `V20261202100000__tier_features.sql`. Do not edit `V20261201100000__split_tier_and_plan.sql`.

## Review Focus

1. **A tier whose features change while users hold it:** the next request uses the new set, with no caching. Test in Task 3.
2. **A CUSTOMER with no current row at all** (legacy data) gets the FREE tier's features, not an empty set or a crash. Test in Task 3.
3. **An upgrade between tiers with equal or incomparable feature sets** (e.g. admin makes PLUS and PRO identical) is refused, not charged. Test in Task 5.
4. **A non-CUSTOMER** (teacher, school student, content admin) calling a gated endpoint is never blocked, including map editing by staff. Tests in Task 3 and Task 4.
5. **The admin clearing every tick** on a tier is allowed. Users of that tier then lose all features, including CHAT. Test in Task 2.

---

### Task 1: Feature catalog, tier_feature, defaults

**Files:**
- Create: `src/main/resources/db/migration/V20261202100000__tier_features.sql`
- Create: `src/main/java/com/historytalk/entity/enums/FeatureCode.java`, `src/main/java/com/historytalk/entity/payment/Feature.java`, `src/main/java/com/historytalk/repository/payment/FeatureRepository.java`
- Create: `src/main/java/com/historytalk/dto/gamification/FeatureResponse.java`
- Modify: `src/main/java/com/historytalk/entity/payment/Tier.java`, `dto/gamification/TierResponse.java`, `service/gamification/TierServiceImpl.java` (seed + mapping), `service/payment/PaymentService.java` (`listPlanCatalog` mapping)
- Test: `src/test/java/com/historytalk/service/gamification/TierServiceImplTest.java`, `src/test/java/com/historytalk/service/payment/PaymentServiceTest.java`

**Interfaces:**
- Migration:
  1. `feature(code VARCHAR(30) PK, name VARCHAR(100) NOT NULL, description TEXT, display_order INT NOT NULL DEFAULT 0)`, seeded with:

     | code | name | display_order |
     |---|---|---|
     | VIDEO | Xem video | 1 |
     | VISUAL_NOVEL | Visual novel | 2 |
     | CHAT | Chat | 3 |
     | EXAM | Vấn đáp | 4 |
     | VOICE | Giọng nói | 5 |
     | VIDEO_CALL | Video call | 6 |
     | QUIZ | Quiz | 7 |
     | MAP | Bản đồ | 8 |

  2. `tier_feature(tier_id UUID NOT NULL FK tier, feature_code VARCHAR(30) NOT NULL FK feature, PRIMARY KEY (tier_id, feature_code))`.
  3. Default rows per live tier `code`, using the defaults table from the spec. Live tiers with any other code get no rows.
- `Feature` entity (table `feature`): `code` (String id), `name`, `description`, `displayOrder`.
- `FeatureRepository extends JpaRepository<Feature, String>` with `findAllByOrderByDisplayOrderAsc()`.
- `Tier.features`: `@ElementCollection(fetch = LAZY) @CollectionTable(name = "tier_feature", schema = "historical_schema", joinColumns = @JoinColumn(name = "tier_id")) @Column(name = "feature_code") @Enumerated(STRING) Set<FeatureCode> features`, with `@Builder.Default` `new HashSet<>()`.
- `FeatureResponse { String code; String name; String description; Integer displayOrder }`.
- `TierResponse` (gamification) adds `List<String> features`. The order follows `FeatureCode` declaration order. Admin tier responses and `/payments/plans` both fill it.
- The seed (`seedDefaultTiers`, fresh DB only) gives the three tiers the default features.

- [ ] **Step 1: Write the failing tests**

```java
// TierServiceImplTest
@Test void seedGivesDefaultFeatures() {
    // FREE {VIDEO, CHAT, QUIZ, MAP}; PLUS {VIDEO, VISUAL_NOVEL, CHAT, VOICE, QUIZ, MAP}; PRO all 8
}
@Test void tierResponseListsFeaturesInCatalogOrder() { /* PRO → ["VIDEO","VISUAL_NOVEL","CHAT","EXAM","VOICE","VIDEO_CALL","QUIZ","MAP"] */ }
// PaymentServiceTest
@Test void planCatalogIncludesTierFeatures() { /* PLUS catalog entry features == [VIDEO, VISUAL_NOVEL, CHAT, VOICE, QUIZ, MAP] */ }
```

- [ ] **Step 2: Run to verify they fail.** `mvn -q test -Dtest=TierServiceImplTest,PaymentServiceTest` should FAIL.
- [ ] **Step 3: Implement** as in Interfaces. The migration cannot run here (no DB). Review the SQL by hand and say so in the report.
- [ ] **Step 4: Run tests.** Focused → PASS. Then run the full `mvn test`.
- [ ] **Step 5: Commit**

```bash
git commit -am "feat(java): add feature catalog and per-tier features"
```

---

### Task 2: Admin API — feature catalog, tick-box save, tier CRUD with features, plan durations

**Files:**
- Create: `src/main/java/com/historytalk/controller/gamification/FeatureController.java`, `src/main/java/com/historytalk/dto/gamification/UpdateTierFeaturesRequest.java`
- Modify: `src/main/java/com/historytalk/dto/gamification/CreateTierRequest.java`, `service/gamification/TierService.java`, `TierServiceImpl.java`, `controller/gamification/TierController.java`
- Modify: `src/main/java/com/historytalk/service/gamification/TierPlanServiceImpl.java` (duration rule)
- Test: `src/test/java/com/historytalk/service/gamification/TierServiceImplTest.java`, `TierPlanServiceImplTest.java`

**Interfaces:**
- `GET /api/v1/system-admin/features` returns `ApiResponse<List<FeatureResponse>>` ordered by `displayOrder`, with `@PreAuthorize("hasRole('SYSTEM_ADMIN')")`.
- `CreateTierRequest` adds `Set<FeatureCode> featureCodes` (optional).
  - On create, null means empty.
  - On update/patch, null means "leave unchanged" and a non-null value replaces the set.
- `UpdateTierFeaturesRequest { @NotNull Set<FeatureCode> featureCodes }`. An empty set is allowed.
- `TierService.updateTierFeatures(String tierId, UpdateTierFeaturesRequest): TierResponse` replaces the tier's feature set. It works on FREE too, and it refuses a deleted tier (not found).
- `PUT /api/v1/system-admin/tiers/{id}/features`, with `@PreAuthorize("hasRole('SYSTEM_ADMIN')")`.
- An unknown code in JSON gets a 400 from enum deserialization through the existing `HttpMessageNotReadableException` handler. No extra code is needed.
- Plan duration rule, on create, update and any duration change: `durationMonths` must be 1 or 12, else `InvalidRequestException("Gói thời hạn chỉ được là 1 tháng hoặc 12 tháng")`.

- [ ] **Step 1: Write the failing tests**

```java
// TierServiceImplTest
@Test void updateTierFeaturesReplacesSet()   { /* PLUS {CHAT, QUIZ} → request {CHAT, EXAM} → saved features == {CHAT, EXAM} */ }
@Test void updateTierFeaturesAllowsEmpty()   { /* request {} → features empty */ }
@Test void updateTierFeaturesOnFreeAllowed() { /* FREE → request {CHAT} → saved */ }
@Test void createTierWithFeatures()          { /* featureCodes {VIDEO, MAP} → new tier features == {VIDEO, MAP} */ }
@Test void updateTierNullFeaturesKeepsSet()  { /* PUT with featureCodes null → features unchanged */ }
// TierPlanServiceImplTest
@Test void planDurationMustBeOneOrTwelve()   { /* durationMonths 6 → InvalidRequestException "1 tháng hoặc 12 tháng"; 1 and 12 accepted */ }
```

- [ ] **Step 2: Run to verify they fail.** `mvn -q test -Dtest=TierServiceImplTest,TierPlanServiceImplTest` should FAIL.
- [ ] **Step 3: Implement** as in Interfaces.
- [ ] **Step 4: Run tests.** Focused → PASS. Then run the full `mvn test`.
- [ ] **Step 5: Commit**

```bash
git commit -am "feat(java): let system admins choose tier features"
```

---

### Task 3: FeatureAccessService, guard interceptor, profile features

**Files:**
- Create: `src/main/java/com/historytalk/service/payment/FeatureAccessService.java`
- Create: `src/main/java/com/historytalk/security/RequiresFeature.java`, `src/main/java/com/historytalk/security/FeatureGuardInterceptor.java`, `src/main/java/com/historytalk/config/FeatureGuardWebMvcConfig.java`
- Create: `src/main/java/com/historytalk/exception/FeatureLockedException.java`
- Modify: `src/main/java/com/historytalk/exception/GlobalExceptionHandler.java`
- Modify: `src/main/java/com/historytalk/dto/user/UserProfileResponse.java`, `mapper/user/UserMapper.java`, `UserMapperImpl.java`, `service/user/UserServiceImpl.java`
- Test: `src/test/java/com/historytalk/service/payment/FeatureAccessServiceTest.java`, `src/test/java/com/historytalk/security/FeatureGuardInterceptorTest.java`, `src/test/java/com/historytalk/service/user/UserServiceImplTest.java`

**Interfaces:**
- `FeatureAccessService` (`@Service`, `@Transactional(readOnly = true)`):
  - `Set<FeatureCode> featuresOf(UUID uid)`:
    - A user that is missing, or has a role other than CUSTOMER, gets `EnumSet.allOf(FeatureCode.class)`.
    - A CUSTOMER gets the `tier.features` of `userTierRepository.findCurrentActiveByUid(uid, now)`.
    - With no current row, it falls back to the `features` of `tierRepository.findByCodeAndIsActiveTrueAndDeletedAtIsNull("FREE")`, or an empty set.
    - Nothing is cached.
  - `boolean has(UUID uid, FeatureCode code)`.
  - `void require(UUID uid, FeatureCode code)` throws `FeatureLockedException(code)`.
- `FeatureLockedException extends ForbiddenException` and carries `FeatureCode feature`. Its message follows Global Constraints. `GlobalExceptionHandler` maps it to 403 with `errors = {"feature": code}`.
- `@RequiresFeature(FeatureCode value)`: `@Target(METHOD) @Retention(RUNTIME)`.
- `FeatureGuardInterceptor implements HandlerInterceptor`. In `preHandle`, when the handler is a `HandlerMethod` carrying `@RequiresFeature` and `SecurityUtils.getUserId()` is non-blank, it calls `require(uid, value)`. Anonymous requests and unannotated handlers pass.
- `FeatureGuardWebMvcConfig` registers it on `/api/v1/**`, excluding `/api/v1/auth/**`.
- `UserProfileResponse` adds `List<String> features`, the user's features in `FeatureCode` order. `UserMapper.toProfileResponse(User, Tier, LocalDateTime, List<String> features)`.

- [ ] **Step 1: Write the failing tests**

```java
// FeatureAccessServiceTest
@Test void customerGetsCurrentTierFeatures()  { /* CUSTOMER, current row PLUS {CHAT, VOICE} → {CHAT, VOICE} */ }
@Test void customerWithoutRowGetsFree()       { /* CUSTOMER, no current row, FREE {CHAT} → {CHAT} */ }
@Test void nonCustomerGetsAll()               { /* TEACHER → all 8 */ }
@Test void removedFeatureIsGoneNextCall()     { /* tier.features mutated between two calls → second call reflects removal */ }
@Test void requireThrowsFeatureLocked()       { /* missing EXAM → FeatureLockedException with feature EXAM, message starts "FEATURE_LOCKED:EXAM:" */ }
// FeatureGuardInterceptorTest
@Test void annotatedHandlerChecked()          { /* @RequiresFeature(VOICE) → featureAccessService.require(uid, VOICE) */ }
@Test void unannotatedHandlerPasses()         { /* no annotation → require never called, returns true */ }
@Test void anonymousPasses()                  { /* no user id → true, require never called */ }
// UserServiceImplTest
@Test void profileListsFeatures()             { /* featureAccessService.featuresOf → {CHAT, MAP} → response features ["CHAT","MAP"] */ }
```

- [ ] **Step 2: Run to verify they fail.** `mvn -q test -Dtest=FeatureAccessServiceTest,FeatureGuardInterceptorTest,UserServiceImplTest` should FAIL.
- [ ] **Step 3: Implement** as in Interfaces. Follow `SchoolSubscriptionGuardInterceptor` / `SchoolLifecycleWebMvcConfig` for the interceptor style.
- [ ] **Step 4: Run tests.** Focused → PASS. Then run the full `mvn test`.
- [ ] **Step 5: Commit**

```bash
git commit -am "feat(java): resolve and guard customer features"
```

---

### Task 4: Apply the feature gates

**Files:**
- Modify: `src/main/java/com/historytalk/controller/chat/ChatController.java` (`/tts`, `/tts/stream`)
- Modify: the chat service behind `createSession`, `sendMessage` and `/messages/stream` (find it from `ChatController`)
- Modify: `src/main/java/com/historytalk/controller/quiz/QuizController.java` (`/{quizId}/start`, `/submit`)
- Modify: `src/main/java/com/historytalk/controller/map/MapPinController.java`, `MapFocusController.java` (every handler)
- Modify: the historical-context service or mapper that builds `HistoricalContextResponse` for `GET /api/v1/historical-contexts/{contextId}` (and the list endpoint, if it fills those fields)
- Test: the existing tests of each touched service/controller, plus `src/test/java/com/historytalk/security/FeatureGateMappingTest.java`

**Interfaces:**
- `@RequiresFeature(VOICE)` on `ChatController` `/tts` and `/tts/stream`.
- `@RequiresFeature(QUIZ)` on `QuizController` start and submit. Listing quizzes and viewing history stay open.
- `@RequiresFeature(MAP)` on every handler of `MapPinController` and `MapFocusController`. Staff are not affected, because non-customers get all features.
- Chat, enforced in the service:
  - `createSession` requires `EXAM` when `mode == ChatSessionMode.EXAM`, else `CHAT`.
  - `sendMessage` and `/messages/stream` require the feature matching the session's stored mode.
- Context detail and list: when the caller lacks `VIDEO`, set `videoUrl = null`. When they lack `VISUAL_NOVEL`, set `storyScript = null`. Use `featureAccessService.has(uid, …)`. Anonymous callers keep today's behavior.
- `VIDEO_CALL` has no backend gate (frontend only).

- [ ] **Step 1: Write the failing tests**

```java
// FeatureGateMappingTest (reflection, like UserTierActiveQueryTest)
@Test void ttsRequiresVoice()   { /* ChatController tts & ttsStream carry @RequiresFeature(VOICE) */ }
@Test void quizPlayRequiresQuiz() { /* startQuiz & submitQuiz carry @RequiresFeature(QUIZ); getAllQuizzes does not */ }
@Test void mapHandlersRequireMap() { /* every public handler in MapPinController & MapFocusController carries @RequiresFeature(MAP) */ }
// chat service test
@Test void examSessionRequiresExam() { /* mode EXAM, require(uid, EXAM) throws FeatureLockedException → propagates, no session saved */ }
@Test void chatSessionRequiresChat() { /* mode CHAT → require(uid, CHAT) called */ }
@Test void sendMessageChecksSessionMode() { /* EXAM session → require(uid, EXAM) */ }
// context service test
@Test void contextHidesVideoWithoutFeature()      { /* has(VIDEO)=false → videoUrl null; has(VISUAL_NOVEL)=true → storyScript kept */ }
@Test void contextHidesStoryWithoutVisualNovel()  { /* has(VISUAL_NOVEL)=false → storyScript null */ }
```

- [ ] **Step 2: Run to verify they fail.** Run `mvn -q test` with `-Dtest=` set to the touched test classes. They should FAIL.
- [ ] **Step 3: Implement** as in Interfaces.
- [ ] **Step 4: Run tests.** Focused → PASS. Then run the full `mvn test`.
- [ ] **Step 5: Commit**

```bash
git commit -am "feat(java): gate chat, exam, voice, quiz, map, video and visual novel by tier features"
```

---

### Task 5: No buying ahead; upgrade only to a strict feature superset

**Files:**
- Modify: `src/main/java/com/historytalk/service/payment/TierUpgradeCalculator.java`, `PurchaseKind.java`
- Modify: `src/main/java/com/historytalk/service/payment/PaymentFulfillmentService.java` (start/replace rule)
- Modify: `src/main/java/com/historytalk/service/payment/PaymentService.java` only if needed to compile
- Test: `src/test/java/com/historytalk/service/payment/TierUpgradeCalculatorTest.java`, `PaymentFulfillmentServiceTest.java`, `PaymentServiceUpgradeTest.java`

**Interfaces:**
- `enum PurchaseKind { NEW, UPGRADE }`. `RENEWAL` is removed.
- `quote(List<UserTier> paidChain, TierPlan target, LocalDateTime now)`:
  - Empty chain → NEW at full price, starting `now`.
  - Non-empty chain: `current` = features of the chain's highest-level row's tier, `targetFeatures` = `target.tier.features`.
    - If `targetFeatures` contains all of `current` and is strictly larger → UPGRADE with the existing credit logic. The existing credit ≥ price refusal stays.
    - Otherwise throw `InvalidRequestException("Gói hiện tại còn hạn đến <endISO>. Bạn chỉ có thể nâng cấp lên gói có nhiều tính năng hơn, hoặc mua gói mới sau khi gói hiện tại hết hạn.")`. `<endISO>` = the chain's last `endTime` formatted as ISO-8601 UTC with `Z` (`DateTimeFormatter.ISO_INSTANT`).
    - This covers the same tier, fewer features, equal sets and incomparable sets.
- Fulfillment: the new row always starts at `now`. If the paid chain is non-empty at fulfillment, every chain row gets REPLACED (isActive false, endedAt now, endedReason REPLACED, replacedBy new row). The "queue after the chain" branch is removed. The token grant happens on every fulfillment, since every row now starts now.

- [ ] **Step 1: Write the failing tests**

```java
// TierUpgradeCalculatorTest (features via tier.setFeatures)
@Test void sameTierWhileRunningRefused()        { /* PLUS → PLUS 12m → InvalidRequestException containing "nhiều tính năng hơn" and "Z" */ }
@Test void supersetUpgradeAllowed()             { /* PLUS {VIDEO,CHAT} → PRO {VIDEO,CHAT,EXAM} → UPGRADE with credit */ }
@Test void equalFeatureSetsRefused()            { /* PLUS and PRO both {CHAT} → refused */ }
@Test void incomparableSetsRefused()            { /* current {CHAT, MAP} → target {CHAT, EXAM} → refused */ }
@Test void fewerFeaturesRefused()               { /* PRO all → PLUS → refused */ }
@Test void noChainIsNew()                       { /* empty chain → NEW */ }
@Test void creditCoveringPriceStillRefused()    { /* existing yearly PLUS → PRO monthly numbers → "dài hạn hơn" */ }
// PaymentFulfillmentServiceTest
@Test void fulfillmentAlwaysStartsNowAndReplacesChain() { /* chain [PLUS running] + PRO order → new row start now; PLUS REPLACED; tokens granted */ }
@Test void newPurchaseAfterExpiryStartsNow()            { /* empty chain → start now, tokens granted */ }
```

Remove or rewrite the existing RENEWAL tests: `sameLevelRenewalStartsAfterLastQueuedRow`, the renewal fulfillment test, `renewalOrderHasNoUpgradeLink`, and the queued-renewal quote and replay tests. Rewrite them into the refusal or upgrade cases above, and list the changes in the report.

- [ ] **Step 2: Run to verify they fail.** `mvn -q test -Dtest=TierUpgradeCalculatorTest,PaymentFulfillmentServiceTest,PaymentServiceUpgradeTest` should FAIL.
- [ ] **Step 3: Implement** as in Interfaces. `Tier.features` is lazy. The calculator runs inside the existing `@Transactional` checkout and quote, and fulfillment is also transactional.
- [ ] **Step 4: Run tests.** Focused → PASS. Then run the full `mvn test`.
- [ ] **Step 5: Commit**

```bash
git commit -am "feat(java): no buying ahead; upgrade only to a tier with more features"
```

---

### Task 6: API contract document for the frontend

**Files:**
- Create: `docs/services/history-talk-backend/payment-tier-feature-api-contract.md` (root `docs/`, per AGENTS.md)

**Audience:** frontend developers building the pricing and purchase screens, the gated customer features and the system-admin tier/plan/feature screens. They do not read Java.

**Interfaces:**
- **Document what the code does.** Read the controllers, DTOs and services, and report any difference from this plan.
- **Concepts section:**
  - tier vs plan;
  - the feature catalog;
  - who is limited (CUSTOMER only);
  - NEW vs UPGRADE, no buying ahead, the superset rule;
  - plans of 1 or 12 months;
  - all times UTC ISO-8601 with `Z`.
- **Endpoints**, each with method, path, role, params, a request table, a response table, a JSON example (real prices: PLUS 1m 29 500, PRO 1m 52 000, PLUS 12m 300 900, PRO 12m 530 400) and its errors:
  - Admin features: `GET /api/v1/system-admin/features`.
  - Admin tiers: `/api/v1/system-admin/tiers`, all methods, including `PUT /{id}/features`.
  - Admin plans: `/api/v1/system-admin/tier-plans`, all methods.
  - Customer purchase: `GET /api/v1/payments/plans`, `GET /api/v1/payments/tiers`, `GET /api/v1/payments/upgrade-quote`, `POST /api/v1/payments/checkout`, `GET /api/v1/payments/me/subscriptions`.
  - Customer profile: the profile `features` field.
- **Feature-gate table:**
  - which endpoint needs which feature;
  - the 403 `FEATURE_LOCKED` body;
  - `videoUrl` / `storyScript` becoming null;
  - VIDEO_CALL as frontend-only (hide the 2D call unless `features` contains `VIDEO_CALL`).
- **Migration notes for FE:**
  - `tierId` → `planId` (old ids still work);
  - FREE is not in `/payments/tiers`;
  - quote `kind` is only NEW or UPGRADE;
  - the admin tier payload shape;
  - read `features` from the profile to lock the UI.
- Written in Vietnamese, with field names and JSON in English.

- [ ] **Step 1: Read** the code behind every endpoint above.
- [ ] **Step 2: Write** the document.
- [ ] **Step 3: Verify** every field name against the DTO classes, one grep per DTO, and list fixes in the report.
- [ ] **Step 4: Commit**

```bash
git add docs/services/history-talk-backend/payment-tier-feature-api-contract.md
git commit -m "docs: payment tier/feature API contract for frontend"
```
