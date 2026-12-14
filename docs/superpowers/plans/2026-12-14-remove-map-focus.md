# Remove Map Focus Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Delete the map focus module from the Java backend and drop the `map_focus` table with a new Flyway migration.

**Architecture:** Map focus is already standalone: no other class imports it and the table has no foreign keys (dropped by `V20261112100000`). Removal is therefore deleting whole files, plus one `DROP TABLE` migration. Map pins and battle maps are separate features and stay unchanged.

**Tech Stack:** Java 21, Spring Boot 3.2.5, Flyway, PostgreSQL (schema `historical_schema`), Maven.

**Spec:** User request (2026-12-14): remove map focus from the code and drop its table by migration; the table is unused and has no data.

## Global Constraints

- Never edit or delete the applied migrations `V29__add_map_focus_table.sql` and `V20261112100000__decouple_map_focus_and_drop_pin_geojson.sql`; changing them breaks Flyway checksum validation.
- New migration name: `V20261214100000__drop_map_focus_table.sql`.
- Do not change `MapPin*`, `MapImageUpload*`, `battle_map` or `BattleMap*` code.
- Maven commands run from `Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/`. Java paths below are relative to that folder; `docs/` paths are relative to the repository root.
- Work on a branch `refactor/remove-map-focus`. A push to `main` deploys to production, so merge only after the checks in "Before merging".

## Review Focus

1. **The table is not empty on some environment** – `DROP TABLE` would delete that data silently. Covered by the pre-merge count check.
2. **Web or mobile still calls `/map-focuses`** – the endpoint returns an error after deploy. Covered by the pre-merge client search.
3. **Fresh database** – V29 creates the table, `V20261112100000` alters it, the new migration drops it; the full chain must run. Covered by Task 2, Step 3.
4. **Map pins broken by accident** – same package and similar names. Covered by the existing `MapPin*Test` classes in Task 1, Step 3.
5. **Table already dropped by hand** – the migration must still succeed. Covered by `IF EXISTS`.

## Before merging (needs people or access outside this repo)

- [ ] On every environment's database, run `SELECT count(*) FROM historical_schema.map_focus;`. Expected: `0`. If not, stop and ask.
- [ ] In `HistoryTalk-FE` and `HistoryTalk-mobile`, search for `map-focuses` and `mapFocus`. Expected: no live API call. If there is one, remove it and release the client first.

---

### Task 1: Remove the map focus code

**Files:**
- Delete: `src/main/java/com/historytalk/controller/map/MapFocusController.java`
- Delete: `src/main/java/com/historytalk/service/map/MapFocusService.java`
- Delete: `src/main/java/com/historytalk/service/map/MapFocusServiceImpl.java`
- Delete: `src/main/java/com/historytalk/repository/MapFocusRepository.java`
- Delete: `src/main/java/com/historytalk/entity/map/MapFocus.java`
- Delete: `src/main/java/com/historytalk/dto/map/CreateMapFocusRequest.java`
- Delete: `src/main/java/com/historytalk/dto/map/UpdateMapFocusRequest.java`
- Delete: `src/main/java/com/historytalk/dto/map/ReorderMapFocusRequest.java`
- Delete: `src/main/java/com/historytalk/dto/map/MapFocusResponse.java`
- Delete: `src/test/java/com/historytalk/controller/map/MapFocusControllerTest.java`
- Delete: `src/test/java/com/historytalk/service/map/MapFocusServiceImplTest.java`
- Modify: `docs/FE-contract/LocalContent_APIContract.md:22,1356,1362-1363,1387`

**Interfaces:**
- Consumes: nothing.
- Produces: no Java class maps the `map_focus` table, so Task 2 can drop it. The five `/api/v1/historical-contexts/{contextId}/map-focuses` endpoints no longer exist.

- [ ] **Step 1: Delete the 11 Java files** listed above with `git rm`. No other Java file needs an edit.

- [ ] **Step 2: Check that nothing refers to them**

Run: `grep -rniE "map[-_]?focus" src/main/java src/test/java`
Expected: no output.

- [ ] **Step 3: Run the full test suite**

Run: `mvn clean test`
Expected: BUILD SUCCESS with no failures. Baseline on 2026-12-14 was 117 classes / 996 tests; expect 115 classes / 988 tests.

`clean` matters: without it, deleted classes stay in `target/` and can hide a broken reference.

- [ ] **Step 4: Update the FE contract**
  - Line 22: in the "Map Pins & Focuses" bullet, remove every mention of focuses and keep the map pin part.
  - Line 1356: heading becomes `### 54. Quản lý Map Pins (Bản đồ số tương tác)`.
  - Lines 1362–1363: delete the "Camera Focuses" bullet and its sub-bullet.
  - Line 1387: remove `` , `GET /map-focuses` `` from the list.

- [ ] **Step 5: Commit**

```bash
git commit -am "refactor(java): remove unused map focus module"
```

### Task 2: Drop the `map_focus` table

**Files:**
- Create: `src/main/resources/db/migration/V20261214100000__drop_map_focus_table.sql`
- Modify: `docs/database/schema.sql:242-261,616`
- Modify: `docs/schema.sql:243-262,617`
- Modify: `docs/schema.txt:243-262,617`

**Interfaces:**
- Consumes: Task 1 (no entity maps the table).
- Produces: schema without `map_focus`.

- [ ] **Step 1: Create the migration**

```sql
-- Map focus (camera viewpoints) was removed from the product; the table was never used and holds no data.
-- Its indexes (idx_map_focus_context, idx_map_focus_active) are dropped with it.
DROP TABLE IF EXISTS historical_schema.map_focus;
```

No `CASCADE`: if something unexpected depends on the table, the migration should fail instead of dropping it too.

- [ ] **Step 2: Update the three schema snapshots.** Delete the `-- 12. TABLE: map_focus` block and the `idx_map_focus_context` line. Keep the numbers of the other sections.

- [ ] **Step 3: Run the migrations on a fresh local database**

Start an empty `pgvector/pgvector:pg15` container, point the `DB_*` variables at it, then run `mvn spring-boot:run` with your usual local `.env` values. Do not point it at the shared database.

Expected: the log shows version `20261214100000` applied and the application starts.

- [ ] **Step 4: Check the result**

```sql
SELECT to_regclass('historical_schema.map_focus') AS map_focus,
       to_regclass('historical_schema.map_pin')   AS map_pin;
```

Expected: `map_focus` is NULL and `map_pin` is not NULL.

- [ ] **Step 5: Smoke test** with a signed-in Content Admin token on the running app:
  - `GET /Historical-tell/api/v1/historical-contexts/{contextId}/map-pins?year=1954` with an existing context → 200.
  - `GET /Historical-tell/api/v1/historical-contexts/{contextId}/map-focuses` → 404.
  - Swagger UI no longer lists the `map-focuses` endpoints.

- [ ] **Step 6: Commit**

```bash
git add src/main/resources/db/migration/V20261214100000__drop_map_focus_table.sql ../../../docs/database/schema.sql ../../../docs/schema.sql ../../../docs/schema.txt
git commit -m "refactor(db): drop unused map_focus table"
```

---

## Rollback

Reverting the code does not bring the table back. To restore the feature, revert Task 1 and add a new migration that repeats the `CREATE TABLE` and the two indexes from V29 without the foreign keys. There is no data to recover.

## Not in this plan

- Old plans, the legacy reports under the service's `docs/`, `docs/report4_sdd/` and `docs/final_defense/` still mention map focus.
- `Report7_Final_Project.docx` mentions it in chapter V (test tables, milestone 6, UTC-405) and chapter VI ("camera points").
