# Settings Reorganization Implementation Plan

> **Superseded (2026-12-22):** the settings tab became a searchable menu of submenus with these groups (`ui/tabs/settings/SettingsCategories.kt`); the card layout below was never shipped and `SettingsCardOrderTest` was replaced by `SettingsMenuTest`.

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Regroup and reorder the settings screen cards so each card coheres, per the approved layout.

**Architecture:** Purely presentational change to the single Compose list in `SettingsScreen.kt`: move existing rows between cards, rename four card titles, and merge the three near-empty cards (Help / App / Attribution) into one "About" card. No changes to ViewModels, preferences, navigation, row content, or dialogs. An instrumented Compose UI test pins the new card order and category membership.

**Tech Stack:** Jetpack Compose (Material3), Compose UI test (`androidTest`), Gradle AGP 9.

**Spec:** Approved layout (top → bottom). Row content (labels, descriptions, handlers) stays byte-identical — only container card and position change:

| #   | Card title         | Rows (in order)                                                                                                                 |
| --- | ------------------ | ------------------------------------------------------------------------------------------------------------------------------- |
| 1   | Journal            | hide timeline, hide dosage dots, independent substance heights                                                                  |
| 2   | Dosing & safety    | show redose recommendation (+ `RedoseFractionsSection` when on), use intranasal for rectal, intake limits, interaction settings |
| 3   | Substances & units | custom substances, custom units, substance groups                                                                               |
| 4   | Appearance         | substance colors, visible tabs, app icon, haptic feedback                                                                       |
| 5   | Notifications      | reminders, live notification on new ingestion                                                                                   |
| 6   | Integrations       | webhooks, AnodyneWiki, health & vitals, FreakQuery shell                                                                        |
| 7   | AI assistant       | enable toggle, AI provider settings                                                                                             |
| 8   | Fun                | ultra fun mode (+ Freaklog Wrapped when enabled), achievements                                                                  |
| 9   | Privacy & data     | `LockSettingsSection`, `JournalClientsSection`, export/import & backup, delete everything                                       |
| 10  | About              | FAQ, source code, version text, original repository, attribution text                                                           |

## Global Constraints

- Package namespace `foo.pilz.freaklog`; design language: `CardWithTitle` sections, `SettingsButton`, `SettingsSwitchRow`, `HorizontalDivider` between rows (one divider **between** consecutive rows, none before the first).
- Multi-word card titles are sentence-case ("Dosing & safety", "Privacy & data", "Substances & units").
- No changes to `SettingsScreen` overload signatures, `SettingsPreview`, navigation routes, or `SettingsViewModel`.
- Zero new dependencies; no `gradle.lock` churn.
- Kotlin strict compile (`allWarningsAsErrors`) and Detekt stay green; do not add new `@Suppress`es.
- Every change is committed and pushed to `main` after verification (working rule 5).

## Review Focus

1. Ultra Fun mode ON → the Freaklog Wrapped button appears **only** in the Fun card, conditional on the toggle, with its divider moving with it. Covered by the new test's Fun-card membership check; the existing `NavigationAndToolsE2ETest.wrappedIsAvailableOnlyWhileUltraFunModeIsOn` must keep passing unmodified.
2. `isRedoseShown = false` → the fraction sliders stay hidden; the switch and the `if (isRedoseShown)` slider block moved as one unit into Dosing & safety. Verify by diff: the conditional block stays adjacent to its `SettingsSwitchRow` and no handler was edited.
3. The visible-tabs dialog, app-icon dialog, and delete-everything confirmation still open from their new home rows — same lambdas, only moved. Verify in the diff.
4. Merged cards (Privacy & data, About) show a divider between every consecutive row with no leading/trailing divider. Asserted by the new test's ordering checks.
5. `SettingsPreview` compiles unchanged (no signature change) — `assembleDebug` covers it; its preview rendering is not UI-tested.
6. All 22 icon imports stay used; the compiler (strict) rejects any leftover unused import.

---

### Task 1: Add instrumented card-order test (RED)

**Files:**

- Create: `app/src/androidTest/java/foo/pilz/freaklog/ui/tabs/settings/SettingsCardOrderTest.kt`

**Interfaces:**

- Consumes: the real app launched from `MainActivity`; settings tab reached exactly like `e2e/NavigationAndToolsE2ETest` does — `compose.onNodeWithText("Settings").performClick()` (bottom nav label), then wait for the `Custom units` row (present in both old and new layouts, so it doubles as "we are on settings").
- Produces: a stable, reusable assertion helper for the 10 card titles in order, used by the test and by future reorgs.

- [ ] **Step 1: Write the failing test**

Match `androidTest/.../e2e/NavigationAndToolsE2ETest.kt` conventions exactly: class-level
`@RunWith(AndroidJUnit4::class)`, `@OptIn(ExperimentalTestApi::class)`,
`@get:Rule val compose = createAndroidComposeRule<MainActivity>()` (import from
`androidx.compose.ui.test.junit4.v2`), and copy that file's `acceptConditionsIfShown()`
helper verbatim.

One `@Test fun funSettingsCardsAreGroupedAndOrdered()`:

1. `acceptConditionsIfShown()`; `compose.onNodeWithText("Settings").performClick()`;
   `compose.waitUntilAtLeastOneExists(hasText("Custom units"), timeoutMillis = 10_000)`.
2. Collect card-title first-appearance indices: `compose.onAllNodes(hasScrollToAction()).fetchSemanticsNodes()`, map each node's `Text` semantics (rows are `Text` semantics for labels), and for each of
   `listOf("Journal", "Dosing & safety", "Substances & units", "Appearance", "Notifications", "Integrations", "AI assistant", "Fun", "Privacy & data", "About")`
   compute the index of first occurrence in the (ordered) node list. Assert all 10 exist and the indices are strictly increasing.
3. LazyColumn recycles off-screen children, so make step 2 robust: run the collection through a loop of at most 3 passes; if any title is missing, `compose.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText(missingTitle))` for the first missing title, sleep 300 ms, `compose.waitForIdle()`, and re-collect.
4. Membership spot-checks (same node list, first-appearance indices):
   - `"Ultra fun mode"`, `"Achievements"` between the `"Fun"` and `"Privacy & data"` indices;
   - `"Delete everything"`, `"Export, import & backup"` after the `"Privacy & data"` index and before the `"About"` index;
   - `"Intake limits"`, `"Interaction settings"` between `"Dosing & safety"` and `"Substances & units"`.
5. Retired titles: `compose.onNodeWithText(t).assertDoesNotExist()` for `"Manage"`, `"Automation"`, `"Recommendations"`, `"App data"`, `"Attribution"`. Do not assert on `"Tools"`, `"Help"`, or `"Privacy"` (plain-text collision risk with unrelated prose).
6. Do not assert `"Freaklog Wrapped"` (fun mode off by default).

- [ ] **Step 2: Run test, verify RED (emulator only)**

Run: `adb devices` — if no emulator/device is online, proceed to Step 3 and record that the RED/RUN cycle will execute in CI's connected-tests job (API 31–37).
If online: `./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=foo.pilz.freaklog.ui.tabs.settings.SettingsCardOrderTest --no-daemon`
Expected: FAIL — `"Journal"` / `"Dosing & safety"` not found (screen still shows the old cards).

- [ ] **Step 3: Compile-check the test**

Run: `./gradlew :app:assembleDebugAndroidTest --no-daemon`
Expected: BUILD SUCCESSFUL (test compiles against the unchanged app; `allWarningsAsErrors` applies to androidTest too).

- [ ] **Step 4: Commit**

```bash
git add app/src/androidTest/java/foo/pilz/freaklog/ui/tabs/settings/SettingsCardOrderTest.kt
git commit -m "test: pin desired settings card order (failing)"
```

---

### Task 2: Reorganize the settings cards (GREEN)

**Files:**

- Modify: `app/src/main/java/foo/pilz/freaklog/ui/tabs/settings/SettingsScreen.kt` (the bottom `SettingsScreen` overload's inner content `Column` only)

**Interfaces:**

- Consumes: existing row blocks verbatim — `SettingsButton`, `SettingsSwitchRow`, `RedoseFractionsSection`, `LockSettingsSection`, `JournalClientsSection`, `HorizontalDivider`, and the same state/saver parameters (no signature change).
- Produces: the compiled screen in the approved order; Task 1's test passes.

- [ ] **Step 1: Rebuild the card list in the approved layout**

In the inner content `Column`, replace the 11 `CardWithTitle` blocks with the 10 from the spec table:

- Move each row block **verbatim** (including `performHaptic` calls, switch parameters, and conditional sub-content — the `if (isRedoseShown) { … }` pairs and the `if (isUltraFunModeEnabled) { divider + Freaklog Wrapped }` pair travel with their rows).
- `HorizontalDivider()` between consecutive rows only; none before the first row of a card.
- **Privacy & data** (approved order — note lock comes before journal access, which flips the current pair): `LockSettingsSection(…)` → `HorizontalDivider()` → `JournalClientsSection()` → `HorizontalDivider()` → export button → `HorizontalDivider()` → delete-everything button.
- **About**: FAQ button → `HorizontalDivider()` → source-code button → version `Text` (unchanged styling, no divider around it) → `HorizontalDivider()` → original-repository button → attribution `Text`.
- Both `SettingsScreen` overload signatures and `SettingsPreview` stay untouched.

- [ ] **Step 2: Import hygiene + diff self-check**

Strict Kotlin errors on unused imports. Check the diff shows rows renamed/moved only: no handler lambda, `onValueChange` expression, or string literal was edited (except the four card titles).

- [ ] **Step 3: Verify**

Run: `./gradlew :app:assembleDebug :app:lintDebug detektAll --no-daemon`
Expected: BUILD SUCCESSFUL, zero new Detekt findings (baseline untouched).

Run: `./gradlew :app:testDebugUnitTest --tests "foo.pilz.freaklog.ui.*" --no-daemon`
Expected: PASS.

If an emulator online from Task 1 Step 2: `./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=foo.pilz.freaklog.ui.tabs.settings.SettingsCardOrderTest --no-daemon`
Expected: PASS. Otherwise record "order test verified in CI connected-tests" and proceed.

- [ ] **Step 4: Commit + push**

```bash
git add app/src/main/java/foo/pilz/freaklog/ui/tabs/settings/SettingsScreen.kt
git commit -m "refactor(settings): regroup cards into coherent sections"
git pull --rebase origin main
git push origin main
```

---

## Self-review

- **Spec coverage:** every row from the current screen appears exactly once in the table; every table cell maps to a concrete row block in the file (spot-checked against `SettingsScreen.kt` lines 120–850) → no implicit `@Suppress` on the content composable, so nothing to re-check there — kept, not added. **Confirmed by `rg`**: no settings strings referenced in `app/src/test` or instrumented tests outside the E2E navigation helpers, which use row labels ("Custom units", "Ultra fun mode", "FreakQuery shell", "Intake limits", "Substance groups", "Reminders") — all retained.
- **Step scan:** each step has exactly one checkable outcome; test helper copied from a named file rather than re-derived.
- **Type consistency:** no new signatures introduced; test helper names (`SettingsCardOrderTest`) consistent across tasks.
- **Review Focus:** pinned to Task 1's assertions (items 1, 4), Task 2's diff checks (items 2, 3), `assembleDebug` (item 5), strict compile (item 6).
- **Proportion:** plan is shorter than the code it describes; row moves are table rows, not code blocks.
