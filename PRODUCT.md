# Product

<!-- impeccable:product-schema 1 -->

## Platform

android

## Stack
Native Kotlin with Jetpack Compose. Chosen over Flutter because nearly all the work is background and Bluetooth code.

## Users
One person, on their own OnePlus/Oppo/Realme phone running Android 15 or newer, with OnePlus Nord Buds 3.
They open the app mainly to set up automations, then leave it to run.

## Product Purpose
Make the buds react to what the phone is doing. First rule: when audio or video pauses, switch to transparency.

## Capabilities and Constraints
- Automations: pause, calls, mode on connect, safe starting volume, speaker guard, sound for each app, low battery warning, time left, wake me at my stop, quick settings tile.
- Settings on the buds: noise mode, equaliser, bass, game mode, touch controls, dual connection, find my buds.
- The buds are drawn in the colour the user picks: gray, white or blue.
- The find sound is loud. It always asks first and always stops by itself.
- Names and addresses of other devices the buds know are never logged.
- Notification access is optional and only for telling apps apart. Notifications are never read.
- Android has no public way to change earbud modes. The app uses the buds' own unofficial protocol.
- Mode codes confirmed by ear on the Nord Buds 3: ANC 01, off 02, transparency 04. Other models differ.

## Product Principles
- Show a mode as active only after the buds confirm it.
- Don't show controls for features that don't work yet.
- When something fails, say how far it got and what to try next.
