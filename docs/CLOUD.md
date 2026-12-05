# Hey Genda cloud on Android (optional)

The app works fully without an account. **Settings → Account & Cloud** is shown only when the build has an API address.

- **Debug builds** use `http://10.0.2.2:8080`, which is the host PC as seen from the emulator. Cleartext is allowed only to 10.0.2.2, 127.0.0.1 and localhost.
- **Release builds** need `-PapiBaseUrl=https://…`.

## What it does

- **Sign-in.** You sign in with a 6-digit code sent by email; there is no password. Tokens are kept in EncryptedSharedPreferences.
- **Plans.** The server's entitlements decide what is allowed. Payment is a placeholder; see heygenda-backend `docs/BILLING_SPEC.md`.
- **Cloud Sync:**
  - **What syncs:** tasks, lists, notes, note folders, note pictures and calendar events, with the same protocol as the Windows app. List groups are not synced on Android.
  - **Turning it on.** You see a merge preview first. Nothing is replaced or deleted, and the device's never-synced default list hands its tasks over to the cloud default list.
  - **Recording.** Once sync is set up, local changes are queued in `sync_outbox`, in the same Room transaction as the change.
  - **Order.** Each sync run pushes first, then pulls. A pull never overwrites unsent edits.
  - **When it runs.** WorkManager runs sync with a network constraint, after local changes, when the app starts, and when the connection comes back.
  - **Conflicts keep both versions.** The cloud version keeps the id, the local version becomes "… (conflict copy)", and the conflict is listed as a sync issue. The copy is sent in the same run.
  - **Note conflicts can be resolved.** The issue remembers the conflict copy (`copyId`, Room schema 4). A banner above the note, or **Compare** in Settings → Sync issues, opens both versions; keep either one, combine both into the note, or keep both. The copy goes to Trash.
  - **Pictures** are uploaded before the note that uses them and downloaded when a note needs them.
  - **Errors.** A plan that ended (`read_only`) or offline status never deletes local data. `TENANT_NOT_FOUND` turns sync off and keeps the data.
- **Mail Archive** is available in the Windows app only.

## Code

| Part | Where |
| --- | --- |
| Sync engine, wire format, outbox recording, worker | `app/src/main/java/com/alondra1/app/data/sync/` (`SyncEngine`, `WireMapper`, `OutboxRecorder`, `SyncWorker`) |
| API client, session, account and settings UI | `auth/` (`ApiClient`, `SessionStore`, `AccountRepository`, `CloudAccountSection`) |
| Sync tables | `data/local/SyncEntities.kt`; Room schema 2 adds them (`MIGRATION_1_2`), schema 4 adds `sync_issues.copyId` (`MIGRATION_3_4`) |
| Note conflicts | `domain/NoteMerge.kt`, `NotesRepository.resolveConflict`, `features/notes/NoteConflictScreen.kt` |

## Tests

- `SyncEngineTest` and `WireMapperTest` (JVM, MockWebServer) cover the contract behaviour, including a note conflict that is then combined. All features: [FEATURE-MAP.md](FEATURE-MAP.md).
- To check against a real backend, run the devserver (`go run ./cmd/devserver -addr 127.0.0.1:8080 -dir .dev -grant-paid` in heygenda-backend), install the debug build on an emulator, and sign in. The codes are written to `.dev/codes.json` instead of being emailed.
