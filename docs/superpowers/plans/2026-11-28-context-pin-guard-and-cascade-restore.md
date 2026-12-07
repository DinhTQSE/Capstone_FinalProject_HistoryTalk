# Context Pin Guard & Cascade Restore Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** (1) Regular users can no longer update or delete their own map pins on a context that is unpublished or soft-deleted. (2) Restoring a soft-deleted context also restores the map pins, quizzes and chat sessions/messages that the context soft-delete cascaded to, and only those.

**Architecture:** `MapPinServiceImpl` gets one private guard, `assertContextOpenToLearners`. `getPins` already enforces this rule. `updatePin` and `deletePin` now call the same guard in their non-manager branch. For restore, `softDeleteContext` stamps every child with one shared timestamp, truncated to microseconds so it survives a round trip through PostgreSQL. This includes pins, which today get their own `now`. A new `ContextCascadeRestorer` component finds the children whose `deletedAt` equals the context's `deletedAt` and clears it. Children deleted separately earlier have a different timestamp, so they stay deleted. Both restore entry points call the restorer: `HistoricalContextServiceImpl.restoreContext` and `TrashServiceImpl.restoreContexts`.

**Tech Stack:** Spring Boot 3.2, Java 21, Spring Data JPA (derived queries), PostgreSQL, JUnit 5 + Mockito + AssertJ.

**Spec:**
- User request (2026-11-28, chat): "lên plan để thêm kiểm tra context publish vào update và delete pin, và thêm phần khôi phục pin khi khôi phục context bên cạnh đó là quiz và chat session". Same day, a follow-up adds: every task must declare each changed file, its +/− line count, and the line range it touches.
- Project rules:
  - `history-talk-backend-Java/docs/historytalk-overall-business-spec.md` (BUS-SPEC-OVERALL-01)
  - `history-talk-backend-Java/docs/historytalk-overall-technical-guide.md` (TECH-GUIDE-OVERALL-01)
- Findings from the chat:
  - `updatePin` / `deletePin` (`MapPinServiceImpl.java:161-260`) never check `context.isPublished` / `context.deletedAt`.
  - `softDeleteContext` (`HistoricalContextServiceImpl.java:257-297`) cascades to docs, chat sessions + messages, quizzes and pins.
  - `restoreContext` (`:307-315`) and `TrashServiceImpl.restoreContexts` (`:85-97`) restore only the context and its docs.

## Global Constraints

**Repository & process**
- Java root: `Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/`. Every path below is relative to it.
- Branch: `fix/context-pin-guard-and-restore-cascade`, created from `Bao-mainBranch` at commit `2fef852`.
- **Change declaration (user rule):** every task carries a *Change Manifest* table: file, status (Create/Modify), line range, expected `+`/`−`.
  - Line ranges use **base commit `2fef852` numbering**. Where an earlier task already shifted lines in the same file, the table says so and gives the shifted range.
  - Each task ends with a *Change Report* step. Paste the real `git diff --stat` and the `@@` hunk headers for that task's commit. Any file outside the manifest, or a `+`/`−` that differs from the estimate by more than ±30 %, must be explained in that step.
- Validate with `mvn -q -DskipTests compile` and `mvn test` from the Java root (AGENTS.md). Check changed endpoints in Swagger.

**Business rules (BUS-SPEC-OVERALL-01)**
- §2.9 System Trash: Staff/Admins must be able to "inspect, restore, or permanently purge". After a restore, the item must be back in the state the soft-delete took it from. That covers the pins, quizzes and chat sessions/messages the context cascade removed.
- §3 RBAC (no role changes in this plan):
  - "Manage Characters, Contexts, Docs" = STAFF/CONTENT_ADMIN, ADMIN/SYSTEM_ADMIN.
  - "View Analytics & System Trash" = ADMIN/SYSTEM_ADMIN only. Restore endpoints keep their existing guards in `SystemTrashController`.
  - Pin management keeps today's `canManageOfficialPins` rule: CONTENT_ADMIN, and TEACHER of the owning school.
- §3 "View Public Contexts": learners only interact with *public* (published, not deleted) contexts. Pin update/delete therefore follows the same visibility as `getPins`.
- §2.3 / §2.5 / §2.6: restore only clears `deletedAt`.
  - It never touches message `token` values or token quotas.
  - It never touches `quiz_session`, XP or quest progress.

**Technical rules (TECH-GUIDE-OVERALL-01)**
- §2.1 Layering:
  - The guard and the restorer live in `service/...`.
  - Finders live in `repository/`.
  - No logic goes into controllers.
- §2.3 Soft delete:
  - No `@Where` / `@SQLDelete`. Filtering stays manual.
  - The new restore finders target deleted rows on purpose (admin/trash path), so they must **not** add `deletedAt IS NULL`.
  - Lazy collections (`ChatSession.messages`) are read only inside an `@Transactional` method, so they can't throw `LazyInitializationException` / `EntityNotFoundException`.
- §1.1: Java is the single source of truth. **No change to the Python AI service.** Restoring chat sessions needs no AI call.
- No `@Version`, no `@DynamicUpdate`, no `@Modifying` UPDATE queries. Use plain load-modify-save: derived `find…`, set `deletedAt = null`, `saveAll`.
- No Flyway migration. No schema change.
- The 404 for a blocked context stays exactly `ResourceNotFoundException("Không tìm thấy bối cảnh lịch sử với ID: " + contextId)`, the same as `getPins`.

**Out of scope**
- Document restore behaviour: all of the context's docs are still restored.
- Teacher local-context delete (`LocalContentServiceImpl.deleteLocalContext`): it doesn't cascade, so it has nothing to restore.

## Change Manifest (all tasks)

| # | File | Status | Lines touched (base `2fef852`) | Est. + / − |
|---|---|---|---|---|
| T1 | `src/main/java/com/historytalk/service/map/MapPinServiceImpl.java` | Modify | 58-64, after 183, after 223, after 307 | +18 / −7 |
| T1 | `src/test/java/com/historytalk/service/map/MapPinServiceImplTest.java` | Modify | imports 5-26, after 83 | +100 / −0 |
| T2 | `src/main/java/com/historytalk/service/map/MapPinService.java` | Modify | import after 5, 46-50 | +12 / −5 |
| T2 | `src/main/java/com/historytalk/service/map/MapPinServiceImpl.java` | Modify | 262-277 (= 261-276 after T1) | +14 / −4 |
| T2 | `src/main/java/com/historytalk/repository/MapPinRepository.java` | Modify | import after 8, after 56 | +7 / −0 |
| T2 | `src/main/java/com/historytalk/service/historicalContext/HistoricalContextServiceImpl.java` | Modify | 269, 294 | +2 / −2 |
| T2 | `src/test/java/com/historytalk/service/map/MapPinServiceImplTest.java` | Modify | end of class (after T1 tests) | +32 / −0 |
| T2 | `src/test/java/com/historytalk/service/historicalContext/HistoricalContextServiceImplTest.java` | Modify | after 25, 139-149 | +14 / −11 |
| T3 | `src/main/java/com/historytalk/service/historicalContext/ContextCascadeRestorer.java` | **Create** | 1-~55 | +55 / −0 |
| T3 | `src/main/java/com/historytalk/repository/QuizRepository.java` | Modify | import after 12, after 128 | +4 / −0 |
| T3 | `src/main/java/com/historytalk/repository/ChatSessionRepository.java` | Modify | after 70 | +2 / −0 |
| T3 | `src/main/java/com/historytalk/service/historicalContext/HistoricalContextServiceImpl.java` | Modify | after 51 (field), 306-315 | +16 / −10 |
| T3 | `src/main/java/com/historytalk/service/trash/TrashServiceImpl.java` | Modify | after 41 (field), after 90, after 93 | +4 / −0 |
| T3 | `src/test/java/com/historytalk/service/historicalContext/ContextCascadeRestorerTest.java` | **Create** | 1-~110 | +110 / −0 |
| T3 | `src/test/java/com/historytalk/service/historicalContext/HistoricalContextServiceImplTest.java` | Modify | imports, after 53 (mock), before `activeContext()` (base 151, ≈155 after T2) | +40 / −0 |
| T3 | `src/test/java/com/historytalk/service/trash/TrashServiceImplTest.java` | Modify | imports 3-24, after 48 (mock), after 88 | +27 / −0 |
| | **Total** | 14 files (2 new) | | **≈ +457 / −39** (main ≈ +134 / −28, test ≈ +323 / −11) |

## Review Focus

1. **A child deleted on its own before the context delete must stay deleted after the restore.** Examples: a quiz already in the trash, a chat or message the user deleted. Individual pins are hard-deleted, so they don't apply here. The restorer matches on the context's exact `deletedAt` → Task 3 test `restoreChildren_onlyClearsMessagesWithContextTimestamp`, plus argument verification on every finder call.
2. **Java `LocalDateTime.now()` has nanosecond digits, PostgreSQL `timestamp` keeps only microseconds.** An untruncated stamp would never equal the stored value → Task 2 test `softDeleteContext_stampsChildrenWithOneMicrosecondTimestamp`.
3. **Restoring a context that is not in the trash must return 404 and leave the children alone** → Task 3 test `restoreContext_notTrashed_throwsAndRestoresNothing`.
4. **CONTENT_ADMIN, and teachers of the owning school, must still be able to edit or delete ADMIN pins on an unpublished context**, because they prepare content before publishing (BUS-SPEC §3) → Task 1 test `updatePin_contentAdminOnUnpublishedContext_updatesAdminPin`.
5. **A regular user's own pin on a published, live context must still be deletable** (no regression) → Task 1 test `deletePin_regularUserOnPublishedContext_deletesOwnPin`.

**Known limitation (no test):** contexts soft-deleted *before* this change was deployed gave their pins a slightly later `now` than the context. Restoring those contexts will not bring back their pins. If needed, fix those rows by hand with SQL.

---

### Task 1: Block learner pin update/delete on unpublished or deleted contexts

**Change Manifest:**

| File | Status | Lines (base) | Est. + / − | What |
|---|---|---|---|---|
| `src/main/java/com/historytalk/service/map/MapPinServiceImpl.java` | Modify | 58-64 | +4 / −7 | Replace the comment and the two `if` blocks with one guarded call |
| 〃 | Modify | after 183 (`} else {` in `deletePin`) | +1 / −0 | Guard call |
| 〃 | Modify | after 223 (`} else {` in `updatePin`) | +1 / −0 | Guard call |
| 〃 | Modify | after 307 (end of `isAdminRole`) | +12 / −0 | New private `assertContextOpenToLearners` + Javadoc |
| `src/test/java/com/historytalk/service/map/MapPinServiceImplTest.java` | Modify | imports 5-26 | +6 / −0 | `UpdateMapPinRequest`, `ResourceNotFoundException`, `LocalDateTime`, `ZoneOffset`, `assertThatThrownBy`, `never` |
| 〃 | Modify | after 83 | +94 / −0 | 4 tests + `pin(...)` helper |

**Interfaces:**
- Produces: `private void assertContextOpenToLearners(HistoricalContext context, String contextId)`. It throws `ResourceNotFoundException("Không tìm thấy bối cảnh lịch sử với ID: " + contextId)` when `context.getDeletedAt() != null` or `!Boolean.TRUE.equals(context.getIsPublished())`.

- [ ] **Step 1: Write the failing tests** in `MapPinServiceImplTest`. Use a helper `pin(HistoricalContext ctx, UUID ownerUid, String ownerType)` that builds a `MapPin` with `pinId`, `historicalContext`, `createdBy = User.builder().uid(ownerUid).build()`, `pinOwnerType` and `label`. Stub `mapPinRepository.findByPinIdAndDeletedAtIsNull(pinId)`. Contexts have `school = null`, so `isEducationalManager` returns false without touching `userRepository`. This keeps Mockito strict stubs happy.

```java
@Test
void updatePin_regularUserOnUnpublishedContext_throwsNotFound() {
    // ctx: isPublished=false; pin: USER owned by caller; role "CUSTOMER"
    assertThatThrownBy(() -> mapPinService.updatePin(ctxId, pinId, req, callerId, "CUSTOMER"))
            .isInstanceOf(ResourceNotFoundException.class)
            .hasMessage("Không tìm thấy bối cảnh lịch sử với ID: " + ctxId);
    verify(mapPinRepository, never()).save(any());
}

@Test
void deletePin_regularUserOnSoftDeletedContext_throwsNotFound() {
    // ctx: isPublished=true, deletedAt=now; pin: USER owned by caller; role "SCHOOL_STUDENT"
    assertThatThrownBy(() -> mapPinService.deletePin(ctxId, pinId, callerId, "SCHOOL_STUDENT"))
            .isInstanceOf(ResourceNotFoundException.class);
    verify(mapPinRepository, never()).delete(any());
}

@Test
void deletePin_regularUserOnPublishedContext_deletesOwnPin() {
    // ctx: isPublished=true, deletedAt=null; pin: USER owned by caller; role "CUSTOMER"
    mapPinService.deletePin(ctxId, pinId, callerId, "CUSTOMER");
    verify(mapPinRepository).delete(pin);
}

@Test
void updatePin_contentAdminOnUnpublishedContext_updatesAdminPin() {
    // ctx: isPublished=false; pin: ADMIN; role "CONTENT_ADMIN"; req.label = "New"; save returns its argument
    MapPinResponse res = mapPinService.updatePin(ctxId, pinId, req, callerId, "CONTENT_ADMIN");
    assertThat(res.getLabel()).isEqualTo("New");
}
```

- [ ] **Step 2: Run the tests and check they fail**

Run: `mvn test -Dtest=MapPinServiceImplTest`
Expected: the first two tests FAIL (no exception thrown). The last two PASS.

- [ ] **Step 3: Add `assertContextOpenToLearners` and use it in three places**
  - `getPins` lines 58-64: replace with a corrected comment plus `if (!isEduManager && !isAdminRole(role)) { assertContextOpenToLearners(context, contextId); }`. Behaviour is unchanged.
  - `deletePin` and `updatePin`: as the first statement of the `else` (regular-user) branch, call `assertContextOpenToLearners(pin.getHistoricalContext(), contextId);`. This runs **before** the ownership check.

- [ ] **Step 4: Run the tests and check they pass**

Run: `mvn test -Dtest=MapPinServiceImplTest,MapPinControllerTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/historytalk/service/map/MapPinServiceImpl.java src/test/java/com/historytalk/service/map/MapPinServiceImplTest.java
git commit -m "fix(java): block learner pin update/delete on unpublished or deleted context"
```

- [ ] **Step 6: Change Report.** Run `git show --stat HEAD` and `git show -U0 HEAD | findstr "^@@ ^+++"`. Paste the output here and compare it with the manifest above. Explain any file outside the manifest or any count off by more than ±30 %.

---

### Task 2: Shared micro-precision timestamp on soft delete and pin restore API

**Change Manifest:**

| File | Status | Lines | Est. + / − | What |
|---|---|---|---|---|
| `src/main/java/com/historytalk/service/map/MapPinService.java` | Modify | after 5 | +2 / −0 | `import java.time.LocalDateTime;` + blank line |
| 〃 | Modify | 46-50 | +10 / −5 | New signature of `softDeleteAllPinsForContext` + new `restorePinsForContext`, both with Javadoc |
| `src/main/java/com/historytalk/service/map/MapPinServiceImpl.java` | Modify | base 262-277 (= 261-276 after T1) | +14 / −4 | Comment, signature, drop local `now`, stamp `deletedAt`; add `restorePinsForContext` (~12 lines); remove `import java.time.ZoneOffset` (base line 21) if unused |
| `src/main/java/com/historytalk/repository/MapPinRepository.java` | Modify | after 8 | +1 / −0 | `import java.time.LocalDateTime;` |
| 〃 | Modify | after 56 | +6 / −0 | `findByHistoricalContext_ContextIdAndDeletedAt` + Javadoc |
| `src/main/java/com/historytalk/service/historicalContext/HistoricalContextServiceImpl.java` | Modify | 269 | +1 / −1 | `now` truncated to micros |
| 〃 | Modify | 294 | +1 / −1 | Pass `now` to pins |
| `src/test/java/com/historytalk/service/map/MapPinServiceImplTest.java` | Modify | imports, end of class | +32 / −0 | 2 tests, `import java.util.List` |
| `src/test/java/com/historytalk/service/historicalContext/HistoricalContextServiceImplTest.java` | Modify | after 25 | +1 / −0 | `import java.time.LocalDateTime;` (`ArgumentCaptor` line 17 and `eq` line 30 are already imported) |
| 〃 | Modify | 139-149 | +13 / −11 | Replace `softDeleteContext_cascadesToPinsWithoutMapFocus` |

**Interfaces:**
- Produces (changed): `void MapPinService.softDeleteAllPinsForContext(String contextId, LocalDateTime deletedAt)`. It stamps the given value and no longer calls `now()` itself.
- Produces (new): `void MapPinService.restorePinsForContext(String contextId, LocalDateTime deletedAt)`. It loads the pins with that exact `deletedAt`, sets it to `null`, then calls `saveAll`. It does nothing when the list is empty.
- Produces (new): `List<MapPin> MapPinRepository.findByHistoricalContext_ContextIdAndDeletedAt(UUID contextId, LocalDateTime deletedAt)` (derived query, no `deletedAt IS NULL` filter, per TECH-GUIDE §2.3 admin path).

- [ ] **Step 1: Write the failing tests**

```java
// MapPinServiceImplTest
@Test
void softDeleteAllPinsForContext_stampsGivenTimestamp() {
    LocalDateTime t = LocalDateTime.of(2026, 11, 28, 10, 0, 0, 123_456_000);
    // repo findByHistoricalContext_ContextIdAndDeletedAtIsNull returns [p1, p2]
    mapPinService.softDeleteAllPinsForContext(ctxId, t);
    assertThat(p1.getDeletedAt()).isEqualTo(t);
    assertThat(p2.getDeletedAt()).isEqualTo(t);
}

@Test
void restorePinsForContext_clearsPinsWithMatchingTimestamp() {
    // repo findByHistoricalContext_ContextIdAndDeletedAt(ctxUuid, t) returns [p1 (deletedAt=t)]
    mapPinService.restorePinsForContext(ctxId, t);
    assertThat(p1.getDeletedAt()).isNull();
    verify(mapPinRepository).saveAll(List.of(p1));
}

// HistoricalContextServiceImplTest — replaces softDeleteContext_cascadesToPinsWithoutMapFocus (lines 139-149)
@Test
void softDeleteContext_stampsChildrenWithOneMicrosecondTimestamp() {
    // context with one quiz
    historicalContextService.softDeleteContext(contextId, uid, "CONTENT_ADMIN");
    ArgumentCaptor<LocalDateTime> ts = ArgumentCaptor.forClass(LocalDateTime.class);
    verify(mapPinService).softDeleteAllPinsForContext(eq(contextId), ts.capture());
    assertThat(ts.getValue()).isEqualTo(context.getDeletedAt()).isEqualTo(quiz.getDeletedAt());
    assertThat(ts.getValue().getNano() % 1_000).isZero();
}
```

- [ ] **Step 2: Run the tests and check they fail**

Run: `mvn test -Dtest=MapPinServiceImplTest,HistoricalContextServiceImplTest`
Expected: compilation FAILS because the new method signatures don't exist yet.

- [ ] **Step 3: Implement** the interface and impl changes listed under Interfaces.
  - At line 269, keep the file's fully-qualified style: `java.time.LocalDateTime now = java.time.LocalDateTime.now(java.time.ZoneOffset.UTC).truncatedTo(java.time.temporal.ChronoUnit.MICROS);`.
  - At line 294, use `mapPinService.softDeleteAllPinsForContext(contextId, now);`.

- [ ] **Step 4: Run the tests and check they pass**

Run: `mvn test -Dtest=MapPinServiceImplTest,HistoricalContextServiceImplTest,HistoricalContextStoryScriptTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/historytalk/service/map src/main/java/com/historytalk/repository/MapPinRepository.java src/main/java/com/historytalk/service/historicalContext/HistoricalContextServiceImpl.java src/test/java/com/historytalk/service
git commit -m "refactor(java): share one micro-precision timestamp across context soft-delete cascade"
```

- [ ] **Step 6: Change Report.** Do the same as Task 1 Step 6, against this task's manifest.

---

### Task 3: `ContextCascadeRestorer` wired into both restore paths

**Change Manifest:**

| File | Status | Lines | Est. + / − | What |
|---|---|---|---|---|
| `src/main/java/com/historytalk/service/historicalContext/ContextCascadeRestorer.java` | **Create** | 1-~55 | +55 / −0 | New `@Component` |
| `src/main/java/com/historytalk/repository/QuizRepository.java` | Modify | after 12 | +1 / −0 | `import java.time.LocalDateTime;` |
| 〃 | Modify | after 128 | +3 / −0 | `findByHistoricalContext_ContextIdAndDeletedAt` |
| `src/main/java/com/historytalk/repository/ChatSessionRepository.java` | Modify | after 70 | +2 / −0 | `findByHistoricalContext_ContextIdAndDeletedAt` (`LocalDateTime` already imported, line 10) |
| `src/main/java/com/historytalk/service/historicalContext/HistoricalContextServiceImpl.java` | Modify | after 51 | +1 / −0 | `private final ContextCascadeRestorer contextCascadeRestorer;` |
| 〃 | Modify | 306-315 (unchanged by T2, which only edited lines 1-for-1) | +15 / −10 | Rewrite `restoreContext` |
| `src/main/java/com/historytalk/service/trash/TrashServiceImpl.java` | Modify | after 41 | +1 / −0 | Restorer field (fully-qualified, matching lines 40-41) |
| 〃 | Modify | after 90 | +1 / −0 | `java.time.LocalDateTime deletedAt = context.getDeletedAt();` |
| 〃 | Modify | after 93 | +2 / −0 | `contextCascadeRestorer.restoreChildren(context.getContextId(), deletedAt);` |
| `src/test/java/com/historytalk/service/historicalContext/ContextCascadeRestorerTest.java` | **Create** | 1-~110 | +110 / −0 | 3 tests |
| `src/test/java/com/historytalk/service/historicalContext/HistoricalContextServiceImplTest.java` | Modify | imports | +3 / −0 | `assertThatThrownBy`, `verifyNoInteractions`, `ResourceNotFoundException` |
| 〃 | Modify | after 53 | +3 / −0 | `@Mock ContextCascadeRestorer` |
| 〃 | Modify | before `activeContext()` (base 151, ≈155 after T2) | +34 / −0 | 2 tests |
| `src/test/java/com/historytalk/service/trash/TrashServiceImplTest.java` | Modify | imports 3-24 | +3 / −0 | `HistoricalContext`, `ContextCascadeRestorer`, `ArgumentMatchers.any` |
| 〃 | Modify | after 48 | +3 / −0 | `@Mock ContextCascadeRestorer` |
| 〃 | Modify | after 88 | +21 / −0 | 1 test |

**Interfaces:**
- Consumes: `MapPinService.restorePinsForContext(String, LocalDateTime)` (Task 2).
- Produces: `@Component @RequiredArgsConstructor public class ContextCascadeRestorer` in `com.historytalk.service.historicalContext`, with fields `QuizRepository`, `ChatSessionRepository`, `MapPinService`, and one method:
  `@Transactional public void restoreChildren(UUID contextId, LocalDateTime contextDeletedAt)`.
  - If `contextDeletedAt == null`, return without touching anything.
  - Quizzes: `quizRepository.findByHistoricalContext_ContextIdAndDeletedAt(contextId, contextDeletedAt)` → set `deletedAt = null` → `saveAll`. Do not touch `quiz_session` or questions (BUS-SPEC §2.5/2.6).
  - Chat: `chatSessionRepository.findByHistoricalContext_ContextIdAndDeletedAt(contextId, contextDeletedAt)` → for each session, set `deletedAt = null`. In `session.getMessages()`, clear `deletedAt` only on messages whose `deletedAt` equals `contextDeletedAt`. Then `saveAll` the sessions. Never change `token` (BUS-SPEC §2.3).
  - Pins: `mapPinService.restorePinsForContext(contextId.toString(), contextDeletedAt)`.
- Produces: `List<Quiz> QuizRepository.findByHistoricalContext_ContextIdAndDeletedAt(UUID, LocalDateTime)` and `List<ChatSession> ChatSessionRepository.findByHistoricalContext_ContextIdAndDeletedAt(UUID, LocalDateTime)` (derived queries).

- [ ] **Step 1: Write the failing tests**

```java
// ContextCascadeRestorerTest (@ExtendWith(MockitoExtension.class); mocks QuizRepository, ChatSessionRepository, MapPinService)
@Test
void restoreChildren_clearsQuizzesSessionsAndPins() {
    // quizRepo returns [quiz(deletedAt=t)], sessionRepo returns [session(deletedAt=t, messages=[])]
    restorer.restoreChildren(ctxId, t);
    assertThat(quiz.getDeletedAt()).isNull();
    assertThat(session.getDeletedAt()).isNull();
    verify(quizRepository).findByHistoricalContext_ContextIdAndDeletedAt(ctxId, t);
    verify(chatSessionRepository).findByHistoricalContext_ContextIdAndDeletedAt(ctxId, t);
    verify(mapPinService).restorePinsForContext(ctxId.toString(), t);
}

@Test
void restoreChildren_onlyClearsMessagesWithContextTimestamp() {
    // session(deletedAt=t) with m1(deletedAt=t) and m2(deletedAt=t.minusDays(1))
    restorer.restoreChildren(ctxId, t);
    assertThat(m1.getDeletedAt()).isNull();
    assertThat(m2.getDeletedAt()).isEqualTo(t.minusDays(1));
}

@Test
void restoreChildren_nullTimestamp_doesNothing() {
    restorer.restoreChildren(ctxId, null);
    verifyNoInteractions(quizRepository, chatSessionRepository, mapPinService);
}

// HistoricalContextServiceImplTest
@Test
void restoreContext_restoresChildrenWithContextTimestamp() {
    // findById returns context(deletedAt=t); restoreById returns 1; documentRepository.findByEntityIdAndEntityType → List.of()
    historicalContextService.restoreContext(contextId);
    verify(contextCascadeRestorer).restoreChildren(context.getContextId(), t);
}

@Test
void restoreContext_notTrashed_throwsAndRestoresNothing() {
    // findById returns context(deletedAt=null); restoreById returns 0
    assertThatThrownBy(() -> historicalContextService.restoreContext(contextId))
            .isInstanceOf(ResourceNotFoundException.class);
    verifyNoInteractions(contextCascadeRestorer);
}

// TrashServiceImplTest
@Test
void restoreContexts_restoresChildrenWithOriginalTimestamp() {
    // findById returns context(deletedAt=t); documentRepository.findByEntityIdAndEntityType → List.of()
    BulkTrashActionResponse res = trashService.restoreContexts(List.of(id.toString()));
    assertThat(res.getResults().get(0).getStatus()).isEqualTo("RESTORED");
    verify(contextCascadeRestorer).restoreChildren(id, t);
}
```

- [ ] **Step 2: Run the tests and check they fail**

Run: `mvn test -Dtest=ContextCascadeRestorerTest,HistoricalContextServiceImplTest,TrashServiceImplTest`
Expected: compilation FAILS because `ContextCascadeRestorer` doesn't exist.

- [ ] **Step 3: Implement**
  - Add the two derived queries and `ContextCascadeRestorer` as listed under Interfaces.
  - `HistoricalContextServiceImpl.restoreContext` (lines 306-315):
    1. `findById(uuid)` → if missing, throw `ResourceNotFoundException` (same message as today).
    2. Read `deletedAt` *before* calling the existing `restoreById`.
    3. Keep the 0-rows → 404 check.
    4. Keep the docs restore.
    5. Call `contextCascadeRestorer.restoreChildren(uuid, deletedAt)` last.
  - `TrashServiceImpl.restoreContexts`: read `context.getDeletedAt()` into a local *before* `setDeletedAt(null)` (line 91). Call the restorer after the docs restore (line 93).

- [ ] **Step 4: Run the tests and check they pass**

Run: `mvn test -Dtest=ContextCascadeRestorerTest,HistoricalContextServiceImplTest,HistoricalContextStoryScriptTest,TrashServiceImplTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/historytalk/service/historicalContext src/main/java/com/historytalk/service/trash/TrashServiceImpl.java src/main/java/com/historytalk/repository/QuizRepository.java src/main/java/com/historytalk/repository/ChatSessionRepository.java src/test/java/com/historytalk/service
git commit -m "fix(java): restore pins, quizzes and chat sessions when restoring a context"
```

- [ ] **Step 6: Change Report.** Do the same as Task 1 Step 6, against this task's manifest.

---

### Task 4: Full validation and final change summary

- [ ] **Step 1: Full test suite**

Run: `mvn test`
Expected: `BUILD SUCCESS`, 0 failures.

- [ ] **Step 2: Start the app so Spring Data validates the three new derived queries**

Run: `mvn spring-boot:run`
Expected: the app starts with no `QueryCreationException` / `PropertyReferenceException`.

- [ ] **Step 3: Manual check in Swagger** (`http://localhost:8080/Historical-tell/api/v1/swagger-ui`)
  1. As CUSTOMER, create a pin on a published context. As CONTENT_ADMIN, unpublish the context. As CUSTOMER, `PUT` and `DELETE` that pin → both 404. As CONTENT_ADMIN, edit an ADMIN pin on the same context → 200.
  2. On a published context with 2 quizzes, 1 chat session and 2 pins (1 ADMIN, 1 USER), first soft-delete one quiz on its own. Then, as ADMIN/SYSTEM_ADMIN, soft-delete the context and restore it through the System Trash. Expected: the chat session, both pins and the other quiz come back. The quiz deleted before the context delete stays in the trash.

- [ ] **Step 4: Final Change Summary.** Run `git diff --stat 2fef852..HEAD` and paste the output. Compare with the **Change Manifest (all tasks)** table: 14 files, ≈ +457 / −39. List every deviation and its reason.
