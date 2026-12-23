# Mybuds

A personal Android app that makes OnePlus Nord Buds 3 react to what the phone is doing,
starting with switching to transparency when audio or video pauses.

## Status

Phase 1 is a test app. It connects to the buds and finds which codes switch their modes.
It has not been confirmed on real Nord Buds 3 yet.

1. **Test app:** connection, battery, mode codes, shareable log
2. **Automation:** pause to transparency, resume to the previous mode
3. **Extras:** quick settings tile, per-app rules, call mode, low battery alert

## Build

Needs JDK 21 and an Android SDK with platform 37. Set `sdk.dir` in `local.properties`.

    ./gradlew :app:assembleDebug
    ./gradlew :app:testDebugUnitTest

The APK is written to `app/build/outputs/apk/debug/`. The tests also render each screen to `app/build/screens/`.
Requires Android 13 or newer.

## How it talks to the buds

Android has no public way to change earbud modes, so the app uses the buds' own unofficial protocol.
The message format was worked out from public notes on related OnePlus, Oppo and Realme models:

- [Cracking OPOv1](https://aasheesh.vercel.app/blog/oneplus-buds) (Nord Buds 3 Pro)
- [Gadgetbridge](https://codeberg.org/Freeyourgadget/Gadgetbridge) (Oppo and Realme)

No code from either project is used.
