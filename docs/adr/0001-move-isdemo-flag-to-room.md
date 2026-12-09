# Store Demo Session Flag in Room Instead of DataStore

Existing installs stored `demoSessionIds` in Preferences DataStore while **Sleep Sessions** lived in Room, forcing five callers to cross-join both stores and letting **Demo Sessions** leak into backups (`LocalBackupManager`) and latency estimation (`TodayViewModel`). We decided to add an `isDemo` column to `sleep_session` (Room v2 → v3 with an explicit `Migration(2, 3)` and a one-time backfill from legacy DataStore `demo_session_ids`), making Room the single source of truth behind the **Sleep Record** module seam.

## Considered Options

- **Keep Room at v2 and hide DataStore `demoSessionIds` internally inside Sleep Record**: Avoided a database migration, but preserved cross-store synchronization bugs and prevented SQL-level filtering of real **Sleep Sessions**.
- **Export `isDemo` in JSON backups (bumping backup schema v3 → v4)**: Added unnecessary complexity for throwaway sample data and risked breaking compatibility with existing v3 backups; instead, backups exclude `isDemo = true` sessions while keeping `schemaVersion = 3` so older backups import cleanly with `isDemo = false`.

## Consequences

- Existing users upgrading from `AppDatabase` v2 keep all sleep history via `ALTER TABLE sleep_session ADD COLUMN isDemo INTEGER NOT NULL DEFAULT 0` plus one-time backfill from legacy DataStore `demo_session_ids` (which is then cleared).
- Old v3 JSON backup files (plain or AES-256-GCM encrypted) remain 100% importable with `isDemo = false`.
- Room schema export `3.json` must be generated and verified alongside a `Migration(2, 3)` test.
