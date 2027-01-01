# JobPilot brand source assets

This directory keeps the original AI-generated 1536px / 2660px PNG masters. They are
not shipped by Vite; runtime/README assets live in `../public/brand/` in web-optimized
sizes.

| Master | Purpose |
|---|---|
| `jobpilot-icon.png` | Blue rounded-square icon with the white JP + north-star mark |
| `jobpilot-mark.png` | Two-tone JP mark on a light background |
| `jobpilot-logo-horizontal.png` | Horizontal wordmark on a light background (used in the root README) |
| `jobpilot-logo-dark.png` | Reversed horizontal wordmark on a dark background |

## Derived web assets (`../public/brand/`)

- `jobpilot-icon.png` (512px), `jobpilot-icon-68.png` (top bar at 34px × 2), `jobpilot-icon-72.png` (login brand at 36px × 2)
- `favicon-32x32.png`, `favicon-64x64.png` (user SPA and admin SPA)
- `jobpilot-mark.png`, `jobpilot-logo-horizontal.png`, `jobpilot-logo-dark.png` (trimmed and resized for web/README)

When regenerating, crop the icon to the blue rounded square, make the outer white
background transparent (keep the white JP glyph opaque), then export the sizes above
with high-quality downsampling. These are raster masters; redraw as SVG if infinite
scaling is needed later.
