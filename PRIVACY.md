# OpenSleep Privacy Policy

**Local-First, Zero-Telemetry Privacy (with `foss` Zero-Internet & `github` Opt-in Updater Flavors)**

OpenSleep is open-source (GPL-3.0) and built to keep 100% of your sleep, audio, and health-related data on your own device:

1. **Distribution Flavors & Network Permissions**:
   - **`foss` flavor (Zero-Internet / F-Droid compatible)**: Does **NOT** declare `android.permission.INTERNET` or `android.permission.REQUEST_INSTALL_PACKAGES` in its merged `AndroidManifest.xml`. The OS blocks all network access at the kernel level.
   - **`github` flavor (Self-Updater)**: Declares `INTERNET` and `REQUEST_INSTALL_PACKAGES` solely for `GitHubUpdateManager` to check `https://api.github.com/repos/WaterKansuza/OpenSleep/releases/latest` (opt-in by default: `autoCheckUpdatesEnabled = false`), download `.apk` files over HTTPS from allowlisted GitHub hosts, and verify the APK signing certificate against the installed app before prompting installation.
2. **Zero Analytics, Ads, Accounts, or Cloud Sync**: No Firebase, Google Analytics, Crashlytics, AdMob, or login servers exist in any flavor.
3. **In-Memory Audio & Sonar Processing**:
   - Passive audio energy, YAMNet sound classification, and experimental 18.75 kHz ultrasonic sonar DSP run entirely in RAM buffers and are discarded immediately (`SoundEventEntity.localAudioPath` is not written).
4. **User-Owned Local Backups & Reports**:
   - All history resides in `opensleep_local.db` and `opensleep_prefs` (`android:allowBackup="false"`).
   - Users can export/import JSON v4 backups (optionally encrypted with PBKDF2-HMAC-SHA256 + AES-256-GCM) and offline CSV/PDF reports via Storage Access Framework (SAF).
5. **Non-Diagnostic Disclaimer**:
   - All sleep debt, sleep stage, chronotype, energy score, and warning metrics are non-diagnostic personal wellness heuristics, not medical diagnoses.
