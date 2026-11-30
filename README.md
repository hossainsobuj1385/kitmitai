# KitMit AI

Personal Multi-AI Assistant for Android (Kotlin + Jetpack Compose + Material 3).

## Build Requirements (GitHub Clone / Android Studio)
- **JDK**: Java 21 (Temurin / JetBrains Runtime 21)
- **Gradle**: `9.3.1` (included via `./gradlew`)
- **Android Gradle Plugin**: `9.1.1` (use **Android Studio Panda / Canary / 2025+** or CLI with `./gradlew`)
- **Compile / Target SDK**: `36` (`minSdk 24`)

## Quick Build (After Cloning / Downloading from GitHub)
1. Ensure **JDK 21** is selected (`JAVA_HOME` or Android Studio -> *Settings -> Build, Execution, Deployment -> Build Tools -> Gradle -> Gradle JDK -> 21*).
2. Build & test immediately (no manual `.env` or `debug.keystore` setup needed — `debug.keystore` is automatically restored from `debug.keystore.base64` on first Gradle sync/build):
   ```bash
   ./gradlew :app:testDebugUnitTest :app:assembleDebug
   ```
3. **Release APK signing** (optional):
   Set `KEYSTORE_PATH`, `STORE_PASSWORD`, and `KEY_PASSWORD` environment variables (with key alias `upload`) before running `./gradlew :app:assembleRelease`.
