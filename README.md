# UK Commute Rail Tracker

Native Android app (Kotlin, Jetpack Compose, Material 3, `minSdk 34`, `targetSdk 36`) built for Google Pixel 10 to track the next 3 live UK rail departures between configurable Home and Work stations.

## Key Features
- **Live Rail Data (Rail Data Marketplace — Darwin LDBWS REST):** Fetches `GetDepBoardWithDetails` (`numRows=6`, filtered to top 3 valid upcoming trains excluding rail replacement buses and departed trains), displays NRCC disruption alerts (HTML-stripped), platform pills (`TBC` fallback), estimated destination arrival times, and delay/cancel reasons.
- **Auto-Direction via Proximity:** Uses `FusedLocationProviderClient` (`PRIORITY_BALANCED_POWER_ACCURACY`, fallback to `lastLocation`) and Haversine distance to automatically flip between Home (`KGL` — Kings Langley) and Work (`EUS` — London Euston), with cached direction in DataStore and one-tap Swap in both the app and widget.
- **Jetpack Glance Home Screen Widget:** Resizable 4×2 Material 3 widget with route header, compact 3-row train list, updated timestamp, tap-to-refresh, tap-to-swap, and optional 15-minute periodic WorkManager refresh.
- **Scheduled Delay/Cancellation Alerts:** Exact alarms via `AlarmManager.setExactAndAllowWhileIdle()` (rescheduled on `BOOT_COMPLETED`) launching expedited `WorkManager` checks that update the widget cache and notify **only** if at least one of the next 3 trains is cancelled or delayed past the configured threshold.
- **Full UK Station Dataset:** Bundled `assets/uk_stations.json` with 2,610 UK railway stations (CRS codes + coordinates) for instant searchable station selection.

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
