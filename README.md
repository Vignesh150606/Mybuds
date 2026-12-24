# Mybuds

A personal Android app that makes OnePlus Nord Buds 3 react to what the phone is doing,
starting with switching to transparency when audio or video pauses.

## Status

All planned features are built and pass their tests, but nothing has been confirmed on real Nord Buds 3 yet.

- **Pause to transparency:** switches when media pauses and goes back when it resumes
- **Choose apps:** ignore pauses from the apps you pick
- **Calls:** transparency during calls, then back
- **Low battery warning:** at 10, 20 or 30%
- **Quick settings tile:** turns pause to transparency on and off
- **Diagnostics:** connection, battery, mode codes, shareable log

## How the automation works

- Android tells the app when any media player starts or stops, and when a call is active. Neither needs a permission.
- Notification access is optional and used only for Choose apps, because Android won't name the playing app without it.
  The app doesn't read notifications.
- Pauses and calls are separate reasons to be in transparency. The buds go back only when none is left.
- A mode you pick yourself is left alone.
- The mode to go back to is saved, so putting the buds away while paused doesn't lose it.
- A background service holds the connection. It starts when the buds connect and stops when they go away.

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
