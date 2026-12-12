---
name: "Aurelis Music — Apple Music Compact"
description: "Compact dark-mode mobile design system for Aurelis Music, combining Aurelis's exact AMOLED/iOS dark palette and #FA2D48 signature red with Apple Music's tight, scannable hierarchy."
---

## Overview

Aurelis Music delivers a focused, high-craft mobile listening experience modeled on Apple Music's compact editorial density while preserving Aurelis Music's exact dark-mode palette. The interface feels tactile, immediate, and content-first: album art, personalized mixes, and Replay highlights command attention against deep obsidian surfaces, while crisp typography and restraint keep chrome out of the way.

## Colors

The palette is drawn directly from Aurelis Music's `Theme.kt` (`DarkColors` and `AmoledColors`), anchored by pure black (`#000000`) canvas backgrounds, elevated charcoal (`#1C1C1E` and `#2C2C2E`) cards and pills, muted cool-gray secondary metadata (`#98989F`), and Apple Music's signature red (`#FA2D48`) for active navigation, playback emphasis, and Replay badges.

- **Primary (`#FFFFFF`):** Crisp white for primary text, active pill fills, and high-contrast controls on dark surfaces.
- **Accent (`#FA2D48`):** Signature Aurelis/Apple Music red used for active tab icons, play buttons, Replay badges, and focused interactive highlights.
- **Surfaces (`#000000`, `#1C1C1E`, `#2C2C2E`):** Deep black base paired with `#1C1C1E` cards and mini-player, and `#2C2C2E` elevated pills, search bars, and grouped rows.

```yaml
colors:
  primary: "#FFFFFF"
  on-primary: "#000000"
  accent: "#FA2D48"
  on-accent: "#1B1B1B"
  background: "#000000"
  on-background: "#FFFFFF"
  surface: "#1C1C1E"
  on-surface: "#FFFFFF"
  surface-variant: "#2C2C2E"
  on-surface-variant: "#98989F"
  surface-container: "#121212"
  on-surface-container: "#FFFFFF"
  surface-container-high: "#181818"
  on-surface-container-high: "#FFFFFF"
  outline: "#38383A"
  outline-subtle: "#262629"
  success: "#30D158"
  on-success: "#000000"
  warning: "#FF9F0A"
  on-warning: "#000000"
  error: "#FF453A"
  on-error: "#242424"
```

## Typography

Aurelis Music's native `SF Pro Display` scale is mapped to Google Fonts **Plus Jakarta Sans** for bold, tight display and section titles (`34px` large title down to `18px` section headers) and **Inter** for crisp, legible track titles, artist subtitles, and compact tab labels.

```yaml
typography:
  display-lg:
    fontFamily: "Plus Jakarta Sans"
    fontSize: 34px
    fontWeight: 800
    lineHeight: 40px
    letterSpacing: -0.5px
  display-lg-mobile:
    fontFamily: "Plus Jakarta Sans"
    fontSize: 30px
    fontWeight: 800
    lineHeight: 34px
    letterSpacing: -0.4px
  headline-lg:
    fontFamily: "Plus Jakarta Sans"
    fontSize: 22px
    fontWeight: 700
    lineHeight: 28px
    letterSpacing: -0.3px
  headline-md:
    fontFamily: "Plus Jakarta Sans"
    fontSize: 18px
    fontWeight: 700
    lineHeight: 24px
    letterSpacing: -0.2px
  title-md:
    fontFamily: "Inter"
    fontSize: 15px
    fontWeight: 600
    lineHeight: 20px
    letterSpacing: -0.1px
  body-md:
    fontFamily: "Inter"
    fontSize: 14px
    fontWeight: 400
    lineHeight: 19px
    letterSpacing: 0.1px
  body-sm:
    fontFamily: "Inter"
    fontSize: 13px
    fontWeight: 400
    lineHeight: 17px
    letterSpacing: 0.15px
  label-lg:
    fontFamily: "Inter"
    fontSize: 13px
    fontWeight: 600
    lineHeight: 16px
    letterSpacing: 0.1px
  label-sm:
    fontFamily: "Inter"
    fontSize: 11px
    fontWeight: 600
    lineHeight: 14px
    letterSpacing: 0.2px
```

## Layout & Spacing

Mobile-first `390px` fluid layout with tight `16px` horizontal page gutters (`page-margin`) and compact `10px–12px` card gutters so horizontal shelves and 2-column grids show rich content without excessive scrolling. Bottom navigation and the docked mini-player sit cleanly over the scrollable feed with matching bottom clearance.

```yaml
spacing:
  gutter-xs: 4px
  gutter-sm: 8px
  gutter-md: 12px
  gutter-lg: 16px
  gutter-xl: 24px
  section: 24px
  page-margin: 16px
```

## Elevation & Depth

Hierarchy relies on tonal layering (`#000000` background → `#1C1C1E` surface → `#2C2C2E` surface-variant) and hairline `#38383A` dividers rather than heavy drop shadows. The floating mini-player and bottom tab bar use `#1C1C1E` with subtle top hairlines and `backdrop-blur-md` where translucent depth is appropriate.

## Shapes

Apple Music-inspired crisp rounded geometry: `8px` for compact album thumbnails and list art, `12px` for standard square cards and search category tiles, `16px` for featured Replay / Mix hero cards and the floating mini-player, and `9999px` for filter chips, profile avatars, and play controls.

```yaml
rounded:
  sm: 6px
  DEFAULT: 8px
  md: 12px
  lg: 16px
  xl: 20px
  full: 9999px
```

## Motion & Micro-interaction

Interactions feel immediate and tactile, matching iOS spring responsiveness. Tap feedback on cards, list rows, and play buttons lands within `100ms`, while tab switches and sheet reveals settle cleanly in `200ms`.

```yaml
motion:
  state-change:
    duration: 100ms
    delay: 0ms
    timingFunction: ease-out
  surface-enter:
    duration: 200ms
    delay: 0ms
    timingFunction: cubic-bezier(0.2, 0, 0, 1)
```

## Voice & Content Strategy

- **Tone:** Editorial, music-first, concise. Avoid generic marketing fluff.
- **Language:** Match the user's Spanish interface labels (`Inicio`, `Explorar`, `Biblioteca`, `Buscar`, `Mixes para ti`, `Replay`, `Escuchado recientemente`, `Añadido recientemente`).
- **Scannability:** Album and playlist titles max 1–2 lines; artist/subtitle metadata always on 1 compact line in `#98989F`.

## Components

Component implementations live as individual HTML sticker sheet files in
`components/`. Each file contains the canonical, styled HTML components with
`<!-- COMPONENT: name -->` comment markers. Read each file before use.

- **Button** → `@components/button.html` — `button-primary`, `button-icon`, `button-with-icon`
- **Card** → `@components/card.html` — `card-elevated`, `card-action`, `card-interactive`, `card-interactive-2`
- **List** → `@components/list.html` — `list-single`, `list-two-line`, `list-leading-icon`, `list-trailing-action`, `list-interactive`, `list-interactive-2`
- **Searchbar** → `@components/searchbar.html` — `searchbar-standard`, `searchbar-with-suggestions`
