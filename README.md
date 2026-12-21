# LivePixel — Android Video/GIF & Interactive Pixel Live Wallpaper

Native Kotlin + Jetpack Compose + OpenGL ES 3.0 Android Live Wallpaper studio (`com.livepixel.app`, `minSdk 26`, `targetSdk 35`) integrated with [`pixelfx`](../pixelfx).

## Features
- **Video, GIF & `pixelfx` Live Wallpapers:** Hardware-accelerated MP4/WebM playback via Media3 ExoPlayer (`samplerExternalOES`), animated GIF streaming, and bundled `pixelfx` looping sprite sheets with crop/pan zoom, video loop trim, playback speed, mute, dim, and vignette controls.
- **`pixelfx` Ambient Overlays:** Layer razor-sharp (`GL_NEAREST`) pixel weather (`fireflies`, `snow`, `rain`, `cherry-blossoms`) over any video or GIF.
- **Clickable Pixel Icons:** Drag-and-drop animated `pixelfx` icons, auto-pixelated installed app icons, or custom PNG sprites anywhere on your wallpaper. Tapping plays a `pixelfx` burst effect and launches any installed app or quick action (Camera, Flashlight, Media Play/Pause).
- **Home Screen + Opt-In Lock-Screen Mode:** Native touch launching on the Home Screen, plus an opt-in `LockScreenActivity` (`setShowWhenLocked` + `requestDismissKeyguard`) with an optional toggleable minimal pixel time readout.
- **Portable `.livepixel` Bundles:** Export and share any scene (media + custom sprites + icon bindings) as a single `.livepixel` zip file.

## Customizing Bundled `pixelfx` Assets
1. Preview all 244 effects in the sibling `pixelfx` gallery:
   ```powershell
   cd ..\pixelfx
   node tools\serve.mjs
   ```
   Or list available effect IDs from this project:
   ```powershell
   node tools\export-livepixel-pack.mjs --list weather
   ```
2. Edit `tools/pack-manifest.json` with your exact chosen effect IDs, palettes, and FPS.
3. Re-run the export bridge to regenerate `app/src/main/assets/pixelfx/`:
   ```powershell
   node tools\export-livepixel-pack.mjs
   ```

## Local Build & Sideloading (Android Studio + PowerShell CLI)

### Option A Setup (JDK 21 + AGP 8.7.3 + Gradle 8.11.1)
Android Studio 2026.2.3 bundles JDK 25, while this project uses stable **Gradle 8.11.1 + AGP 8.7.3** (which requires **JDK 21**).

#### 1. PowerShell CLI One-Command Setup & Build
Run once from the project root directory:
```powershell
.\tools\setup-cli.ps1
```
This script:
- Adds `%LOCALAPPDATA%\Android\Sdk\platform-tools` (`adb`) and `ANDROID_HOME` to your User `PATH`.
- Locates JDK 21 (or installs Eclipse Temurin 21 LTS via `winget`).
- Generates the Gradle 8.11.1 wrapper (`gradlew.bat` + `gradle/wrapper/gradle-wrapper.jar`).
- Runs `.\gradlew.bat testDebugUnitTest assembleDebug` and checks `adb devices`.

After setup (open a fresh PowerShell window so the updated `PATH` loads), build and sideload anytime with:
```powershell
.\gradlew.bat assembleDebug
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

#### 2. Android Studio UI Workflow
1. Open this project folder in Android Studio.
2. Go to **Settings → Build, Execution, Deployment → Build Tools → Gradle → Gradle JDK** and select **JDK 21** (either the Temurin 21 installed above or click **Download JDK → 21**).
3. Let Gradle sync (Android Studio automatically downloads Android API 35 if not installed yet).
4. Connect your Android phone with **USB Debugging** enabled and click **Run ▶**.
