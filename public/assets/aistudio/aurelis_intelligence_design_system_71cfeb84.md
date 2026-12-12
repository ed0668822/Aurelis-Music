---
name: "Aurelis Intelligence"
description: "Dark-first, calm, and transparent AI audio intelligence system for Aurelis Music, anchored by frosted Liquid Glass navigation and accessible non-technical telemetry."
---

## Overview

Aurelis Intelligence is the on-device AI companion inside **Aurelis Music**. The interface transforms complex audio analysis, hardware resource usage, and personalization into calm, human-readable clarity. Built in a deep obsidian dark mode with electric azure accents, subtle tonal layering, and a floating **Liquid Glass** bottom navigation dock, it feels effortless, trustworthy, and tailored for everyday music listeners rather than engineers.

## Colors

The palette preserves Aurelis Music's deep obsidian surfaces while energizing them with a more vibrant electric azure (`#3B82F6`), luminous cyan-teal (`#38BDF8`) secondary highlights, and crisp semantic status hues.

- **Primary & Azure Accent:** Guides focus to the central AI switch, active states, and primary actions.
- **Tonal Dark Surfaces:** Layered charcoal-obsidian containers (`surface-container-low`, `surface-container`, `surface-container-high`) separate cards without heavy borders or pure `#000000` halation.
- **Semantic Status:** Emerald (`success`), amber (`warning`), and coral-rose (`danger`) appear only on task-outcome counters, health indicators, and resource status pills.

```yaml
colors:
  accent: "#3B82F6"
  on-accent: "#181818"
  success: "#34D399"
  on-success: "#022C22"
  success-container: "#0F382B"
  on-success-container: "#A7F3D0"
  warning: "#FBBF24"
  on-warning: "#451A03"
  warning-container: "#3D280C"
  on-warning-container: "#FDE68A"
  danger: "#FB7185"
  on-danger: "#4C0519"
  danger-container: "#411521"
  on-danger-container: "#FECDD3"
  light:
    primary: "#0057BF"
    on-primary: "#FFFFFF"
    primary-container: "#1770E9"
    on-primary-container: "#FEFCFF"
    secondary: "#0284C7"
    on-secondary: "#131313"
    secondary-container: "#BAE6FD"
    on-secondary-container: "#0C4A6E"
    error: "#BA1A1A"
    on-error: "#FFFFFF"
    error-container: "#FFDAD6"
    on-error-container: "#93000A"
    background: "#FAF9FF"
    on-background: "#191B23"
    surface: "#FAF9FF"
    surface-container-lowest: "#FFFFFF"
    surface-container-low: "#F2F3FE"
    surface-container: "#ECEDF8"
    surface-container-high: "#E6E7F2"
    surface-container-highest: "#E1E2EC"
    on-surface: "#191B23"
    on-surface-variant: "#424754"
    outline: "#727785"
    outline-variant: "#C2C6D6"
  dark:
    primary: "#74B8FF"
    on-primary: "#002A5C"
    primary-container: "#3B82F6"
    on-primary-container: "#001433"
    secondary: "#38BDF8"
    on-secondary: "#082F49"
    secondary-container: "#143A5C"
    on-secondary-container: "#BAE6FD"
    error: "#FFB4AB"
    on-error: "#690005"
    error-container: "#93000A"
    on-error-container: "#FFDAD6"
    background: "#0E1118"
    on-background: "#E6E9F2"
    surface: "#0E1118"
    surface-container-lowest: "#090B11"
    surface-container-low: "#151923"
    surface-container: "#1B202C"
    surface-container-high: "#232938"
    surface-container-highest: "#2E3548"
    on-surface: "#E6E9F2"
    on-surface-variant: "#A8B0C4"
    outline: "#8C94A8"
    outline-variant: "#2E3548"
```

## Typography

**Alata** gives section titles and hero metrics a crisp, geometric presence, while **Instrument Sans** keeps explanations, logs, and settings effortless to scan on mobile screens. **Spline Sans Mono** is reserved for compact numeric readouts, timestamps, and audio metadata such as BPM.

```yaml
typography:
  display-lg:
    fontFamily: "Alata"
    fontSize: 36px
    fontWeight: 400
    lineHeight: 42px
    letterSpacing: -0.5px
  display-lg-mobile:
    fontFamily: "Alata"
    fontSize: 28px
    fontWeight: 400
    lineHeight: 34px
    letterSpacing: -0.25px
  headline-lg:
    fontFamily: "Alata"
    fontSize: 24px
    fontWeight: 400
    lineHeight: 30px
    letterSpacing: -0.2px
  headline-md:
    fontFamily: "Alata"
    fontSize: 20px
    fontWeight: 400
    lineHeight: 26px
    letterSpacing: 0px
  title-md:
    fontFamily: "Instrument Sans"
    fontSize: 16px
    fontWeight: 600
    lineHeight: 22px
    letterSpacing: 0px
  body-md:
    fontFamily: "Instrument Sans"
    fontSize: 14px
    fontWeight: 400
    lineHeight: 20px
    letterSpacing: 0px
  body-sm:
    fontFamily: "Instrument Sans"
    fontSize: 13px
    fontWeight: 400
    lineHeight: 18px
    letterSpacing: 0px
  label-lg:
    fontFamily: "Instrument Sans"
    fontSize: 14px
    fontWeight: 600
    lineHeight: 18px
    letterSpacing: 0.1px
  label-md:
    fontFamily: "Instrument Sans"
    fontSize: 12px
    fontWeight: 500
    lineHeight: 16px
    letterSpacing: 0.2px
  label-sm:
    fontFamily: "Instrument Sans"
    fontSize: 11px
    fontWeight: 500
    lineHeight: 14px
    letterSpacing: 0.2px
  mono-sm:
    fontFamily: "Spline Sans Mono"
    fontSize: 12px
    fontWeight: 500
    lineHeight: 16px
    letterSpacing: 0px
```

## Layout & Spacing

Mobile-first single-column layout (`390px` viewport) with `16px` horizontal page margins, `16px` vertical gaps between primary cards, and `112px` bottom clearance so scrollable content never collides with the floating Liquid Glass navigation dock. A strict `4px` / `8px` spacing grid keeps internal card padding (`16px`–`20px`) distinct from inter-section spacing.

```yaml
spacing:
  gutter-xs: 4px
  gutter-sm: 8px
  gutter-md: 12px
  gutter-lg: 16px
  gutter-xl: 20px
  section: 24px
  page-margin: 16px
  dock-clearance: 112px
```

## Elevation & Depth

Cards rely on tonal surface steps (`surface` -> `surface-container-low` -> `surface-container` -> `surface-container-high`) paired with subtle `1px` ghost borders (`outline-variant` at low opacity). **Glassmorphism (`backdrop-blur`) is reserved exclusively for the floating Liquid Glass bottom navigation bar**, which uses translucent frosted glass (`surface-container-high` with `backdrop-blur-xl`), a soft top specular highlight, and an ambient drop shadow so it floats cleanly above scrolling content.

## Shapes

Generous, friendly curvature echoes modern mobile audio hardware: `24px` (`xl`) for primary cards, `16px` (`lg`) for nested metric tiles and list rows, and `9999px` (`full`) for the Liquid Glass dock, active pill tabs, switches, and status badges.

```yaml
rounded:
  sm: 8px
  DEFAULT: 12px
  md: 14px
  lg: 16px
  xl: 24px
  full: 9999px
```

## Motion & Micro-interaction

Interactions feel calm and immediate. Toggle switches and tab pill transitions respond within `150ms`, while status rings and resource bars ease smoothly without bouncing or looping purely for decoration.

```yaml
motion:
  state-change:
    duration: 150ms
    delay: 0ms
    timingFunction: ease-out
  surface-enter:
    duration: 240ms
    delay: 0ms
    timingFunction: cubic-bezier(0.2, 0, 0, 1)
```

## Voice & Content Strategy

- **Tone of voice:** Warm, clear, and non-technical. Translate system concepts into everyday benefits (e.g., "Procesador en reposo · No afecta la batería" instead of "CPU 12% @ 1.8GHz").
- **Language & Capitalisation:** Natural Spanish in sentence case for headings, labels, and descriptions, keeping **Aurelis Intelligence** and **Aurelis Music** in title case.
- **Numbers & Units:** Use `tabular-nums` for all counters, percentages, listening hours, and timestamps.

## Components

Component implementations live as individual HTML sticker sheet files in
`components/`. Each file contains the canonical, styled HTML components with
`<!-- COMPONENT: name -->` comment markers. Read each file before use.

- **Avatar** → `@components/avatar.html` — `avatar-image`, `avatar-editable`
- **Button** → `@components/button.html` — `button-primary`, `button-icon`, `button-with-icon`
- **Card** → `@components/card.html` — `card-elevated`, `card-action`, `card-interactive`, `card-interactive-2`
- **List** → `@components/list.html` — `list-single`, `list-two-line`, `list-leading-icon`, `list-trailing-action`, `list-interactive`, `list-interactive-2`
- **Toggle** → `@components/toggle.html` — `toggle-standard`, `toggle-label`, `toggle-description`
