# Design snapshot

Source: read-only files from `fullselfbrowsing/FSB` at `ca78f6fba74782114304987cebe52c1cae3b08fd` (PR #173, branch `while-we-were-here`).

Fetched:

- `DESIGN.md`
- `design-system/tokens/product-surface.css`
- `design-system/tokens/overlay.css`
- `design-system/tokens/typography.css`
- `design-system/tokens/spacing.css`
- `design-system/tokens/effects.css`
- `design-system/tokens/fonts.css`
- decisions 0002, 0003, 0008, 0011, 0012, 0014, 0015, and 0018
- Poppins 100 and 900 from `extension/assets/onboarding/fonts/`, plus the upstream license note

The phone does not load Google Fonts. `fonts.css` still records the specimen `@import`. The app vendors the two wordmark weights and uses the system sans for body text. Space Mono is not bundled.

Product accent is `#ff6b35`. Overlay accent is `#ff8c00`. They are not swapped.
