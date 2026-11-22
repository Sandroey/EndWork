# Vendored third-party code

Parts of this package are copied and adapted from:

## AndroidLiquidGlass / Backdrop

- Source: https://github.com/Kyant0/AndroidLiquidGlass (tag 1.0.6)
- Author: Kyant0 and contributors
- License: Apache License 2.0 (see the repository LICENSE)
- Vendored packages:
  - `com.kyant.backdrop` — backdrop recording, blur / lens / vibrancy effects,
    highlight and shadow modifiers
  - `com.kyant.backdrop.catalog.components` — LiquidBottomTabs / LiquidBottomTab
  - `com.kyant.backdrop.catalog.utils` — DampedDragAnimation, InteractiveHighlight,
    DragGestureInspector

## skill-liquid-glass

- Source: https://github.com/JUEMING-006/skill-liquid-glass
- License: Apache License 2.0
- Used as integration reference (navigation bar template, effect parameters).

## Local changes

- Removed the Kotlin context receiver in `LayerRecorder.kt` so the code builds
  with the project's Kotlin version.
- Replaced `com.kyant.shapes.Capsule` with `RoundedCornerShape(percent = 50)`.
- Removed the IntelliJ `@Language` annotations.
- Reworked `LiquidBottomTabs` into three layers (container glass, indicator glass,
  content) and moved the horizontal drag gesture onto the content row.
