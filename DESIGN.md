# Design

Mybuds shows the user's own pair of buds, and the sound around them.

## The stage
- Left and right are always drawn facing each other over the case, on every page that is about both.
- The lines behind them are the sound around you. They pass straight through in transparency, go flat near the buds
  with ANC, and get weaker when noise modes are off. The ground changes colour with the mode.
- The lines move when a page opens or the mode changes, then rest. Nothing keeps drawing in the background.
- A mode is shown only after the buds report it.
- The drawings are made in code (`ui/BudArt.kt`), always in Harmonic Gray. No product photos or logos.

## Logo
- Both buds coming out of the open case, white on black, softly shaded (`drawable/ic_launcher_foreground.xml`).
- A flat version for themed icons (`drawable/ic_launcher_monochrome.xml`).

## What goes where
- Buds: how they are now, and tools you start yourself.
- Automations: only what happens by itself, in the order it happens: connect, listen, run low, disconnect.
  One with more than one setting of its own gets a page, opened from its row. The row's switch still works on its own.
- Settings: what is set up once and left alone.
- Sound and Touch: settings kept on the buds.

## Colour
- Deep blue ink `#1B4B66` for actions and what is chosen. Cool neutrals for everything else.
- Grounds: ANC `#B1CADA`, off `#D3D9DC`, transparency `#C4E6EC`, each with a dark version.
- Blue is left and red is right, as on hi-fi leads. These two are used for nothing else.
- Every Material colour role is set in `ui/Theme.kt`. Otherwise Material's own purple shows in sheets and dialogs.

## Type
The phone's own typeface. Weight and size do the work.

## Parts
- Four tabs: Buds, Automations, Sound, Touch. Other pages open from a tab or from Settings, and Back returns one step.
- Rows that belong together share one block (`Group`). Short choices use `PillSelector`, longer lists a bottom sheet.
- Dialogs only for deleting, naming, picking hold modes, and before the loud find sound.
- Icons: 24 dp, 2 dp round strokes.

## Home screen widget
- The stage made small: left and right facing each other, on the ground colour of the mode, with the mode buttons below.
- Android draws it from `res/layout/widget_buds.xml`. Its colours repeat `ui/Theme.kt` in `values` and `values-night`.
- `drawable-nodpi/widget_preview.png` is what the widget picker shows. `QuickTest` renders the widget to `build/screens/`.

## Motion
- Tabs fade through. Pages opened from a tab slide in.
- The buds rise when they connect, turn over when the side changes, and play a gesture on the bud it is made on.
- Everything follows Android's Remove animations setting.
