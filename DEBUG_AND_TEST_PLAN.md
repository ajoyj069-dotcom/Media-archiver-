# Media Archiver — Debug & Test Plan

## 1. Run Unit & Turbine Flow Tests
```bash
./gradlew :app:testDebugUnitTest
```
Includes:
- `MediaClassifierTest` (JUnit 5 parameterized URL/MIME/extension, `ACTION_SEND` extraction, safe filename sanitization, and Zip Slip traversal rejection)
- `ArchiveImportAdapterTest` (JUnit 5 JSON manifest parsing and synthetic in-memory ZIP stream parsing)
- `BulkQueueRepositoryTest` (JUnit 5 + **Turbine** Flow tests for `QUEUED -> DOWNLOADING -> FAILED -> Retry -> QUEUED -> COMPLETED`, pause/cancel, deduplication, and Library deletion)
- `ExampleRobolectricTest` (runs via JUnit Vintage Engine alongside JUnit 5)

## 2. Simulate Process Death During Bulk Downloads (`adb`)
Replace `<PKG>` with `com.aistudio.mediaarchiver.kvnxtr`:

```bash
# 1. Start a bulk download in the app, then send it to background
adb shell input keyevent KEYCODE_HOME

# 2. Verify active WorkManager jobs & foreground service status
adb shell dumpsys jobscheduler | grep -A 15 "com.aistudio.mediaarchiver.kvnxtr"
adb shell dumpsys activity services com.aistudio.mediaarchiver.kvnxtr

# 3. Kill the app process (preserves WorkManager queue & Room DB unlike force-stop)
adb shell am kill com.aistudio.mediaarchiver.kvnxtr

# 4. Relaunch the app and verify Queue resumes cleanly from Room + WorkManager
adb shell am start -n com.aistudio.mediaarchiver.kvnxtr/com.example.mediaarchiver.MainActivity

# 5. Simulate an incoming ACTION_SEND share intent with a direct authorized URL
adb shell am start -a android.intent.action.SEND -t text/plain \
  --es android.intent.extra.TEXT "https://example.org/sample.jpg" \
  com.aistudio.mediaarchiver.kvnxtr
```

## 3. Verify Scoped Storage `IS_PENDING` Cleanup
Confirm no stuck `is_pending=1` rows remain after interrupting/cancelling a download:
```bash
adb shell content query --uri content://media/external/images/media \
  --projection _id:_display_name:relative_path:is_pending \
  --where "is_pending=1"

adb shell content query --uri content://media/external/video/media \
  --projection _id:_display_name:relative_path:is_pending \
  --where "is_pending=1"
```

## 4. Logcat, LeakCanary & Network Inspector Checks
```bash
# Watch worker retries, foreground skips, and LeakCanary startup
adb logcat -s MediaDownloadWorker LeakCanary WM-WorkerWrapper
```
- **LeakCanary** initializes automatically in `debug` builds (`LeakCanary is running and ready to detect leaks`).
- **Android Studio Network Inspector**: confirm OkHttp HEAD probes and 16 KB streamed GET calls only target authorized user-provided links and close cleanly on cancel.

## 5. API & Version Notes
- Uses **Hilt 2.61**, **androidx.hilt 1.4.0**, **WorkManager 2.12.0**, **Room 2.7.0**, **Kotlin 2.4.21**, **kotlinx-serialization-json 1.13.0**, **Turbine 1.2.1**, and **LeakCanary 2.14** to align with **AGP 9.1.1** built-in Kotlin support (`org.jetbrains.kotlin.android` is intentionally omitted).
- `namespace` remains `com.example` (so `R` resolves via `com.example.R`), while all app classes live under `com.example.mediaarchiver` and `applicationId` is `com.aistudio.mediaarchiver.kvnxtr`.
- `minSdk` is `26` (matching the requested minimum and WorkManager 2.12.0 requirements).
