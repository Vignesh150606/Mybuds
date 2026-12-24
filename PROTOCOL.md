# What the Nord Buds 3 support

Facts for building features. Sources: the replies of real Nord Buds 3 (Diagnostics > Check features) and a
static reading of HeyMelody 17.8.0. No HeyMelody code is used here.

"Read" means the buds answered. "Changed" means a change was also tried and confirmed.

| Feature | Read with | Change with | Status on these buds |
|---|---|---|---|
| Modes for touch and hold | `010C`: `02 01` | `0404`: `02 01 modes` | Changed. Mode codes added together. HeyMelody uses `02 03` and `02 04` for one bud, not tried |
| Noise mode | `010C`: `01 01` | `0404`: `01 01 mode` | Changed. ANC `01`, off `02`, transparency `04` |
| Battery | `0106` | | Read |
| Bud status | `0109` | | Read. Meaning of "in ear" not checked, see below |
| On/off settings | `010D`: count, then IDs | `0403`: `ID, 0 or 1` | Changed: `06`, `0D`, `11` and `1D` |
| Equaliser preset | `010F` | `0406`: `preset` | Changed. `03` Balanced, `04` Serenade, `05` Bass |
| Custom equaliser | `0122` | `0418`: see below | Changed. 6 bands from 62 Hz to 16 kHz, -6 to +6 dB |
| Bass level | `0124` | `041B`: `lowest, highest, level` | Changed. -10 to 10. Each equaliser has its own |
| Devices the buds know | `0112` | | Read. Names and addresses, so never logged |
| Touch controls | `0108`: `03 02 03 01` | `0401`: count, then 4 bytes each | Changed |
| Find my buds (sound) | | `0400`: `1` on, `0` off | Changed. Loud |

## On/off settings the buds reported

| ID | Setting | Now |
|---|---|---|
| `06` | Game mode (low delay) | Off |
| `09` | Voice enhancement | Off |
| `0B` | Hearing enhancement | Off |
| `0C` | Personalised noise cancelling | Off |
| `0D` | Tap to take a photo | On |
| `11` | Dual connection | On |
| `18` | High quality audio | Off |
| `1B` | Spatial audio | Off |
| `1D` | Bass boost | On |

Names come from HeyMelody's settings for all models, so a listed setting may still do nothing on these buds.

## Touch controls

Each entry is `bud, button, gesture, action`. Left is `01`, right is `02`. The names match HeyMelody's page for these buds.

| Gesture | Left | Right |
|---|---|---|
| `01` single tap | `01` play or pause | `01` play or pause |
| `02` double tap | `06` next | `06` next |
| `03` triple tap | `05` previous | `05` previous |
| `04` touch and hold | `08` noise mode | `08` noise mode |
| `06` hold until three beeps | `0B` volume up | `0C` volume down |

Other actions: `00` nothing, `03` voice assistant and `11` game mode.
During a call, HeyMelody lists tapping twice as answer or end and the long hold as decline. These aren't in the reply above.
HeyMelody offers nothing or play/pause for a single tap, everything but play/pause for three taps, and nothing or volume for the long hold.

## Lists

- **Custom equalisers** (`0122`): status, count, then for each `in use, lowest, highest, id, name length, name, band count`
  and `frequency (2 bytes, low first), dB` for each band.
- **Changing one** (`0418`): an action, then the same fields without "in use". `1` adds, `2` changes and switches to it, `3` deletes.
- **Known devices** (`0112`): status, count, then for each `address (6 bytes), length of the rest, state, flags, name length, name`.
  The buds send the same list on their own, with `06` in place of the status, when a device comes or goes.
  State `2` is connected. Flag bit 1 marks the phone that is asking.

## Bud status

One byte for each part. Bit 1 set: out of the case. Bit 2 set: in the ear. Bit 4 set: lid open.
The wear detection setting (`04`) was not in the buds' reply, so they may not be able to tell when they are in an ear.

## Feature list

The reply to `0100` has one bit per feature, lowest bit first. These buds answer `FF 25 52 EA 45 14`.
