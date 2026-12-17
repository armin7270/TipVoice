# Design

This document belongs to [TipVoice](https://github.com/PouryaFA81/TipVoice).

TipVoice shares its design language with the author's other app, Scrollback: calm neutral
surfaces, an aqua accent from the droplet icon, glass chrome, large radii, springy motion and
crisp haptics. Unlike Scrollback it is **not** forced black: it has a light and a dark palette that
follow the system setting.

## Tokens (`ui/theme/Tokens.kt`)

| Token | Dark | Light |
| --- | --- | --- |
| background | `#0F0F11` | `#F6F6F7` |
| surface / surfaceHigh | `#17171A` / `#212125` | `#FFFFFF` / `#ECECEE` |
| text primary / secondary / tertiary | `#F2F2F3` / `#A0A0A6` / `#66666C` | `#111113` / `#5E5E64` / `#9A9AA0` |
| accent (buttons, selected chips, switches) | `#7FE0CC` (droplet highlight) | `#2FA791` (droplet body) |
| danger / success | `#FF5A52` / `#3DD68C` | `#D92D20` / `#1A9E62` |
| glass fill, border gradient | 12% white, 20% to 5% white | 60% white, white to 8% black |

- Radii: small 14dp, card 20dp, large 24dp, sheet 28dp, pill for buttons, chips and the bubble.
- Spacing: 4 / 8 / 12 / 16 / 24 / 32dp, 20dp screen margin.
- Typography: system sans, semibold large titles with tight tracking (same scale as Scrollback).
- Motion: `HdMotion.spring()` (damping 0.78, stiffness 420) for presses and state changes,
  `HdMotion.gentle()` (no bounce) for layout and screen transitions.
- Haptics: `CLOCK_TICK` on toggles and chips, `KEYBOARD_TAP` on buttons, `CONFIRM` / `REJECT`
  (API 30+, with fallbacks on API 26 to 29) on bubble success and error.
- Accent: the aqua of the launcher droplet (same stops as `BubbleView`). Dark uses the highlight
  `#7FE0CC`; light uses the deeper body `#2FA791` so the chip or button is visible on cream.
  Label text on both is `#0F0F11`, which meets WCAG AA (12.3:1 dark, 6.3:1 light). Material You
  stays off by default; `TipVoiceTheme(dynamicColor = true)` can still swap in the system scheme,
  but there is no setting for it yet.

## What was ported from Scrollback

- Token set, type scale, radii, spacing and motion curves (values, not code: Scrollback is GPL-3.0,
  so nothing was copied verbatim).
- Glass surfaces: translucent fill, 1dp light gradient border, soft shadow (`Modifier.glass`,
  `chromeGlass`, `cardSurface`). Backdrop blur (Haze) is **not** used, to avoid a new dependency;
  chrome is near-opaque so it reads the same over any content, as in Scrollback.
- One UI style collapsing title: large title scrolls away and a compact glass bar fades and slides
  in (`GlassScreen`).
- Pill buttons with spring press-scale and haptic tick, themed switches and chips.

## Screens

- **Settings and connection profiles**: collapsing title, card groups, themed fields and controls.
- **Onboarding / permissions**: step cards with an animated Granted / Needed status pill.
- **Screen change** (onboarding and settings): fade plus gentle scale.
- **Floating bubble** (`service/BubbleView.kt`, custom drawn): just the droplet from the app icon, no
  card behind it. The overlay window is only the droplet plus a little ripple room, so touches
  outside it pass through; the shadow follows the droplet outline. Seven white bars inside:
  calm at idle, following the live mic level while recording (fast attack, slow release, with
  droplet-shaped ripple rings), a travelling shimmer wave while processing, and a check (done) or
  cross with a shake (error) that tints the droplet and settles back to idle. State changes pop
  with an overshoot and give a haptic tick. Drag, tap and long-press are unchanged. The profile
  picker is a chrome card that springs in. Follows system light/dark.
- **App icon**: adaptive icon recreated as vectors from the chosen droplet-and-waveform concept:
  cream-to-sky gradient background, aqua glass droplet foreground, and a monochrome layer for
  Android 13 themed icons. Legacy PNG mipmaps are included for completeness (minSdk 26 uses the
  adaptive icon).

Behavior is unchanged. The only non-visual addition is `AudioRecorder.level`, a read-only 0..1 input
level used for the bubble animation; recording, VAD, pipeline and text insertion are untouched.

- **Bubble appearance** (`ui/BubbleAppearanceScreen.kt`): size (70 to 150%), idle opacity (20 to 100%)
  and shrink-to-dot, with a live Compose preview (`DropletMark`) of the active and idle droplet. The
  droplet silhouette and aqua never change; opacity only applies while idle, and the shrink and
  fade follow the system animation scale, so Calm motion snaps instead of animating.

## Previews

`ui/DesignPreviews.kt` has `@Preview` galleries built from the real components.

## Screenshots on the JVM

Real screens can be rendered without an emulator (Robolectric native graphics + Roborazzi capture):

    ./gradlew testDebugUnitTest --tests '*Screenshots*' -Dtipvoice.screenshots.dir=/tmp/shots

Without the property those tests are skipped, so normal CI runs are unaffected.
