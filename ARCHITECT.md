# OpenSleep Architecture Overview

OpenSleep (`org.opensleep.app` / `io.github.waterkansuza.opensleep`, GPL-3.0) is a local-first Android native application built with Kotlin, Jetpack Compose (Material 3), Hilt DI, Room (SQLite, schema v3), DataStore Preferences, C++17 NDK + Google Oboe (I/Q demodulation + Goertzel SNR + Biquad filtering — not KissFFT), and LiteRT (`yamnet.tflite`).

## Distribution Flavors
- **`foss`**: Zero-Internet build (`NoOpUpdateChecker`), no `INTERNET` or `REQUEST_INSTALL_PACKAGES`.
- **`github`**: Includes `GitHubUpdateManager` with HTTPS GitHub host allowlist and APK signing-certificate verification.

## Current Package Structure
```text
app/src/
├── main/
│   ├── AndroidManifest.xml
│   ├── assets/ (yamnet.tflite, yamnet_class_map.csv)
│   ├── cpp/ (CMakeLists.txt, sonar_engine.{h,cpp}, sonar_jni.cpp)
│   └── java/org/opensleep/app/
│       ├── OpenSleepApp.kt
│       ├── core/ (di/, util/{AppUpdateChecker,UpdateUrlPolicy,LocalBackupManager,SleepReportExporter,AlarmPermissionHelper,BatteryOptimizationHelper})
│       ├── data/ (local/db/{AppDatabase,RoomSleepRecordStore,SleepConverters,dao/,entity/}, repository/{SleepRecordRepository,SleepRecordStore,UserPreferencesRepository})
│       ├── domain/ (engine/{SleepDebtEngine,SleepInsightsEngine}, model/{SleepDebtModels,RoadmapModels})
│       ├── service/ (alarm/{SleepScheduleManager,AlarmRingingService,AlarmReceiver,BedtimeReminderReceiver,BootReceiver}, audio/{NightSoundClassifier}, tracking/{NightTimeService,NightTrackingController,DefaultSleepSensing,SonarNativeBridge})
│       └── ui/ (MainActivity, alarm/, dashboard/, history/, settings/, theme/)
├── foss/java/org/opensleep/app/core/di/UpdateModule.kt
├── github/ (AndroidManifest.xml, res/xml/file_paths.xml, java/.../{GitHubUpdateManager,UpdateModule})
├── test/ (JVM unit tests using port fakes)
└── androidTest/ (Room migration 1->3 & 2->3 + DAO tests)
```
