# Feature map: Hey Genda for Android

A complete, structured list of what the Android app does: high-level **capabilities**, the **features** inside each, and every **atomic feature** (one behavior you can test). Each feature names the code that implements it, the tests that cover it and the document that explains it. Use it to plan and add a feature **without scanning the code**: find the closest existing feature, follow its pointers, and use the [recipes](#recipes-adding-a-feature) at the end.

- User-facing description: [README](../README.md), [NOTES.md](NOTES.md), [CLOUD.md](CLOUD.md). Scope rules: [CLIENT-REQUIREMENTS.md](CLIENT-REQUIREMENTS.md).
- The same capabilities on Windows and in the backend: [heygenda-windows FEATURE-MAP](https://github.com/alondrauno/heygenda-windows/blob/main/docs/FEATURE-MAP.md) and [heygenda-backend FEATURE-MAP](https://github.com/alondrauno/heygenda-backend/blob/main/docs/FEATURE-MAP.md) (cross-platform parity table). IDs for shared features match the Windows map (`TODO-…`, `NOTE-…`, `SYNC-…`).
- Keep this file current: a change that adds, removes or changes a user-visible behavior updates its row here in the same commit.

**Status:** **Done**: implemented and tested. **Partial**: works with a stated limit. **Gap**: known missing piece.

**Paths** are relative to `app/src/main/java/com/alondra1/app/`. JVM tests are in `app/src/test/…`, device tests in `app/src/androidTest/…`.

## Capability overview

| # | Capability | Features | Main code |
| --- | --- | --- | --- |
| 1 | [App shell and navigation](#1-app-shell-and-navigation-shell) | Tabs, adaptive panes, deep links, onboarding, search | `navigation/AppNavigation.kt`, `MainActivity.kt`, `features/search`, `features/onboarding` |
| 2 | [To-do](#2-to-do-todo) | Tasks, lists, smart views, quick add, reminders, undo | `features/todo`, `data/repository/TodoRepository.kt`, `domain/TaskRules.kt` |
| 3 | [Notes](#3-notes-note) | Removed from the app (Todo-first desktop spec §8); note data still syncs | `features/notes`, `data/repository/NotesRepository.kt`, `NoteAssets.kt`, `domain/NoteMerge.kt` |
| 4 | [Calendar](#4-calendar-cal) | Month and agenda views, events, task dates, meeting notes | `features/calendar`, `data/repository/CalendarRepository.kt`, `domain/EventRules.kt` |
| 4b | [Tags](#4b-tags-tag) | One tag across tasks, notes and events; picker, filters, Settings → Tags, sync | `features/tags`, `data/repository/TagRepository.kt`, `domain/TagRules.kt` |
| 5 | [Reminders and notifications](#5-reminders-and-notifications-rem) | Channels, scheduling, permission, privacy | `data/notifications` |
| 6 | [Hey Genda account and cloud](#6-heygenda-account-and-cloud-cloud) | Sign-in, plan, devices | `auth/` |
| 7 | [Cloud Sync](#7-cloud-sync-sync) | Enable and merge, outbox, push and pull, conflicts, pictures, worker | `data/sync/` |
| 8 | [Settings, appearance and data](#8-settings-appearance-and-data-set) | Settings, theme, local data deletion, backup rules | `features/settings`, `data/settings`, `design/Theme.kt` |
| 9 | [Build and quality](#9-build-and-quality-ops) | Builds, signing, free vs. cloud builds, CI, schema check | `app/build.gradle.kts`, `.github/workflows` |

---

## 1. App shell and navigation (`SHELL`)

Code: `navigation/AppNavigation.kt` (`Routes`, `AppNavHost`, `LocalOpenNoteConflict`), `MainActivity.kt`, `ui/Common.kt`. Tests: `AppFlowsTest`, `TabletAndOnboardingTest` (Robolectric).

| ID | Atomic feature | Status | Notes |
| --- | --- | --- | --- |
| SHELL-NAV-01 | Three tabs: My Day, Planned, Lists (compact bottom bar, hidden with the keyboard); the calendar is Planned's Calendar view. No standalone Notes or Mail (Todo-first desktop spec §8) | Done | Earlier tab choices (To-do, Calendar, Notes) are migrated; Notes opens My Day. `AppFlowsTest.bottomNavigationHasTheThreeDestinationsInOrder`. |
| SHELL-NAV-02 | Bottom bar on phones, navigation rail from 600 dp, list/detail panes from 840 dp | Done | |
| SHELL-NAV-03 | Deep links `alondra1://task|note|event/{id}` | Done | |
| SHELL-ONB-01 | First run: welcome, optionally start with example tasks | Done | `features/onboarding/WelcomeScreen.kt`. |
| SHELL-SRCH-01 | One search across tasks and events (notes are not searched or shown) | Done | `features/search`, `data/repository/SearchRepository.kt`. |
| SHELL-UNDO-01 | Snackbar Undo for complete, delete, trash | Done | |

## 2. To-do (`TODO`)

Code: `features/todo/` (`TodoScreen`, `TodoViewModel`, `TaskDetailScreen`), `data/repository/TodoRepository.kt`, `domain/TaskRules.kt`, `data/local/Entities.kt` (`TaskEntity`, `TaskListEntity`). Tests: `TaskRulesTest`, `RepositoriesTest`, `AppFlowsTest`, `DialogFlowsTest`. Contract: heygenda-backend `contract/schemas/todo-v1.schema.json`.

| ID | Atomic feature | Status | Notes |
| --- | --- | --- | --- |
| TODO-TASK-01 | Create, edit, delete (Undo), complete and reopen | Done | |
| TODO-TASK-02 | Title (1–500 chars), notes, important | Done | |
| TODO-TASK-03 | Steps (subtasks): add, check, reorder, remove; unknown keys of each step kept | Done | `TaskJson`, `TaskParityRepositoryTest`. |
| TODO-TASK-06 | File attachments: system picker, private copy per SHA-256, upload before the task with Cloud Sync, download on demand with hash check, open or share through a FileProvider; apps, installers and scripts are never opened (share only); refused uploads show why with Retry; conflicts merge attachments three-way | Done | `features/todo/Attachments.kt`, `data/repository/TaskFiles.kt`, `domain/AttachmentMerge.kt`. |
| TODO-TASK-08 | Move a task to another list | Done | Task detail. |
| TODO-TASK-10 | A task can remember the note it came from (`sourceNoteId`) | Done | Checklist → task. |
| TODO-DATE-01 | Due date and optional time | Done | |
| TODO-DATE-02 | My Day (explicit; starts empty each day) | Done | |
| TODO-DATE-03 | Repeats: daily, weekdays, weekly, monthly, yearly, every N; series anchor (Jan 31 → Feb 28 → Mar 31), end date | Done | `domain/TaskModel.kt` (`Recurrence`, port of the Windows rules), `TaskParityTest`. |
| TODO-DATE-04 | Completing a repeating task moves it to the next occurrence (start date and reminders shift, steps reset) in one transaction; one completion record per occurrence | Done | `TaskCompletion`, `TodoRepository.setCompleted`. |
| TODO-DATE-05 | Start date | Done | |
| TODO-HIST-01 | Completion history (local, synced with the completing change as `append_completion`, received from other devices) | Done | `completion_records`; Undo removes an unsent entry. |
| TODO-REM-01 | Several reminders per task (definitions synced; delivery state stays on the device) | Done | One WorkManager job per reminder, no duplicates. |
| TODO-LIST-01 | Create and rename lists; reorder with Move up/down | Done | |
| TODO-LIST-02 | Delete a list (asks): move its tasks to Tasks (recommended) or delete them | Done | Default list can't be deleted. |
| TODO-LIST-03 | List groups: create, rename, remove (lists are kept, ungrouped), move a list to a group, collapse (device-local) | Done | Synced as kind `group`. |
| TODO-VIEW-01 | Smart views: My Day, Important, Planned, Upcoming, Overdue, All, Completed, Unscheduled | Done | Same rules as Windows. |
| TODO-VIEW-02 | Sort | Done | |
| TODO-VIEW-03 | All Tasks filter: Open, All, Completed | Done | |
| TODO-VIEW-06 | Counts computed from the same rules as the lists | Done | |
| TODO-ADD-03 | Quick add in context (My Day, Important, list, default list) | Done | |
| TODO-ADD-01 | Natural-language quick add | Gap | |
| TODO-DATA-01 | Export or import | Gap | Cloud export via the backend. |

## 3. Notes (`NOTE`)

**Removed from Android on 2026-12-05 (Todo-first desktop spec §8):** standalone Notes are an optional module of the
Windows and Mac apps only. Android shows no Notes tab, note screens, note search results, note links in Tags, Meeting
notes on events, share-to-note or note-conflict Compare; `alondra1://note/{id}` is no longer handled. Note records,
folders and their pictures stay in the database and keep syncing (pictures of notes from other devices are no longer
downloaded), so nothing is lost. The rows below record what the removed screens did.

Code (data only): `data/repository/NotesRepository.kt`, `data/repository/NoteAssets.kt`, `domain/NoteRules.kt`, `domain/NoteMerge.kt`, editor bundle `app/src/main/assets/notes-editor` (built in heygenda-backend `contract/notes-editor`). Room: `notes`, `note_folders`, `note_assets`, FTS4 `notes_fts`. Tests: `RichNotesTest`, `MigrationTest`, `DialogFlowsTest`. Docs: [NOTES.md](NOTES.md).

### NOTE-ORG: Organization

| ID | Atomic feature | Status | Notes |
| --- | --- | --- | --- |
| NOTE-ORG-02 | Views: All notes, Favorites, folders, Archive, Trash (chooser with counts) | Removed | |
| NOTE-ORG-03 | New note (starts in the current folder or as a favorite) | Removed | |
| NOTE-ORG-04 | Favorite, pin, archive | Removed | |
| NOTE-ORG-05 | Move to a folder (menu) | Removed | No drag and drop. |
| NOTE-ORG-06 | Folders: new, rename, delete (notes kept) by long-press | Removed | |
| NOTE-ORG-07 | Nested folders UI | Removed | Nested folders from Windows are kept. |
| NOTE-ORG-08 | Trash with Undo; restore; delete permanently (asks); empty (asks); 30-day retention | Removed | Retention is not configurable. |
| NOTE-ORG-09 | Sort by last edited, created, title | Removed | |
| NOTE-ORG-10 | List previews, dates, picture thumbnails | Removed | |

### NOTE-EDIT: Editor

| ID | Atomic feature | Status | Notes |
| --- | --- | --- | --- |
| NOTE-EDIT-01 | Same rich editor as Windows in the system WebView (touch layout, toolbar above the keyboard) | Removed | All formatting of NOTE-EDIT/LIST/TBL on Windows. |
| NOTE-EDIT-08 | Unknown content kept; newer schema opens read-only | Removed | |
| NOTE-EDIT-12 | Fallback plain-text editor without a working WebView; rich notes then read-only | Removed | |
| NOTE-LIST-03 | Checklist item → task, linked | Removed | |
| NOTE-TBL-04 | Column resizing by touch | Removed | Widths from Windows are kept. |

### NOTE-PIC: Pictures

| ID | Atomic feature | Status | Notes |
| --- | --- | --- | --- |
| NOTE-PIC-01 | Add from the system photo picker, by paste, or the share sheet | Removed | No drag and drop. |
| NOTE-PIC-02 | PNG, JPEG, GIF, WebP checked from the bytes; stored once by SHA-256 in `files/notes-assets` | Removed | |
| NOTE-PIC-05 | Limits: 20 MB per picture, 100 MB per note | Removed | |
| NOTE-PIC-06 | Loading web pictures pasted into a note | Removed | |

### NOTE-SAVE, NOTE-SRCH

| ID | Atomic feature | Status | Notes |
| --- | --- | --- | --- |
| NOTE-SAVE-01 | Autosave about 0.45 s after typing stops | Removed | |
| NOTE-SAVE-02 | Immediate save on back, leaving the note, app going to the background | Removed | |
| NOTE-SAVE-04 | 2 MB limit for text and tables | Removed | |
| NOTE-SRCH-01 | Full-text search (FTS4, prefix per word) | Removed | Also in the global search. |

### NOTE-LINK and sharing

| ID | Atomic feature | Status | Notes |
| --- | --- | --- | --- |
| NOTE-LINK-01 | Link a task or an event (**Link a task or event**) | Removed | No contacts or mail on Android. |
| NOTE-LINK-02 | Link chips open the task or event; × removes the link | Removed | |
| NOTE-LINK-04 | Meeting notes from an event | Removed | See CAL-MEET-01. |
| NOTE-SHARE-01 | Share text or pictures from other apps → new note | Removed | `ShareToNote.kt`, manifest `SEND` filters. |
| NOTE-SHARE-02 | Share a note as text | Removed | |
| NOTE-IO-01 | Export as HTML or Markdown; import | Removed | Windows only. |

### NOTE-SYNC: Sync and conflicts

| ID | Atomic feature | Status | Notes |
| --- | --- | --- | --- |
| NOTE-SYNC-01 | Notes, folders and pictures sync | Removed | |
| NOTE-SYNC-02 | Conflicts keep both; the sync issue remembers the conflict copy (`copyId`) | Removed | Room schema 4. |
| NOTE-SYNC-03 | Banner above the note; **Compare** in Settings → Sync issues | Removed | |
| NOTE-SYNC-04 | Compare screen: both versions with lines only in one version marked | Removed | `NoteConflictScreen.kt`. |
| NOTE-SYNC-05 | Keep other device's, keep this device's, combine both, keep both | Removed | Same rules as Windows (`NoteMerge`). |

## 4. Calendar (`CAL`)

Code: `features/calendar/CalendarScreens.kt` (`CalendarScreen`, `EventEditorScreen`, `EventEditorViewModel`), `data/repository/CalendarRepository.kt`, `domain/EventRules.kt`, `EventEntity`. Tests: `NoteAndEventRulesTest`, `RepositoriesTest`, `AppFlowsTest`, `DialogFlowsTest`. Contract: heygenda-backend `contract/schemas/calendar-v1.schema.json`.

| ID | Atomic feature | Status | Notes |
| --- | --- | --- | --- |
| CAL-VIEW-01 | Month grid with a day panel | Done | |
| CAL-VIEW-04 | Agenda of the next 60 days | Done | |
| CAL-VIEW-05 | Filter Events, Tasks or Both; task due dates in their own color, open the task | Done | Tasks are never copied as events. |
| CAL-VIEW-06 | Add a task or an event from the selected day | Done | |
| CAL-EDIT-01 | Create, edit, delete (Undo) events: title, description, all day, start, end, reminder | Done | |
| CAL-EDIT-03 | Timed events store UTC + time zone; all-day events store dates (end inclusive) | Done | |
| CAL-EDIT-04 | End must not be before start; moving the start keeps the duration | Done | |
| CAL-MEET-01 | **Meeting notes** on a saved event: opens the linked note or creates one from the meeting template | Done | Template shared with Windows. |
| CAL-SYS-01 | System calendar access | Gap | By design; no calendar permission. |
| CAL-REP-01 | Repeating events | Gap | |

### 4b. Tags (`TAG`)

FEATURES_EXTENSION Part B §2. Code: `domain/TagRules.kt`, `data/local/TagEntities.kt` (schema 7), `data/repository/TagRepository.kt`, `features/tags/Tags.kt`; sync kinds `tag` and `tag_link` in `data/sync/SyncEngine.kt`. Tests: `TagsTest`, `SyncEngineTest`, `MigrationTest`, `AppFlowsTest`, `DialogFlowsTest`. Contract: heygenda-backend `contract/schemas/tags-v1`, `tag-links-v1`. IDs match the Windows map.

| ID | Atomic feature | Status | Notes |
| --- | --- | --- | --- |
| TAG-01 | One tag across tasks, notes and events; unique names ignoring case; at most 500 tags and 50 per item | Done | Link ids and name keys identical to the cloud, Windows and Web (shared test vectors). |
| TAG-02 | Picker: find, check or uncheck, create from what was typed; chips with remove on the task, the note and a saved event | Done | Unassigning keeps the link as removed, so it comes back with the same id. |
| TAG-03 | `#tag` on task cards and note rows; tag filter chips in task lists and Notes | Done | |
| TAG-04 | Settings → Tags: add, rename, color, delete with usage in words; deleting keeps the items | Done | Color is a hint; the name is always shown. |
| TAG-05 | Show items: everything with a tag across To-do, Notes and Calendar; Windows mail with the tag is counted | Done | Mail stays on the Windows PC. |
| TAG-06 | Sync: tags after the items they label, links last; a duplicate name made offline merges into the cloud's tag without a sync issue | Done | Deleting a tag sends only the tag (the cloud deletes its links). |

## 5. Reminders and notifications (`REM`)

Code: `data/notifications/` (`Notifications.kt`, `WorkManagerReminderScheduler.kt`, `TimeChangeReceiver.kt`). Tests: `RepositoriesTest`, `TaskRulesTest`.

| ID | Atomic feature | Status | Notes |
| --- | --- | --- | --- |
| REM-CH-01 | Separate channels for task and event reminders | Done | |
| REM-SCH-01 | One unique pending job per task reminder and per event; edits replan them; complete or delete cancels them | Done | Jobs of schema 4 (one per task) are cancelled too. |
| REM-SCH-02 | Approximate delivery (WorkManager); survives reboots; re-planned on time zone or clock change | Done | No exact alarms. |
| REM-SCH-03 | All-day event reminders count from 09:00 on the start day | Done | |
| REM-PERM-01 | `POST_NOTIFICATIONS` asked only when a reminder is turned on; denial explained | Done | |
| REM-PRIV-01 | Lock-screen privacy (only "Hey Genda reminder") on by default | Done | Settings toggle. |

## 6. Hey Genda account and cloud (`CLOUD`)

Code: `auth/` (`ApiClient`, `SessionStore`, `AccountRepository`, `CloudAccountSection`, `AccountSection`). Tests: `SyncEngineTest`, `WireMapperTest`. Docs: [CLOUD.md](CLOUD.md).

| ID | Atomic feature | Status | Notes |
| --- | --- | --- | --- |
| CLOUD-AUTH-01 | Sign in with a 6-digit email code | Done | Shown only in builds with an API URL. |
| CLOUD-AUTH-02 | Tokens in EncryptedSharedPreferences | Done | |
| CLOUD-PLAN-01 | Plan and entitlements from the server | Done | |
| CLOUD-CFG-01 | Release: signed discovery of the flavor's environment; debug: local dev server `http://10.0.2.2:8080` (`-PapiBaseUrl` overrides) | Done | A fixed address must be loopback/emulator host or a host of the build's environment. |
| CLOUD-ENV-01 | Product flavors `prod` and `dev`: application id `com.alondra1.app(.dev)`, name *Hey Genda (Dev)*, API origin, discovery sources and trusted keys | Done | `BuildEnvironment`, `app/build.gradle.kts`. |
| CLOUD-DISC-01 | Signed discovery manifest: Ed25519 (own implementation, minSdk 29), environment, validity, monotonic version, host allowlist | Done | Passes the 32 shared fixture cases (`src/test/resources/discovery-v1`). |
| CLOUD-DISC-02 | Primary, mirror, verified cache in DataStore, bundled list until its expiry; no redirects, conditional GET; refresh every 15 min with jitter and after an offline sync | Done | `CloudEndpoints`, `SyncWorker`. |
| CLOUD-DISC-03 | Failover on transport errors, timeouts, 502/503/504 (Retry-After); never on 401/403/404/429; same body; no refresh replay | Done | `FailoverInterceptor`, `DiscoveryTest`. |
| CLOUD-SPACE-01 | Choose among several spaces; per-space data | Gap | Personal space (spec v1.1 §8.3, P0 personal / P1 shared). |
| CLOUD-SHARE-01 | Shared lists (shared lists spec V2.1 §3.7): a Shared lists section in Lists (no new tab), New shared list (Together, Assigned, Each on their own), Join with a code or the email link; the email's link itself opens the app (App Links on `app.alondra1.dev`; prod once its certificate is published) and the Web join page's Open in the Hey Genda app uses `alondra1://` (Dev `alondra1-dev://`), both opening Lists with the invitation shown, a sheet per list with ticks by role and mode, add (with due date and repeat) and delete for owners and editors, progress overall and by person, people, invitations, revoke, remove, leave, delete; task details with comments (one thread per task, or per participant in Each on their own, submission notes, Ask for corrections) and Stop repeating | Done (offline copy) | `domain/SharedLists.kt`, `data/repository/SharedListsRepository.kt` (this device's copy per account: an encrypted file in no-backup storage; opens offline; ticks, new tasks and comments made offline are queued and sent in order; refused changes dropped with a notice; lists the account lost removed at the next refresh; logging out deletes the copy; Email settings and Email me about this list for the server's notification emails, with the device's time zone), `features/shared/SharedListsUi.kt`; `SharedListsTest`, `SharedListsRepositoryTest`, `SharedListsOfflineTest`, `SharedTaskCommentsUiTest`. No space header; no attachments. Each next instance of a repeating task is made by the server. |
| MAIL-ARCH-01 | Mail Archive | Gap | Windows only (no mail on Android). |

## 7. Cloud Sync (`SYNC`)

Code: `data/sync/` (`SyncEngine`, `WireMapper`, `OutboxRecorder`, `ChangeRecorder`, `SyncWorker`), `data/local/SyncEntities.kt`. Tests: `SyncEngineTest`, `WireMapperTest`, `RichNotesTest`.

| ID | Atomic feature | Status | Notes |
| --- | --- | --- | --- |
| SYNC-KIND-01 | Kinds: list groups, task lists, tasks (steps, repeat, start date, reminders), note folders, notes (+ pictures), calendar events; completion records | Done | Groups before lists in a push. |
| SYNC-ON-01 | Merge preview, then download and merge (nothing replaced or deleted) | Done | |
| SYNC-ON-02 | Never-synced default list hands its tasks to the cloud default list | Done | |
| SYNC-OUT-01 | Local changes queued in `sync_outbox` in the same Room transaction | Done | |
| SYNC-RUN-01 | Push first, then pull; unknown server fields kept (`remoteJson`) | Done | |
| SYNC-RUN-02 | A pull never overwrites unsent edits | Done | |
| SYNC-RUN-04 | WorkManager with a network constraint: after changes, at start, when the network returns | Done | |
| SYNC-CONF-01 | Conflicts keep both; copy sent in the same run | Done | |
| SYNC-CONF-02 | Sync issues list (OK to dismiss; Compare for notes) | Done | |
| SYNC-ERR-01 | Plan ended or offline never deletes local data; `TENANT_NOT_FOUND` turns sync off | Done | |

## 8. Settings, appearance and data (`SET`)

Code: `features/settings/SettingsScreen.kt`, `data/settings/SettingsRepository.kt` (DataStore), `design/Theme.kt`, `res/xml/data_extraction_rules.xml`. Tests: `AppFlowsTest`, `RepositoriesTest`.

| ID | Atomic feature | Status | Notes |
| --- | --- | --- | --- |
| SET-GEN-01 | Theme: dark (default), light, follow system | Done | |
| SET-GEN-02 | First day of week, time format, default list for new tasks | Done | |
| SET-PRIV-01 | Delete local data: shows counts, type DELETE to confirm | Done | |
| SET-PRIV-02 | No OS cloud backup; device-to-device transfer of data but not tokens | Done | |
| SET-PRIV-03 | No ads, no crash reports (messages, stacks, files); free builds make no network request unless usage statistics are turned on | Done | |
| SET-PRIV-04 | Optional usage statistics (analytics spec §3–§6): off unless turned on in Settings → Privacy & data (when the app has a cloud, never in demo mode); random installation id made on opting in, deleted with the queue on opting out; nothing before consent; registry values only (tasks by view, lists, Plan for me gate and results, shared lists, launches, sessions); queue kept a week, batches of 50, backoff; guest events without the token, signed-in events with it, `registration_done` links the installation | Done | `data/telemetry/`; `TelemetryTest`, `TelemetryTransportTest`, `AppFlowsTest` (no titles). |
| SET-PRIV-05 | Crash counts: the uncaught-exception handler writes a marker (time and session) and the next start sends `app_crashed` fatal once; never a message, stack or file | Done | Only with usage statistics on. |
| SET-ACC-01 | Accessibility: TalkBack labels, 200 % font tested | Done | Robolectric test at 200 %. |
| SET-ABOUT-01 | About: version and environment, Copy diagnostics (no email address, ids or contents), Send feedback on dev (`BuildConfig.FEEDBACK_URL`, the public heygenda-www issue form; empty in prod) | Done | `features/settings/Diagnostics.kt`, `AppFlowsTest.aboutShowsVersionEnvironmentDiagnosticsAndFeedback`. |

## 9. Build and quality (`OPS`)

| ID | Atomic feature | Status | Notes |
| --- | --- | --- | --- |
| OPS-BUILD-01 | Flavors × build types (prodDebug, prodRelease, devDebug, devRelease); min SDK 29, target 35 | Done | Check the current Play target-API policy before publishing. |
| OPS-ENV-01 | `scripts/check-environment.sh`: a bundle of one environment contains no endpoint of the other, prod no debug server | Done | Run in CI and before publishing. |
| OPS-REL-01 | Dev APK (`com.alondra1.app.dev`, signed with the stable Dev key) on every main push, published as `HeyGenda-dev.apk` with a `.sha256` to the public `dev-latest` prerelease | Done | `release.yml` job `dev-apk`; secrets `HEYGENDA_DEV_KEYSTORE_BASE64` and `_PASSWORD`. |
| OPS-REL-02 | Prod bundle on `vX.Y.Z`, signed with the upload key and published only after approval in the `prod` environment; Play internal track when configured | Done | Secrets `ANDROID_UPLOAD_*`, `PLAY_SERVICE_ACCOUNT_JSON`. |
| OPS-SIGN-01 | Release signing only from CI environment variables | Done | |
| OPS-DB-01 | Room schema exported to `app/schemas`; `committedSchemaMatchesTheEntities` fails without a new version and migration | Done | Current version **5**. |
| OPS-CI-01 | CI: lint, JVM tests of both flavors, dev APK, both release bundles with the environment check, emulator tests (`connectedProdDebugAndroidTest`) | Done | Actions pinned to commit SHAs. |
| OPS-UI-01 | Screenshot and accessibility set on a 360×640 dp phone: My Day, Planned (list and calendar), Lists, Notes and a task's attachment detail. Each tappable control must have a spoken name and a target of at least 48×48 dp. Screenshots go to `app/build/outputs/screens/` (CI artifact `reports`) for review, not pixel diffs | Done | `ScreenRegressionTest`. It found unnamed switches (task detail, event editor, settings) and the unnamed New note button: switch rows are now `toggleable` with `Role.Switch`. |

---

## Data stores

| Store | Where | Notes |
| --- | --- | --- |
| Room `alondra1.db` | app private storage | Version 4. Migrations: 1→2 sync tables, 2→3 rich notes (+ FTS4), 3→4 `sync_issues.copyId`. |
| Note pictures | `files/notes-assets/<ab>/<sha256>` | Content-addressed. |
| Settings | DataStore | |
| Session tokens | EncryptedSharedPreferences | Excluded from device transfer. |

## Recipes: adding a feature

- **A task field** [`TODO-DATE-01`]: `TaskEntity` (+ Room migration and schema JSON; bump the version in `committedSchemaMatchesTheEntities`) → `TodoRepository` → `WireMapper` (both directions; keep `remoteJson` merging) → `TaskDetailScreen` → shared contract change first in heygenda-backend → `RepositoriesTest`, `WireMapperTest`.
- **A Room schema change** [`MIGRATION_3_4`]: entity change → `AppDatabase` version + `MIGRATION_x_y` appended to `MIGRATIONS` → build (exports `schemas/…/<n>.json`, commit it) → `MigrationTest` case → update the version in `RepositoriesTest.committedSchemaMatchesTheEntities`.
- **A note action** [`NOTE-ORG-04`]: `NotesRepository` method using `edit()` (records the change for sync) → `NotesViewModel` / `NoteEditorViewModel` → menu item in `NotesScreens.kt` → `RichNotesTest`.
- **A notes editor feature**: change the shared editor in heygenda-backend `contract/notes-editor`, run `npm run build` (copies the bundle into `app/src/main/assets/notes-editor`), commit the bundle here; new host messages go in `handleEditorMessage` (`NotesScreens.kt`).
- **A new screen** [`NoteConflictScreen`]: composable in `features/<area>` → route in `Routes` and `AppNavHost` (`navigation/AppNavigation.kt`) → navigation callbacks run on the main thread (`withContext(Dispatchers.Main)` after database work) → test in `DialogFlowsTest` (device) or `AppFlowsTest` (Robolectric).
- **A synced kind**: backend first (schema, OpenAPI, kind) → `EntityType` → `WireMapper` → `SyncEngine` (`applyRecord`, `keepBoth`, push and bootstrap) → `OutboxRecorder` hooks in the repository → `SyncEngineTest`.
- **A setting** [`SET-GEN-02`]: key in `SettingsRepository` → row in `SettingsScreen` → read it in the view model.

After any feature: update its row here, the README or module doc, and the backend parity table when the feature exists on more than one platform.
