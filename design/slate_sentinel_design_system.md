---
name: "Slate — Sentinel"
description: "Crisp light-mode instrument panel design system with hairline grids, tabular monospace telemetry, and a single vivid crimson accent for Sentinel emergency dispatch."
---

## Overview

**Slate** is an instrument-panel design system built for high-stakes operational command centers like **Sentinel**. Designed for dispatchers, tactical leads, and emergency coordinators, it prioritizes instant scannability, zero decorative noise, and precision data density.

The visual personality is **Corporate / Modern** fused with **Technical Instrument** clarity: cool off-white canvas (`#FAFBFD`), crisp `#FFFFFF` cards separated by 1px `#DEE1E6` hairlines, high-contrast `#1E2229` ink, `Inter` for UI copy, and `JetBrains Mono` with `tabular-nums` for coordinates, unit IDs, timestamps, and live metrics. A single vivid crimson (`#CC2444`) signals active priority, selected navigation, and critical dispatch actions.

## Colors

The Slate light-mode palette uses neutral architectural surfaces so that status hues (Success, Warning, Danger) and the crimson Primary (`#CC2444`) carry immediate semantic meaning without visual fatigue.

- **Primary (`#CC2444`):** Reserved for the primary dispatch action, active navigation indicator, key links, and critical telemetry figures. Paired with `#FFFFFF` (`on-primary`).
- **Primary Soft (`#FFEDED`):** Tinted chips, selected table rows, and soft secondary buttons. Paired with `#9E1630` (`on-primary-soft`) for accessible text.
- **Secondary (`#2D3137`):** Secondary dark slate controls and neutral action buttons. Paired with `#FFFFFF` (`on-secondary`).
- **Tertiary (`#3FA16E`):** Data visualization series, category tags, and sector coverage indicators.
- **Background & Surfaces:** `#FAFBFD` page ground, `#FFFFFF` elevated cards/panels, `#F4F5F8` inset fields and table headers.
- **Ink & Borders:** `#1E2229` primary ink, `#62666D` secondary metadata ink, `#DEE1E6` 1px structural hairlines.
- **Semantic Status:** Success (`#217B44`), Warning (`#AB6C00`), Danger (`#BE423F`), and Inverse (`#22262D`) for dark tactical overlays and toasts.

```yaml
colors:
  primary: "#CC2444"
  on-primary: "#FFFFFF"
  primary-soft: "#FFEDED"
  on-primary-soft: "#9E1630"
  secondary: "#2D3137"
  on-secondary: "#FFFFFF"
  tertiary: "#3FA16E"
  on-tertiary: "#0F291B"
  background: "#FAFBFD"
  on-background: "#1E2229"
  surface: "#FFFFFF"
  on-surface: "#1E2229"
  surface-2: "#F4F5F8"
  on-surface-2: "#1E2229"
  ink: "#1E2229"
  ink-2: "#62666D"
  line: "#DEE1E6"
  inverse: "#22262D"
  on-inverse: "#FFFFFF"
  success: "#217B44"
  on-success: "#FFFFFF"
  success-soft: "#EAF6EF"
  on-success-soft: "#14522C"
  warning: "#AB6C00"
  on-warning: "#0D0D0D"
  warning-soft: "#FEF5E6"
  on-warning-soft: "#734800"
  danger: "#BE423F"
  on-danger: "#FFFFFF"
  danger-soft: "#FDECEC"
  on-danger-soft: "#8A2826"
```

## Typography

Sentinel pairs **Inter** for clean UI hierarchy and **JetBrains Mono** for callsigns, coordinates, incident IDs, timestamps, and live counts. All numerical telemetry uses `tabular-nums` so columns align vertically without jitter.

```yaml
typography:
  display-lg:
    fontFamily: "Inter"
    fontSize: 36px
    fontWeight: 700
    lineHeight: 42px
    letterSpacing: -0.75px
  display-lg-mobile:
    fontFamily: "Inter"
    fontSize: 28px
    fontWeight: 700
    lineHeight: 34px
    letterSpacing: -0.5px
  headline-lg:
    fontFamily: "Inter"
    fontSize: 24px
    fontWeight: 700
    lineHeight: 30px
    letterSpacing: -0.4px
  headline-md:
    fontFamily: "Inter"
    fontSize: 18px
    fontWeight: 600
    lineHeight: 24px
    letterSpacing: -0.2px
  headline-sm:
    fontFamily: "Inter"
    fontSize: 15px
    fontWeight: 600
    lineHeight: 20px
    letterSpacing: -0.1px
  body-lg:
    fontFamily: "Inter"
    fontSize: 15px
    fontWeight: 400
    lineHeight: 22px
    letterSpacing: 0px
  body-md:
    fontFamily: "Inter"
    fontSize: 13px
    fontWeight: 400
    lineHeight: 20px
    letterSpacing: 0px
  body-sm:
    fontFamily: "Inter"
    fontSize: 12px
    fontWeight: 400
    lineHeight: 16px
    letterSpacing: 0px
  label-lg:
    fontFamily: "Inter"
    fontSize: 13px
    fontWeight: 600
    lineHeight: 18px
    letterSpacing: 0px
  label-md:
    fontFamily: "Inter"
    fontSize: 12px
    fontWeight: 500
    lineHeight: 16px
    letterSpacing: 0.1px
  label-sm:
    fontFamily: "Inter"
    fontSize: 11px
    fontWeight: 600
    lineHeight: 14px
    letterSpacing: 0.3px
  mono-lg:
    fontFamily: "JetBrains Mono"
    fontSize: 24px
    fontWeight: 700
    lineHeight: 30px
    letterSpacing: -0.4px
  mono-md:
    fontFamily: "JetBrains Mono"
    fontSize: 13px
    fontWeight: 500
    lineHeight: 18px
    letterSpacing: 0px
  mono-sm:
    fontFamily: "JetBrains Mono"
    fontSize: 11px
    fontWeight: 500
    lineHeight: 14px
    letterSpacing: 0.2px
```

## Layout & Spacing

Desktop screens use a persistent `240px` left sidebar (`#FFFFFF` with `1px` `#DEE1E6` right hairline) and a fluid main command canvas (`#FAFBFD`) with `24px`–`32px` outer padding and a `12-column` grid (`16px`–`24px` gutters). A strict `4px` / `8px` spacing grid keeps dense tables, telemetry tiles, and form fields aligned.

```yaml
spacing:
  gutter-xs: 4px
  gutter-sm: 8px
  gutter-md: 12px
  gutter-lg: 16px
  gutter-xl: 24px
  section: 32px
  page-margin: 24px
```

## Elevation & Depth

Slate relies on **low-contrast hairline borders** (`1px solid #DEE1E6`) and **tonal surface steps** (`#FAFBFD` ground → `#FFFFFF` cards → `#F4F5F8` inset wells) rather than heavy drop shadows. Only floating overlays, modals, and map result cards use a subtle, crisp shadow (`0 1px 3px rgba(30, 34, 41, 0.08)`).

## Shapes

Corners are crisp and architectural: `4px` for badges and compact chips, `6px`–`8px` for buttons, inputs, and table containers, `12px` for primary cards and modal panels, and `9999px` for status pills and avatars.

```yaml
rounded:
  sm: 4px
  DEFAULT: 6px
  md: 8px
  lg: 12px
  xl: 16px
  full: 9999px
```

## Motion & Micro-interaction

Interactions are immediate and mechanical. Hover and focus transitions resolve in `100ms` (`ease-out`), while drawers and modal panels enter in `200ms`. No decorative looping animations; status indicators remain static and legible.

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
  surface-exit:
    duration: 140ms
    delay: 0ms
    timingFunction: cubic-bezier(0.3, 0, 1, 1)
```

## Voice & Content Strategy

- **Tone of voice:** Direct, operational, and calm under pressure. Zero marketing fluff or conversational filler.
- **Capitalisation:** Title Case for screen titles and primary action buttons (`New Dispatch`, `Broadcast Order`, `View Directive`); sentence case for descriptions, logs, and helper text.
- **Terminology:** Consistently use *Incident*, *Unit*, *Sector*, *Channel*, *Responder*, and *Dispatcher*. Never mix "ticket" and "incident" interchangeably unless in the explicit "Initialize Incident Ticket" form header.
- **Numbers & Telemetry:** Always format unit counts, coordinates, timestamps (`08:42:15 EST` or `2m ago`), and percentages in `JetBrains Mono` with `tabular-nums`.

## Components

Component implementations live as individual HTML sticker sheet files in
`components/`. Each file contains the canonical, styled HTML components with
`<!-- COMPONENT: name -->` comment markers. Read each file before use.

- **Badge** → `@components/badge.html` — `badge-numeric`, `badge-dot`
- **Button** → `@components/button.html` — `button-primary`, `button-icon`, `button-with-icon`
- **Card** → `@components/card.html` — `card-elevated`, `card-action`, `card-interactive`, `card-interactive-2`
- **Input Field** → `@components/input-field.html` — `input-field-text`, `input-field-icon`
- **Table** → `@components/table.html` — `table-standard`, `table-interactive`, `table-selectable`
