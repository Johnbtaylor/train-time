# UK Commute Rail Tracker

Native Android app (Kotlin, Jetpack Compose, Material 3, `minSdk 34`, `targetSdk 36`) built for Google Pixel 10 to track the next 3 live UK rail departures between configurable Home and Work stations.

## Key Features
- **Live Rail Data (Rail Data Marketplace — Darwin LDBWS REST):** Fetches `GetDepBoardWithDetails` (`numRows=6`, filtered to top 3 valid upcoming trains excluding rail replacement buses and departed trains), displays NRCC disruption alerts (HTML-stripped), platform pills (`TBC` fallback), estimated destination arrival times, and delay/cancel reasons.
- **Auto-Direction via Proximity:** Uses `FusedLocationProviderClient` (`PRIORITY_BALANCED_POWER_ACCURACY`, fallback to `lastLocation`) and Haversine distance to automatically flip between Home (`KGL` — Kings Langley) and Work (`EUS` — London Euston), with cached direction in DataStore and one-tap Swap in both the app and widget.
- **Jetpack Glance Home Screen Widget:** Resizable 4×2 Material 3 widget with route header, compact 3-row train list, updated timestamp, tap-to-refresh, tap-to-swap, and optional 15-minute periodic WorkManager refresh.
- **Scheduled Delay/Cancellation Alerts:** Exact alarms via `AlarmManager.setExactAndAllowWhileIdle()` (rescheduled on `BOOT_COMPLETED`) launching expedited `WorkManager` checks. Each check notifies **only** if at least one of the next 3 trains is cancelled or delayed past that schedule's threshold, and updates the shared widget cache **only** when the schedule's route matches the user's active route (reclassified using the user's default delay threshold).
- **Full UK Station Dataset:** Bundled `assets/uk_stations.json` with 2,610 UK railway stations (CRS codes + coordinates) for instant searchable station selection.

## Architecture Notes
- **Single Route Source of Truth:** `RouteResolver.routeFor` maps `UserPreferences` (and optional live GPS direction or schedule override) into an `ActiveRoute`. Both the app screen and the Glance widget gate rendering on `RouteResolver.matchesRoute`, showing an updating state instead of displaying trains from another route. Auto-mode swaps expire after 60 minutes (backed by an in-app expiry tick and a delayed refresh worker) and clear automatically when the GPS base direction changes.
- **Race-Safe Refresh & Commit Gate:** Network fetches run without holding locks and support coroutine cancellation. Before writing to DataStore, `CommuteRepository` serializes under `commitMutex` and validates via `CommitGate.shouldCommit` against the last committed *success* sequence (`lastCommittedSuccessSequence`), preventing stale or mismatched-route writes while still letting an older same-route success clear a newer transient error.
- **Secret Storage & Privacy:** Custom API keys are encrypted with Android Keystore AES-256-GCM (`AndroidKeystoreKeyCipher` / `ApiKeyCodec`, cached in memory by `CachingApiKeyDecoder`) with no plaintext fallback. Cloud backup and device-to-device transfer are excluded via `res/xml/data_extraction_rules.xml`, and `BuildConfig.RDM_API_KEY` is always empty in release builds. Location uses `ACCESS_COARSE_LOCATION` only (background location is optional).
- **Scheduled Check Flow & Lateness Guard:** `AlarmScheduler` arms per-schedule `PendingIntent`s keyed by `railtracker://schedule/<id>` data URIs; `ScheduleAlarmReceiver` records the intended trigger time and enqueues an expedited `ScheduledCheckWorker`. `ScheduleLateness.evaluate` runs checks within 30 minutes of their intended time, posts a quiet missed-check status notice (`commute_check_status` channel) if a check arrives 30 minutes to 3 hours late (or exhausts retries), and skips silently beyond 3 hours. A subsequent successful check clears any prior failed-check notice for that schedule.

## Setup & Build

1. Obtain a consumer key for **Live Departure Boards (LDBWS)** from [Rail Data Marketplace](https://raildata.org.uk/).
2. For **debug builds only**, you may optionally set `RDM_API_KEY=<your_key>` in `local.properties` (see `local.properties.example`). **Release builds** never embed a build-time key — enter your key in the app's **Settings** screen (stored encrypted via Android Keystore in DataStore).
3. Run unit tests and build the debug APK:
   ```bash
   ./gradlew testDebugUnitTest assembleDebug
   ```
4. Install on a connected Pixel 10:
   ```bash
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```

*Powered by National Rail Enquiries*
