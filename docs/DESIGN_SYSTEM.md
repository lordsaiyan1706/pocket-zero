# Pocket Zero design system: dark tactile minimalism

Pocket Zero should feel like a set of well-made physical financial objects: matte black plates, thermal paper, a
printed ledger. The base stays the same: black background, white and grey type, serif headlines, the coral accent
(`#FF4B4B`) and generous space. Code: `presentation/theme/Materials.kt`.

## Surfaces (lit from above)

| Level | Use | Treatment |
|---|---|---|
| **Inset** | Wells, trays, grooves, category stamps, switch tracks | Darker fill; bevel reversed (shade on top, light on bottom) |
| **Flat** | The page | `#050505` |
| **Raised** | Cards, buttons, stat strips, membership cards | Matte two-tone vertical fill · light top edge, dark bottom edge · 8dp native shadow |
| **Floating** | Hero panels (automation, splits summary, group card) | Brighter top tone · 18dp shadow |

`Modifier.pzSurface(elevation, shape, grain, pressed)` paints any of these. `pressed` (0..1) sinks a raised surface:
the shadow drops by 75% and the top light flattens.

## Edges, shadows and light

- **Bevel instead of border:** a 0.75dp vertical-gradient hairline (light, then clear, then shade).
- **Shadows:** native elevation shadows only. No blur, no `RenderEffect`.
- **Light catches:** a 1px white line at about 35% opacity along the lit edge of bars and fills.
- **Engraved figures:** off-white ink with a faint 1-pixel highlight below (letterpress), used on the Home spending figure.

## Materials

| Material | How | Where |
|---|---|---|
| Matte | Two-tone vertical gradient | All raised surfaces |
| Grain | A 96 px procedural tile, generated once and repeated at about 3.5% opacity | Hero panels, stat strip, membership cards |
| Smoked | Translucent fill plus bevel, no blur | Notes and overlays (Insights observations) |
| Brushed metal | Fine banded horizontal gradient | Thin details only: automation rail, card strip, card foil rule |
| Thermal paper | Warm off-white, fixed speckle, torn edge, curl | Receipts |
| Ledger | Rows, not cards: inset category stamp, dotted rule from the text edge | Transaction lists |

## Controls and interaction

- **Primary button:** a white key (gradient, top highlight, 6dp shadow). When pressed it sinks: scale 0.97, 1dp down, shadow to about 1dp, slightly darker.
- **Secondary button:** a raised dark pill that sinks into the page when pressed.
- **Chips:** raised pills; the selected chip becomes a white key.
- **Switch:** an inset track with a raised knob travelling on the spring.
- **Segmented control:** an inset track with a raised white thumb gliding between options.
- **Cards and rows:** clickable cards sink to 0.985. Rows use the same press without haptics, so scrolling stays quiet.
- **Motion:** one spring for every physical response (damping 0.72, medium stiffness), so there's almost no overshoot.
- **Haptics:** a light tick (`TextHandleMove`) when a button, chip, card or switch is pressed.

## Rules

- Use depth to show hierarchy, not as decoration: at most one floating panel per screen region.
- Keep the coral accent for meaning (status, review, the brand dot), never for decoration.
- Long lists stay as ledger rows; never put each transaction in its own card.
- Keep everything readable: text contrast is unchanged, and textures sit at 4% opacity or less.
