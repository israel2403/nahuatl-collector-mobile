---
name: Tepetl Linguistics
colors:
  surface: '#f8f9ff'
  surface-dim: '#d0dbed'
  surface-bright: '#f8f9ff'
  surface-container-lowest: '#ffffff'
  surface-container-low: '#eff4ff'
  surface-container: '#e6eeff'
  surface-container-high: '#dee9fc'
  surface-container-highest: '#d9e3f6'
  on-surface: '#121c2a'
  on-surface-variant: '#414941'
  inverse-surface: '#27313f'
  inverse-on-surface: '#eaf1ff'
  outline: '#717971'
  outline-variant: '#c0c9bf'
  surface-tint: '#336946'
  primary: '#064223'
  on-primary: '#ffffff'
  primary-container: '#245a38'
  on-primary-container: '#96cfa4'
  inverse-primary: '#9ad4a8'
  secondary: '#396847'
  on-secondary: '#ffffff'
  secondary-container: '#bbefc4'
  on-secondary-container: '#3f6e4c'
  tertiary: '#5a2e00'
  on-tertiary: '#ffffff'
  tertiary-container: '#7b4100'
  on-tertiary-container: '#ffb272'
  error: '#ba1a1a'
  on-error: '#ffffff'
  error-container: '#ffdad6'
  on-error-container: '#93000a'
  primary-fixed: '#b6f0c3'
  primary-fixed-dim: '#9ad4a8'
  on-primary-fixed: '#00210e'
  on-primary-fixed-variant: '#1a512f'
  secondary-fixed: '#bbefc4'
  secondary-fixed-dim: '#a0d3aa'
  on-secondary-fixed: '#00210d'
  on-secondary-fixed-variant: '#215031'
  tertiary-fixed: '#ffdcc3'
  tertiary-fixed-dim: '#ffb77d'
  on-tertiary-fixed: '#2f1500'
  on-tertiary-fixed-variant: '#6e3900'
  background: '#f8f9ff'
  on-background: '#121c2a'
  surface-variant: '#d9e3f6'
typography:
  headline-lg:
    fontFamily: Plus Jakarta Sans
    fontSize: 30px
    fontWeight: '700'
    lineHeight: 38px
  headline-lg-mobile:
    fontFamily: Plus Jakarta Sans
    fontSize: 24px
    fontWeight: '700'
    lineHeight: 32px
  headline-md:
    fontFamily: Plus Jakarta Sans
    fontSize: 20px
    fontWeight: '600'
    lineHeight: 28px
  headline-sm:
    fontFamily: Plus Jakarta Sans
    fontSize: 17px
    fontWeight: '600'
    lineHeight: 24px
  body-lg:
    fontFamily: Plus Jakarta Sans
    fontSize: 16px
    fontWeight: '400'
    lineHeight: 24px
  body-md:
    fontFamily: Plus Jakarta Sans
    fontSize: 14px
    fontWeight: '400'
    lineHeight: 20px
  body-sm:
    fontFamily: Plus Jakarta Sans
    fontSize: 12px
    fontWeight: '400'
    lineHeight: 16px
  label-lg:
    fontFamily: Plus Jakarta Sans
    fontSize: 15px
    fontWeight: '600'
    lineHeight: 20px
  label-md:
    fontFamily: Plus Jakarta Sans
    fontSize: 13px
    fontWeight: '500'
    lineHeight: 18px
  label-sm:
    fontFamily: Plus Jakarta Sans
    fontSize: 11px
    fontWeight: '600'
    lineHeight: 14px
rounded:
  sm: 0.25rem
  DEFAULT: 0.5rem
  md: 0.75rem
  lg: 1rem
  xl: 1.5rem
  full: 9999px
spacing:
  gutter: 1rem
  margin: 1.25rem
  space-xs: 0.25rem
  space-sm: 0.5rem
  space-md: 1rem
  space-lg: 1.5rem
  space-xl: 2rem
---

## Brand & Style

This design system is tailored for an indigenous linguistic documentation and validation application. It balances academic rigor and cultural preservation with the clarity of a modern mobile utility. Built for field linguists, native bilingual speakers, and community validators, the interface instills trustworthiness, reverence, and calm focus under challenging outdoor or rural conditions.

The visual direction follows **Modern Minimalist Utility with Organic Warmth**. Rooted in topographic iconography (the stylized volcanic ridge and glyph motif), the interface relies on vast crisp white canvas layers, deeply pigmented pine greens, and balanced sage tones. Typography is optimized for phonetic clarity and legibility during audio recording and transcription reviews. Interactions feel solid and reassuring rather than flashy, using clear visual states to support confident offline-first data entry.

## Colors

The palette draws directly from mountainous terrain, indigenous glyph pigments, and clean utilitarian paper surfaces.

- **Primary (`#245A38`)**: Deep Forest Pine. Used for primary CTAs, active tab selections, success confirmations, and core visual identity markers. Provides high contrast against light surfaces.
- **Secondary (`#74A57F`)**: Mountain Sage. Used for secondary accents, progress step indicators, active audio waveforms, and non-destructive badges.
- **Tertiary (`#D97706`)**: Ochre Amber. Reserved specifically for warning and moderation states, such as "Pending Validation" or "Requires Revision" tags.
- **Neutral (`#1F2937`)**: Deep Charcoal Slate. Provides clear readability for corpus text, phonetic annotations, and metadata labels while avoiding the harshness of pure black.

### Supporting Tone System
- **Canvas Base**: Pure white (`#FFFFFF`) with a subtle tinted background (`#F9FAF8`) for nested cards and modular dashboard elements.
- **Outlines & Borders**: Neutral Gray (`#E5E7EB`) for structured dividers and input field perimeters.
- **Status Accents**: Soft Emerald (`#DEF7EC`) for confirmed/synced states, Light Cream Amber (`#FEF3C7`) for pending review, and Soft Rose (`#FDE8E8` / `#DC2626`) for audio cancellation and deletion triggers.

## Typography

The design system uses **Plus Jakarta Sans** across all hierarchies. Its geometric yet humanist letterforms provide clarity for dual-language rendering (Nahuatl orthography with diacritics and Spanish translations), while remaining highly readable at smaller sizes on mobile displays.

- **Headlines (`headline-lg`, `headline-md`)**: Feature semi-bold to bold weights, reserved for screen titles, modal headers, and empty-state milestones.
- **Body (`body-lg`, `body-md`)**: Tuned for linguistic descriptions, contextual guidance, and user-generated transcriptions with generous line heights to prevent visual fatigue.
- **Labels & Monospaced Metadata (`label-md`, `label-sm`)**: Used for tags, badge indicators, audio timestamps (`00:00 / 00:30`), and field headers.

## Layout & Spacing

The layout is built around mobile ergonomics and an 8pt spatial cadence:
- **Canvas Margins**: Set to `1.25rem` (20px) on mobile viewports to preserve ample breathing room along hardware bezels, scaling to `1.5rem` (24px) on tablets.
- **Column Grids**: A single-column flow handles data capture, wizard steps, and lists. Dashboard menus deploy a 2-column balanced grid with `1rem` (16px) gutters for touch targets.
- **Component Padding**: Standard card enclosures use `space-md` (16px) interior padding. Dense lists reduce vertical gaps to `space-sm` (8px) while maintaining spacious horizontal boundaries.
- **Safe Areas**: Strict adherence to top iOS navigation bars (44pt) and bottom gesture bars (34pt) ensures audio playback controls and primary action bars remain comfortably within the natural thumb zone.

## Elevation & Depth

This design system avoids heavy shadows, instead using **Tonal Layering and Low-Contrast Structural Outlines** to preserve a clean, document-like quality:

- **Surface Level 0 (Base Canvas)**: Crisp white (`#FFFFFF`) or soft linen-white (`#FBFBFB`).
- **Surface Level 1 (Card/Container)**: Contained by a crisp `1px` border of `#E5E7EB` with zero shadow in standard states, keeping the reading surface calm.
- **Surface Level 2 (Floating Action Bars / Active Modals)**: Uses an ultra-diffused ambient shadow: `0 8px 24px rgba(36, 90, 56, 0.08)`, gently tinted with the primary pine green rather than cold neutral gray.
- **Interactive Depths**: Pressed buttons and card taps leverage subtle scaling (`0.98`) and a tone shift to container-fill rather than dramatic shadow elevations.

## Shapes

The shape system balances modern mobile design with friendly, organic ergonomics:
- **Base Components (`roundedness`: 2)**: Form fields, interactive buttons, list containers, and modal sheets use a default corner radius of `0.75rem` to `1rem` (12px–16px), complementing the circular glyph identity.
- **Cards & Dashboard Tiles (`rounded-xl` / `rounded-2xl`)**: Feature `1rem` to `1.25rem` (16px–20px) outer corners to create distinct, touchable containers.
- **Pills & Status Indicators**: Audio playback toggles, recording badges, and state tags use fully rounded pill shapes (`9999px`) for quick visual scanning.

## Components

### Buttons
- **Primary Action**: Solid forest pine (`#245A38`) fill with pure white typography. Full-width on mobile inputs, height of `48px` to `52px`, with `12px` rounded corners.
- **Secondary Action**: Border of `1.5px` solid `#245A38` on a transparent or light sage background (`#F0FDF4`), housing pine-green text.
- **Destructive/Cancel**: Minimalist soft gray text or light crimson outline (`#FDE8E8`) with red label (`#DC2626`) for audio resets and record deletions.

### Form Inputs & Dropdowns
- **Containers**: White background, `1px` border `#E5E7EB`, `12px` border radius, `16px` horizontal padding.
- **Focus State**: `1.5px` border `#245A38` with an optional soft halo (`rgba(36, 90, 56, 0.1)`).
- **Icons**: Leading iconography (user, email, lock, search) colored with `#6B7280` at 20px size.

### Audio Recording & Playback Nodes
- **Record Trigger**: Floating circular button (64px diameter) in primary crimson-accent or pine green with an inner state switch (square stop indicator).
- **Waveform Track**: Sage green bars (`#A3C9A8`) transitioning to Forest Green (`#245A38`) as audio progression advances.
- **Timestamp Display**: Monospaced tabular numbering (`13px`, medium weight) anchored to the audio bar edge.

### Chips & Status Badges
- **Local / Synced**: Pill badge with soft green tint (`#E8F5E9`), deep green label (`#245A38`), paired with cloud or checkmark icons.
- **Pending Review**: Pale amber container (`#FEF3C7`) with ochre label (`#D97706`).

### Cards & Navigation Bars
- **Dashboard Grid Cards**: Square or 4:3 cards featuring centered iconography, rounded corners (16px), light border (`#E5E7EB`), and clear bold titles.
- **Bottom Navigation**: Flat white bar with an upper hairline divider (`#F3F4F6`), housing vertical icon-plus-label pairs in muted gray (`#6B7280`), shifting to vibrant Pine (`#245A38`) on active selection.