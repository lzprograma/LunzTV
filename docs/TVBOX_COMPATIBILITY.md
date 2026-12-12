# LunzTV TV Box Edition

This branch keeps the existing LunzTV application and its features while improving install and input compatibility for Android TV boxes.

## Compatibility target

- Minimum Android version: Android 7.0 (API 24).
- TV launcher: `CATEGORY_LEANBACK_LAUNCHER`.
- Touchscreen is optional; D-pad and fake-touch hardware declarations are optional.
- TV banner is declared on the application and the main activity.
- TV mode detection recognizes devices that omit the usual Leanback/Television feature flags when they expose neither touchscreen nor fake-touch input.
- ABI variants cover `armeabi-v7a`, `arm64-v8a`, `x86`, and `x86_64`; the universal APK packages the native libraries supplied by its dependencies.

API 24 is the lowest safe baseline for the current dependency graph: SmoothMotion UI declares API 24, while Room 2.8.x declares API 23. Do not lower this value without replacing or downgrading the dependency that requires API 24 and re-running the compatibility tests.

## Build

```bash
./gradlew testDebugUnitTest assembleDebug
```

Universal debug APK output:

```
app/build/outputs/apk/debug/app-universal-debug.apk
```

The GitHub Actions build additionally checks APK signature, ZIP alignment, minimum SDK metadata and TV manifest declarations before uploading the universal artifact.

## Device diagnostics

Before installation, check the box's Android API and CPU ABI:

```bash
adb shell getprop ro.build.version.sdk
adb shell getprop ro.product.cpu.abilist
adb install -r app-universal-debug.apk
```

Interpretation:
- API below 23: the device is older than this branch's supported baseline.
- API 23 or newer plus an installation parse error: capture the exact installer message and `adb install` output; do not infer a cause from the generic UI dialog.
- A device reporting an ABI outside the packaged list requires a device-specific build.

A successful CI build verifies packaging and static manifest properties. It does not replace installation and playback tests on the physical TV box.
