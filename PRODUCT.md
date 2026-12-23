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
- Phase 1: connect to the buds and find which codes switch their modes on this model.
- Phase 2: pause and resume automation. Phase 3: quick tile, per-app rules, call mode, low battery alert.
- Android has no public way to change earbud modes. The app uses the buds' own unofficial protocol.
- Undecided: the mode codes for the Nord Buds 3. Published sources for other models disagree on ANC and off.

## Product Principles
- Show a mode as active only after the buds confirm it.
- Don't show controls for features that don't work yet.
- When something fails, say how far it got and what to try next.
