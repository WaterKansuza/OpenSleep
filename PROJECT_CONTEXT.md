# OpenSleep — Project Context
> Generated on 2026-12-09 from commit N/A (no `.git` directory in `<PROJECT_PATH>`). Source of truth: the code.

## 1. Purpose & Product Summary

OpenSleep (`io.github.waterkansuza.opensleep`, GPL-3.0, `v0.5.1` / `versionCode = 6`, localized in Vietnamese default + English `values-en`) is an open-source, local-first Android native sleep tracker, sleep-debt recovery planner, and smart alarm application tailored especially for late-night / irregular-schedule users ("night owls"). It enables low-friction daily sleep tracking without user accounts, cloud servers, subscriptions, or telemetry SDKs.

Core capabilities include: (1) a 14-day exponentially decayed Sleep Debt model (`SleepDebtEngine`) with recovery asymmetry, capped multi-day repayment plans, power-nap credit, missing-day confidence tracking, and Today's Energy Score; (2) dual-mode on-device sleep sensing (`DefaultSleepSensing`) defaulting to passive accelerometer + RMS audio + async energy-gated YAMNet classification, with opt-in Experimental 18.75 kHz CW ultrasonic sonar in C++/Oboe; (3) debt-aware Smart Wake alarms, recurring weekday alarms, wind-down (`+15m` snooze), and caffeine cutoff reminders (`SleepScheduleManager`); and (4) non-diagnostic chronotype detection, Social Jetlag analytics, habit-note impact analysis, searchable Dream Journal, multi-page PDF/CSV export, and optional AES-256-GCM v4 JSON backups. Distribution is split into a zero-internet `foss` flavor and a `github` self-updating flavor.

## 2. Tech Stack

| Layer | Technology | Version | Where it's configured |
|---|---|---|---|
| App Language | Kotlin (`jvmTarget` via Java 17) | `2.3.20` | `gradle/libs.versions.toml`, `app/build.gradle.kts` |
| Native DSP Language | C++17 (`-std=c++17 -O3 -ffast-math`, `c++_shared`, `arm64-v8a` / `armeabi-v7a`) | C++17 | `app/build.gradle.kts`, `app/src/main/cpp/CMakeLists.txt` |
| Android SDK | `minSdk 26`, `targetSdk 37`, `compileSdk 37` | API 26–37 | `app/build.gradle.kts` |
| Build System | Gradle Wrapper, AGP, KSP, CMake, Foojay toolchain | Gradle `9.6.0` (daemon JVM `21`), AGP `9.1.1`, KSP `2.3.6`, CMake `3.22.1`, Foojay `1.0.0` | `gradle/wrapper/gradle-wrapper.properties`, `gradle/gradle-daemon-jvm.properties`, `gradle/libs.versions.toml`, `settings.gradle.kts`, `app/build.gradle.kts` |
| UI & Typography | Jetpack Compose, Material 3, Material Icons Extended, bundled TTF/variable fonts (`Be Vietnam Pro`, `Nunito`) | Compose BOM `2026.08.00`, `activity-compose` `1.10.1`, `core-ktx` `1.16.0` | `gradle/libs.versions.toml`, `app/src/main/res/font/`, `ui/theme/SleepColors.kt` |
| Architecture / Lifecycle | AndroidX Lifecycle Runtime KTX, Hilt Navigation Compose | `lifecycle-runtime-ktx` `2.9.0`, `hilt-navigation-compose` `1.3.0` | `gradle/libs.versions.toml`, `app/build.gradle.kts` |
| Dependency Injection | Dagger Hilt (KSP codegen) | `2.59.2` | `gradle/libs.versions.toml`, `app/build.gradle.kts` |
| Async / Concurrency | Kotlin Coroutines (`StateFlow`, `SharedFlow`, `Flow`, `@ApplicationScope`), Oboe RT callbacks, `AudioRecord` | `1.10.2` | `gradle/libs.versions.toml`, `app/src/main/java/org/opensleep/app/core/di/DatabaseModule.kt` |
| Persistence / Serialization | Room (SQLite v3, `exportSchema = true`), DataStore Preferences, `kotlinx-serialization-json` | Room `2.8.5`, DataStore `1.1.4`, Serialization `1.10.0` | `gradle/libs.versions.toml`, `app/build.gradle.kts` |
| Networking | `github` flavor only: `java.net.HttpURLConnection` (HTTPS + GitHub host allowlist + APK signer verification); `foss` has zero network code | JDK stdlib | `app/src/github/.../GitHubUpdateManager.kt`, `app/src/foss/.../UpdateModule.kt` |
| Background Work | Foreground Services (`microphone\|specialUse`, `mediaPlayback`), `AlarmManager`, `BroadcastReceiver`s, `PARTIAL_WAKE_LOCK` | Android Platform API | `app/src/main/AndroidManifest.xml`, `app/src/main/java/org/opensleep/app/service/` |
| Sensors / Audio / ML | `SensorManager` (`TYPE_ACCELEROMETER`), `AudioRecord` (16 kHz PCM16), Google Oboe, Google LiteRT (`yamnet.tflite`) | Oboe `1.11.0`, LiteRT `2.3.0` | `gradle/libs.versions.toml`, `app/build.gradle.kts`, `app/src/main/assets/` |
| Analytics / Crash | None (zero telemetry/crash/ad SDKs) | N/A | `app/build.gradle.kts` |
| Testing | JUnit 4, `kotlinx-coroutines-test`, `room-testing`, AndroidX Test (`ext:junit`, `runner`) | JUnit `4.13.2`, Coroutines Test `1.10.2`, Room Testing `2.8.5`, Ext JUnit `1.2.1`, Runner `1.6.2` | `gradle/libs.versions.toml`, `app/build.gradle.kts` |
| CI/CD | GitHub Actions (`android-ci.yml` on push/PR; `android-release.yml` on `v*` tag / manual dispatch) | `actions/checkout@v4`, `setup-java@v4` (Temurin 21), `setup-gradle@v4`, `action-gh-release@v2` | `.github/workflows/` |
| Signing / Release | R8 (`minifyEnabled`, `shrinkResources`), `proguard-rules.pro`, JKS keystore (`debug` uses standard debug keystore) | R8 / AGP `9.1.1` | `app/build.gradle.kts`, `app/proguard-rules.pro`, `keystore/` |

## 3. Repository Layout

```text
OpenSleep/
├── .github/workflows/
│   ├── android-ci.yml                      # Push/PR unit tests & lint (JDK 21)
│   └── android-release.yml                 # Unit tests + signed release APKs (foss + github)
├── docs/adr/0001-move-isdemo-flag-to-room.md
├── gradle/
│   ├── libs.versions.toml                  # Centralized version catalog (incl. litert & test deps)
│   ├── gradle-daemon-jvm.properties        # Daemon toolchainVersion=21
│   └── wrapper/gradle-wrapper.properties   # Gradle 9.6.0 wrapper
├── keystore/opensleep-release.jks          # Release keystore (gitignored via *.jks)
├── ARCHITECT.md, GLOSSARY.md, IDEA.md, PRIVACY.md, OpenSleep_Product_Roadmap.md, LICENSE (GPL-3.0)
└── app/
    ├── build.gradle.kts                    # Flavors (foss, github), NDK/CMake, signing, deps
    ├── proguard-rules.pro
    ├── schemas/.../AppDatabase/{1,2,3}.json
    └── src/
        ├── foss/java/org/opensleep/app/core/di/UpdateModule.kt     # NoOpUpdateChecker
        ├── github/                                                 # Manifest (INTERNET + FileProvider), GitHubUpdateManager
        ├── main/
        │   ├── AndroidManifest.xml         # Zero-internet base manifest (microphone|specialUse FGS)
        │   ├── assets/                     # yamnet.tflite, yamnet_class_map.csv
        │   ├── cpp/                        # CMakeLists.txt, sonar_engine.{h,cpp}, sonar_jni.cpp
        │   ├── res/                        # font/ (BeVietnamPro, Nunito[wght]), values/ (vi), values-en/ (en)
        │   └── java/org/opensleep/app/
        │       ├── OpenSleepApp.kt         # Eagerly injects SleepScheduleManager
        │       ├── core/di/                # DatabaseModule (+ @ApplicationScope, SleepRecordModule), TrackingModule
        │       ├── core/util/              # AppUpdateChecker, UpdateUrlPolicy, LocalBackupManager, SleepReportExporter, helpers
        │       ├── data/local/db/          # AppDatabase, RoomSleepRecordStore, SleepConverters, dao/ (3), entity/ (10)
        │       ├── data/repository/        # SleepRecordRepository, SleepRecordStore, UserPreferencesRepository
        │       ├── domain/                 # engine/ (SleepDebtEngine, SleepInsightsEngine), model/ (SleepDebtModels, RoadmapModels)
        │       ├── service/                # alarm/, audio/ (NightSoundClassifier), tracking/
        │       └── ui/
        │           ├── MainActivity.kt     # 3-tab host, contextual permissions
        │           ├── alarm/AlarmRingingActivity.kt
        │           ├── dashboard/          # TodayScreen, TodayViewModel, TodayNightOwlCards, NightstandAndCheckIn
        │           ├── history/            # HistoryDetailScreen, HistoryChartsAndMetrics, HistoryReportAndJournalTabs, ManualSleepEntryDialog, HistoryViewModel
        │           ├── settings/           # SettingsAndAlarmScreen, SettingsNightOwlSection, SettingsAlarmDialogs, SettingsViewModel
        │           └── theme/SleepColors.kt
        ├── test/java/org/opensleep/app/    # 11 JVM unit test files (38 tests)
        └── androidTest/java/org/opensleep/app/data/local/db/AppDatabaseMigrationTest.kt
```

## 4. Architecture

### Architectural Pattern & Strictness
OpenSleep is a single-module (`:app`) Android application built with **MVVM + Ports-and-Adapters ("Deep Modules")** and two distribution product flavors (`foss`, `github`):
- **Ports-and-Adapters (`service/*`, `data/repository`, `core/util`)**: Business orchestration and hardware/storage/update boundaries are decoupled behind narrow interfaces (`SleepRecordStore`, `UserPreferencesSource`, `SleepSensing`, `PassiveHardwarePort`, `SonarHardwarePort`, `TrackingClock`, `AlarmTriggerPort`, `AlarmClockPort`, `AlarmConfigStore`, `AppUpdateChecker`).
- **Layering Relaxation (`domain`, `ui`)**: `domain/engine/` and `domain/model/` still import Room `@Entity` types and DB enums from `data.local.db` directly for simplicity; `TodayViewModel` launches foreground `Service`s via `@ApplicationContext`.

### Layers & Responsibilities
- **`ui`**: Split Compose screens per package (`ui/dashboard/`, `ui/history/`, `ui/settings/`, `ui/alarm/`), `MainActivity` (contextual permissions only), and 3 `@HiltViewModel`s (`TodayViewModel`, `HistoryViewModel`, `SettingsViewModel`).
- **`domain`**: Pure-JVM stateless engines: `SleepDebtEngine` (14-day debt, missing-day confidence, capped repayment plan, Today's Energy Score) and `SleepInsightsEngine` (circular regularity, `restDaysBitmask` Social Jetlag, Chronotype quiz + 14d inference, Sleep Notes impact, 6 non-diagnostic warnings).
- **`data`**: `SleepRecordRepository` (circular wake mean, wake-date `referenceDateEpochDay`, listener list `addOnDebtRecalculatedListener`, reactive flows) + `UserPreferencesRepository` (DataStore) + Room DB (`AppDatabase` v3).
- **`service/*` & `cpp`**: `NightTrackingController`, `DefaultSleepSensing` (async offloaded TFLite YAMNet, Experimental opt-in Sonar), `NightTimeService` (`START_NOT_STICKY`, conditional `microphone|specialUse` FGS type), `SonarEngine` (mutex-guarded JNI + Oboe `AudioStreamErrorCallback`), `SleepScheduleManager`, `BedtimeReminderReceiver` (recurring wind-down + 15m snooze + caffeine cutoff), `AlarmRingingService`.
- **`core`**: Hilt modules (`@ApplicationScope`, `UpdateModule` per flavor) and utilities (`LocalBackupManager` v4, multi-page `SleepReportExporter`, `GitHubUpdateManager` with APK signing verification).

### Component Dependency Diagram

```mermaid
flowchart TD
    MainAct["MainActivity (Contextual Permissions)"] --> TodayVM["TodayViewModel"]
    MainAct --> HistoryVM["HistoryViewModel"]
    MainAct --> SettingsVM["SettingsViewModel"]
    RingAct["AlarmRingingActivity"] --> RingSvc["AlarmRingingService"]
    RingAct --> RingState["AlarmRingingState"]

    TodayVM --> RecordRepo["SleepRecordRepository"]
    TodayVM --> ScheduleMgr["SleepScheduleManager"]
    TodayVM --> TrackingCtrl["NightTrackingController"]
    TodayVM --> Sensing["SleepSensing (DefaultSleepSensing)"]
    TodayVM --> PrefsRepo["UserPreferencesRepository"]

    HistoryVM --> RecordRepo
    HistoryVM --> InsightsEng["SleepInsightsEngine"]
    HistoryVM --> ReportExp["SleepReportExporter"]
    HistoryVM --> PrefsRepo

    SettingsVM --> RecordRepo
    SettingsVM --> ScheduleMgr
    SettingsVM --> Sensing
    SettingsVM --> BackupMgr["LocalBackupManager"]
    SettingsVM --> UpdateChk["AppUpdateChecker (foss NoOp / github GitHubUpdateManager)"]
    SettingsVM --> PrefsRepo

    RecordRepo --> DebtEng["SleepDebtEngine"]
    RecordRepo --> RecordStore["SleepRecordStore -> RoomSleepRecordStore"]
    RoomStore["RoomSleepRecordStore"] --> AppDB["AppDatabase (Room v3)"]
    RecordStore -. "Room impl" .-> RoomStore

    ScheduleMgr --> AlarmClock["AlarmClockPort -> AndroidAlarmClockAdapter"]
    ScheduleMgr --> AlarmStore["AlarmConfigStore -> RoomAlarmConfigStore"]
    ScheduleMgr --> RecordRepo

    NightSvc["NightTimeService (FGS mic|specialUse)"] --> TrackingCtrl
    TrackingCtrl --> Sensing
    TrackingCtrl --> RecordRepo
    TrackingCtrl --> AlarmTrig["AlarmTriggerPort -> AndroidAlarmTriggerAdapter"]
    AlarmTrig --> RingSvc

    Sensing --> PassivePort["PassiveHardwarePort -> AndroidSensorAudioAdapter"]
    PassivePort --> YAMNet["NightSoundClassifier (LiteRT, async IO)"]
    Sensing --> SonarPort["SonarHardwarePort -> SonarJniAdapter"]
    SonarPort --> SonarBridge["SonarNativeBridge (JNI mutex)"]
    SonarBridge --> CppSonar["SonarEngine (C++ / Google Oboe + ErrorCB)"]

    AlarmRx["AlarmReceiver"] --> TrackingCtrl
    AlarmRx --> RingSvc
    AlarmRx --> ScheduleMgr
    RemindRx["BedtimeReminderReceiver (Wind-down / Caffeine)"] --> ScheduleMgr
    BootRx["BootReceiver"] --> ScheduleMgr
```

### Dependency Injection & State Management
- **DI Wiring**: `@HiltAndroidApp OpenSleepApp` eagerly injects `SleepScheduleManager` so debt recalculation listeners are registered at startup. `DatabaseModule` provides `@ApplicationScope CoroutineScope`, `AppDatabase` (with `MIGRATION_1_2` and `MIGRATION_2_3`), and DAOs. `UpdateModule` is implemented separately in `src/foss` (`NoOpUpdateChecker`) and `src/github` (`GitHubUpdateManager`).
- **State Management**: ViewModels expose reactive `StateFlow` pipelines (`combine` + `flatMapLatest` using Room reactive flows without suspend queries inside `combine`). Live tracking/alarm states live in `@Singleton` `MutableStateFlow`s (`NightTrackingController.state`, `AlarmRingingState.state`).

## 5. Key Data Flows

### Flow 1: Recording a Sleep Session, Staging & Smart Wake
**Trigger**: User taps Start Sleep or Power Nap on `TodayScreen` (contextual `RECORD_AUDIO` + `POST_NOTIFICATIONS` prompt; if mic denied, runs accelerometer-only Passive mode via `specialUse` FGS). **Components**: `TodayViewModel` -> `SleepScheduleManager` -> `NightTimeService` -> `NightTrackingController` -> `DefaultSleepSensing` (Passive+async YAMNet by default, or opt-in Experimental Sonar) -> `SleepRecordRepository` / `AlarmReceiver` -> `AlarmRingingService` -> `AlarmRingingActivity`. **Storage**: Batched writes to `sleep_epoch` and `sound_event`; finalized `SleepSessionEntity` (`referenceDateEpochDay` anchored to wake-up local date) + 14 `DailySleepDebtSnapshotEntity` rows. **User outcome**: OLED `NightstandTrackingOverlay`, Smart Wake or hard alarm, and optional morning check-in.

```mermaid
sequenceDiagram
    actor User
    participant UI as TodayScreen / MainActivity
    participant Sched as SleepScheduleManager
    participant Svc as NightTimeService (FGS)
    participant Ctrl as NightTrackingController
    participant Sense as DefaultSleepSensing
    participant Repo as SleepRecordRepository / Room
    participant Alarm as AlarmReceiver / RingingService

    User->>UI: Tap Start Sleep (contextual mic/notif prompt)
    opt Alarm Mode
        UI->>Sched: scheduleNightAlarm(wakeTime, smartWake)
        Sched->>Alarm: AlarmManager setAlarmClock + SmartWindow
    end
    UI->>Svc: startForegroundService(ACTION_START_TRACKING)
    Svc->>Ctrl: start(serviceScope, sessionType, wakeMode)
    Ctrl->>Sense: start() [Passive+async YAMNet, or Experimental Sonar]
    Ctrl->>Repo: insertInitialSession(isIncomplete = true)
    loop Every 30s Epoch
        Ctrl->>Sense: collectLatestEpochReading() + drainDetectedSoundEvents()
        Ctrl->>Ctrl: classifyRealtimeEpoch() -> AWAKE/LIGHT/DEEP/REM
        opt Buffer >= 10 epochs or >= 5 sounds
            Ctrl->>Repo: appendTrackingBatch(epochs, sounds)
        end
    end
    opt Smart Window Entered & elapsed >= 20m & LIGHT/AWAKE
        Alarm->>Ctrl: enterSmartWakeWindow(alarmId)
        Ctrl->>Alarm: cancelAlarm + triggerAlarm(SMART_ALARM)
    end
    Alarm->>User: AlarmRingingService + AlarmRingingActivity
    User->>Alarm: Dismiss / Wake Up
    Alarm->>Svc: ACTION_STOP_TRACKING
    Svc->>Ctrl: stopAndFinalize()
    Ctrl->>Sense: stop()
    Ctrl->>Repo: completeTrackedSession() (wake local date -> recalc 14d debt)
    Repo-->>UI: Updated StateFlow (Energy Score, Debt, Confidence, Check-in)
```

### Flow 2: Night-Owl Scheduling, Debt Recalculation & Recurring Reminders
**Trigger**: Session completion, manual/demo log, sleep-need change (on slider release), work-night toggle, or reminder firing. **Components**: `SleepRecordRepository.recalculateAfterSessionChange()` (circular wake mean + 21-day calibration + 14-day debt) -> `debtRecalculatedListeners` -> `SleepScheduleManager` (`syncBedtimeReminder`, `syncCaffeineCutoffReminder`). **Storage**: Upserts `UserSleepProfileEntity` and `DailySleepDebtSnapshotEntity`; schedules next-day wind-down (`30/45/60m`, snoozable 15m via `BedtimeReminderReceiver`) and caffeine cutoff via `AlarmManager`. **User outcome**: Updated Energy Score, Circadian Forecast bar, Work Night / Anchor Sleep / Strategic Nap / Capped Repayment cards.

### Flow 3: Period Insights, Dreams/Habits & Multi-Page CSV/PDF Export
**Trigger**: User opens History tabs (Nights, Reports, Dreams, Habits) or exports CSV/PDF. **Components**: `HistoryViewModel` (purely reactive Room + DataStore `combine`) -> `SleepInsightsEngine` -> `SleepReportExporter`. **Storage**: Reads real non-demo sessions; filters dreams by search query; computes `SleepNoteImpact` deltas; exports UTF-8 CSV or multi-page A4 `PdfDocument` (`try/finally` closed) via SAF. **User outcome**: Missing-day-aware debt bars, Social Jetlag (`restDaysBitmask`), 7d/30d/Custom reports, searchable Dream Journal, and habit analytics.

### Flow 4: v4 Encrypted JSON Backup & Flavor-Isolated Self-Update
**Trigger**: Export/Import Backup or Update Check (`github` flavor only; `autoCheckUpdatesEnabled` defaults `false`). **Components**: `SettingsViewModel` -> `LocalBackupManager` / `AppUpdateChecker`. **Storage**: `LocalBackupManager` writes/reads v4 JSON (`encodeDefaults = true`, including notes, cross-refs, alarms, and night-owl prefs, backward-compatible with v3) with optional PBKDF2-HMAC-SHA256 (120k, `clearPassword()` in `finally`) + AES-256-GCM. `GitHubUpdateManager` verifies HTTPS GitHub hosts AND installed APK signing certificate SHA-256 before launching `FileProvider` install intent.

## 6. Data Model & Persistence

### Room Database (`opensleep_local.db`, `AppDatabase`, `version = 3`, `exportSchema = true`)

| Entity Class | Role | Key Details |
|---|---|---|
| `UserSleepProfileEntity` | Sleep baseline profile | Stores baseline need, typical wake mean (circular), calibration progress |
| `DailySleepDebtSnapshotEntity` | Daily sleep debt ledger | 14-day rolling debt, target vs. actual sleep, `SleepDebtStatus` |
| `SleepSessionEntity` | Night / nap session record | Start/end timestamps, `referenceDateEpochDay` (wake local date), `wakeMode`, `isDemo` |
| `SleepEpochEntity` | 30s sleep stage epoch | Stage (`AWAKE`/`LIGHT`/`DEEP`/`REM`), motion/audio/sonar metrics |
| `SleepNoteEntity` | Pre-bed habit tag | 6 localized default tags (`strings.xml` / `values-en/strings.xml`) + custom tags |
| `SessionNoteCrossRef` | Session-to-note M:N join | Links sleep sessions with habit tags for habit impact analytics |
| `MoodEntryEntity` | Morning check-in entry | Energy/mood rating and timestamp for recovery insights |
| `DreamJournalEntity` | Dream note entry | Free-text dream logs searchable in History's Dreams tab |
| `SoundEventEntity` | Passive sound classification | Snore / cough / ambient classes from async LiteRT YAMNet inference |
| `AlarmConfigEntity` | Saved alarm definitions | Recurring weekday bitmask, Smart Wake flag, label, enabled state |

- **Migrations**: Both `MIGRATION_1_2` (`ALTER TABLE sleep_session ADD COLUMN wakeMode TEXT NOT NULL DEFAULT 'NATURAL_NO_ALARM'`) and `MIGRATION_2_3` (`ALTER TABLE sleep_session ADD COLUMN isDemo INTEGER NOT NULL DEFAULT 0`) are registered in `DatabaseModule` and covered by `AppDatabaseMigrationTest`.
- **DataStore (`opensleep_prefs`)**: Stores wake schedules, `rest_days_bitmask`, custom bedtime, wind-down lead minutes (`30–60`), caffeine cutoff toggle/hours, chronotype mode/quiz score, Anchor Sleep 4h start, Work Night toggle/end time, Experimental Sonar opt-in (`false` default), auto-update opt-in (`false` default), and dismissed warning epochs.
- **Data Residency**: 100% of sleep, audio, journal, and alarm data stays on device (`android:allowBackup="false"`). Merged `fossDebug` manifest declares zero `INTERNET` and zero `REQUEST_INSTALL_PACKAGES` (note `litert` transitively pulls `ACCESS_NETWORK_STATE` and `FOREGROUND_SERVICE_DATA_SYNC` from Play Core/WorkManager libraries, with zero `INTERNET` permission).

## 7. Features Inventory

| Feature | Status | Main files |
|---|---|---|
| 14-day Sleep Debt Engine, confidence & capped repayment plan | complete | `SleepDebtEngine.kt`, `SleepRecordRepository.kt`, `TodayNightOwlCards.kt` |
| Today's Energy Score & High-Debt Safety Warning | complete | `SleepDebtEngine.kt`, `SleepInsightsEngine.kt`, `TodayNightOwlCards.kt` |
| Chronotype (14-day inference + 5-question quiz) & Anchor Sleep (4h) | complete | `SleepInsightsEngine.kt`, `SleepScheduleManager.kt`, `SettingsNightOwlSection.kt` |
| Work Night Mode, Caffeine Cutoff & Light Guidance | complete | `SleepScheduleManager.kt`, `TodayScreen.kt`, `TodayNightOwlCards.kt` |
| Circadian Rhythm Forecast (24h visual bar) & Strategic Nap | complete | `TodayNightOwlCards.kt`, `SleepScheduleManager.kt` |
| Passive sleep tracking (accel + audio + async YAMNet) | complete | `NightTimeService.kt`, `NightTrackingController.kt`, `DefaultSleepSensing.kt`, `NightSoundClassifier.kt` |
| Experimental Ultrasonic Sonar 18.75 kHz (opt-in, mutex JNI, Oboe ErrorCB) | partial | `sonar_engine.{h,cpp}`, `sonar_jni.cpp`, `DefaultSleepSensing.kt` (`UNVERIFIED:` real-device accuracy; pauses YAMNet while active) |
| Smart Wake, Recurring Alarms CRUD & Recurring Wind-down (`+15m` snooze) | complete | `SleepScheduleManager.kt`, `BedtimeReminderReceiver.kt`, `SettingsAlarmDialogs.kt` |
| Sleep Quality, `restDaysBitmask` Social Jetlag & 7d/30d/Custom Reports | complete | `SleepInsightsEngine.kt`, `HistoryReportAndJournalTabs.kt` |
| Multi-page PDF & localized CSV Export | complete | `SleepReportExporter.kt` |
| Searchable Dream Journal & Sleep Notes Habit Impact Analytics | complete | `HistoryReportAndJournalTabs.kt`, `SleepInsightsEngine.kt` |
| Local JSON v4 Backup/Restore (AES-256-GCM + v3 compat) | complete | `LocalBackupManager.kt`, `RoomSleepRecordStore.kt` |
| Flavor-isolated GitHub Updater (with APK signer verification) | complete | `AppUpdateChecker.kt`, `GitHubUpdateManager.kt`, `foss/.../UpdateModule.kt` |
| Bundled Typography (`Be Vietnam Pro`, `Nunito`) & Full `vi`/`en` i18n | complete | `res/font/`, `res/values/strings.xml`, `res/values-en/strings.xml`, `SleepColors.kt` |

## 8. External Integrations & Permissions

- **External APIs**: In `github` flavor only, `GitHubUpdateManager` calls `api.github.com` and allowlisted GitHub release-asset HTTPS hosts, verifying APK signing certificate SHA-256 digests before install. `foss` flavor compiles `NoOpUpdateChecker` with zero network code.
- **On-Device ML & OS Services**: LiteRT `2.3.0` (`yamnet.tflite`), `AlarmManager`, `SensorManager`, `AudioRecord`, Google Oboe, `PowerManager`, `NotificationManager`, `RingtoneManager`, SAF, `PdfDocument`, `FileProvider` (`github` flavor only).
- **Declared Permissions** (all runtime permissions are requested contextually on user action):

| Permission | Scope | Purpose |
|---|---|---|
| `RECORD_AUDIO` | `main` (runtime) | Passive ambient RMS/YAMNet sound classification & opt-in Sonar; app still tracks via accelerometer if denied |
| `POST_NOTIFICATIONS` | `main` (runtime) | Persistent sleep tracking notification, wind-down & caffeine cutoff reminders |
| `FOREGROUND_SERVICE` / `_MICROPHONE` / `_SPECIAL_USE` | `main` | Keeps `NightTimeService` alive (`microphone` when permitted, `specialUse` `accelerometer_sleep_tracking` fallback) |
| `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | `main` | Keeps `AlarmRingingService` fade-in audio playing reliably |
| `WAKE_LOCK` & `VIBRATE` | `main` | Prevents sensor dropout during tracking and vibrates on alarm trigger |
| `USE_EXACT_ALARM` & `USE_FULL_SCREEN_INTENT` | `main` | Exact Smart Wake / hard alarm scheduling and full-screen lockscreen `AlarmRingingActivity` |
| `RECEIVE_BOOT_COMPLETED` | `main` | `BootReceiver` re-schedules alarms, wind-down & caffeine cutoff reminders after reboot |
| `INTERNET` | `github` only | Queries `api.github.com` and downloads verified release APK assets |
| `REQUEST_INSTALL_PACKAGES` | `github` only | Launches verified APK installer via `FileProvider` (`${applicationId}.fileprovider`) |

## 9. Build, Run, Test, Release

- **Build Variants**: `distribution` flavor dimension (`foss`, `github`) x `buildType` (`debug`, `release`). `debug` uses the standard debug keystore; `release` enables R8 minification (`minifyEnabled = true`) + resource shrinking (`shrinkResources = true`) and signs via `keystore.properties` or CI env vars.

| Target / Workflow | Gradle Command | Purpose |
|---|---|---|
| CI Verification (`.github/workflows/android-ci.yml`) | `./gradlew testFossDebugUnitTest testGithubDebugUnitTest lintFossDebug --no-daemon` | Runs push/PR unit tests & lint on Temurin JDK 21 |
| Release Gate (`.github/workflows/android-release.yml`) | `./gradlew testFossDebugUnitTest testGithubDebugUnitTest --no-daemon` | Blocks release builds if any unit test fails |
| Signed Release APKs (`.github/workflows/android-release.yml`) | `./gradlew assembleFossRelease assembleGithubRelease --no-daemon` | Produces `OpenSleep-foss-<tag>.apk` and `OpenSleep-github-<tag>.apk` (`v0.5.1` fallback) |
| Full Local Verification | `.\gradlew.bat testFossDebugUnitTest testGithubDebugUnitTest assembleFossDebug assembleGithubDebug compileFossDebugAndroidTestKotlin --no-daemon` | Compiles C++/Kotlin, both flavor APKs, `androidTest`, and runs JVM unit tests |

- **Test Coverage**:
  - **JVM Unit Tests (11 files, 38 `@Test` methods)**: `SleepDebtEngine`, `SleepInsightsEngine`, `NightOwlFeatures`, `SleepRecordRepository`, `SleepScheduleManager`, `NightTrackingController`, `DefaultSleepSensing`, `AlarmRingingState`, `LocalBackupManager` (v4 JSON + AES-256-GCM + v3 backward compat + wrong-password error), `SleepReportExporter`, and `UpdateUrlPolicy`.
  - **Instrumentation (`androidTest`, 1 file)**: `AppDatabaseMigrationTest` using Room `MigrationTestHelper` for `1 -> 3`, `2 -> 3`, and DAO queries (verified via `compileFossDebugAndroidTestKotlin`; device/emulator execution requires hardware).
- **CI/CD**: `.github/workflows/android-ci.yml` runs on `push`/`pull_request` (`main`, `master`) with Temurin JDK 21; `.github/workflows/android-release.yml` runs on `v*` tags or `workflow_dispatch`, verifies unit tests first, decodes the Base64 keystore from GitHub Secrets, and uploads renamed `foss` + `github` APKs via `softprops/action-gh-release@v2`.

## 10. Code Quality & Conventions

- **Package Alignment & Screen Decomposition**: UI screens reside in their matching feature packages (`ui/dashboard/`, `ui/history/`, `ui/settings/`, `ui/alarm/`), with large screens decomposed into focused components (`TodayNightOwlCards`, `NightstandAndCheckIn`, `HistoryChartsAndMetrics`, `HistoryReportAndJournalTabs`, `ManualSleepEntryDialog`, `SettingsNightOwlSection`, `SettingsAlarmDialogs`).
- **Localization & Typography**: Vietnamese (`res/values/strings.xml`) is the default locale with full English support (`res/values-en/strings.xml`) across UI, CSV/PDF reports, and default `SleepNoteEntity` names, styled with bundled `Be Vietnam Pro` and `Nunito` fonts (`SleepColors.kt`).
- **Concurrency & Threading**:
  - `DefaultSleepSensing` offloads LiteRT YAMNet inference onto `ioContext` via an `AtomicBoolean` guard so the `AudioRecord` reader loop is never blocked.
  - `DatabaseModule` provides `@ApplicationScope` for DB seeders and `NightTimeService.onDestroy()` cleanup; `HistoryViewModel` uses pure reactive Room `Flow` + DataStore `combine` instead of suspend queries inside `combine`.
- **Testability & Port Seams**: Pure-JVM engines (`SleepDebtEngine`, `SleepInsightsEngine`) and port-injected orchestrators (`SleepRecordStore`, `AlarmClockPort`, `SleepSensing`, `TrackingClock`) allow deterministic unit testing with fakes.
- **Error Handling & Diagnostics**: Explicit `android.util.Log` error reporting replaces silent `runCatching` blocks; `AssetFileDescriptor`, `PdfDocument`, and `PBEKeySpec` passwords are deterministically cleaned up (`use` / `try-finally`); JNI sonar lifecycle uses `std::mutex` and Oboe `AudioStreamErrorCallback`.
- **Conventions & Debt Hygiene**: Non-diagnostic wellness framing is consistent across domain insights, UI, and PDF/CSV exports; `TODO/FIXME` count in Kotlin/C++ source is **0**.

## 11. Weaknesses, Risks & Tech Debt

- **Transitive `litert` Manifest Entries**: `com.google.ai.edge.litert:litert:2.3.0` transitively merges `ACCESS_NETWORK_STATE`, `FOREGROUND_SERVICE_DATA_SYNC`, and Play Core asset-pack services into the merged manifest (even without `INTERNET` in `foss`).
- **Experimental Sonar Constraints**: Pausing YAMNet during Sonar mode remains by design; real-device Sonar accuracy and overnight battery drain across OEMs remain `UNVERIFIED` pending physical hardware testing.
- **Domain-to-Data Entity Imports**: `domain/engine` and `domain/model` still import Room `@Entity` classes directly.
- **WorkManager Unused**: `WorkManagerInitializer` appears transitively via `litert`/Play Core dependencies, though OpenSleep uses `AlarmManager` + Foreground Services directly.

## 12. Open Questions

1. **Physical Device Validation**: On target Android 14–16 OEM devices (Xiaomi, Samsung, Oppo), what is the overnight battery drain of Passive vs. Experimental Sonar mode, and does `AppDatabaseMigrationTest` pass on an Android emulator/device in CI?
2. **Transitive `litert` Play Core Removal**: Should `com.google.ai.edge.litert` Play Core asset-pack transitive dependencies be excluded or replaced with standalone TFLite if F-Droid reproducible-build scanners flag `com.google.android.play.core` metadata?
3. **Clinical / Ground-Truth Calibration**: Should Sleep Debt and Chronotype heuristics eventually be calibrated against wearable/Health Connect exports or remain standalone non-diagnostic wellness estimates?
