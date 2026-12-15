# Pocket Zero design system: dark tactile minimalism

Pocket Zero should feel like a set of well-made physical financial objects: matte black plates, thermal paper, a
printed ledger. The base stays the same: black background, white and grey type, serif headlines, the coral accent
(`#FF4B4B`) and generous space. Code: `presentation/theme/Materials.kt`.

## Tokens

| Group | Values |
|---|---|
| Colour | Background `#050505` · surfaces `#0D0D0D` / `#151515` / `#2A2A2A` · text `#F5F5F5` (warm white) · secondary `#9A9A9A` · accent `#FF4B4B` · positive `#22C55E` · negative `#E5484D` |
| Radii (`Radii`) | xs 6 (stamps) · md 8 (fields) · card 14 (sheets, strips, chips) · panel 18 (panels) · object 22 (membership card) · pill |
| Borders (`Borders`) | Hairline 0.75dp; selected 1dp |
| Elevation | Inset · Flat · Raised (8dp) · Floating (18dp) |
| Spacing (`Spacing`) | 4 · 8 · 16 · 24 · 32 · 48; screen margin 20 |
| Durations (`Durations`) | Quick 160 ms · standard 280 ms · emphasised 420 ms · data 700 ms. Physical responses use the shared spring |
| Reduced motion | `LocalReducedMotion`, read from the system animation scale. Timed animations jump straight to their end state |

Typography: the system serif (Noto Serif) for headings and figures, and the system sans (Roboto) for UI. These stand in
for the reference's Playfair/Newsreader and Inter/Manrope without bundling font files.

## Instruments (`components/Instruments.kt`)

- **RollingFigure:** the spending counter. Tabular serif digits roll to new values like an odometer, cascading from
  the right, with engraved ink.
- **MetricChip:** a recessed metric with a raised direction stamp (green arrow for in, red for out).
- **ledgerSheet:** a day's ledger rows share one subtly raised sheet, with fine separators and no card per row.
- **BalanceMeter:** a centred debt meter, green to the right (owed to you), red to the left (you owe).
- **BalancePill:** a balance in an inset pill.
- **rememberSettle:** the shared 0-to-1 entrance for charts and gauges.

## Physical elements from the asset board

- **ThermalReceipt** (`components/Receipt.kt`): warm paper in both themes, a fixed procedural speckle, a darker
  lower edge, a cut-edge highlight and a torn bottom. It holds printed content: `ReceiptHeader`, `ReceiptLine`
  (monospace ink), `ReceiptRule` (dashed) and `ReceiptBar` (printed grey bar). Used for Home's spending summary and
  the transaction detail summary. Lines print in sequence.
- **CategoryChip:** a raised rounded square with an outline icon, the tactile category container.
- **SilverBrush:** light brushed silver for selected chips and the segmented thumb.
- **Cylindrical bars:** trend bars shaded like turned metal; the active month is bright.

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
- **Tabs:** a coral indicator glides to the selected tab on the spring. Tab colours cross-fade.
- **Transaction detail:** rises 1/14 of the screen and scales from 98% as it fades in, over 420 ms; reversed when going back.
- **Group card:** rises into place while its plates settle beneath it.
- **Charts and gauges:** settle in over 700 ms. The spending figure rolls when it changes.
- **Haptics:** a light tick (`TextHandleMove`) when a button, chip, card or switch is pressed.

## Rules

- Use depth to show hierarchy, not as decoration: at most one floating panel per screen region.
- Keep the coral accent for meaning (status, review, the brand dot), never for decoration.
- Long lists stay as ledger rows; never put each transaction in its own card.
- Keep everything readable: text contrast is unchanged, and textures sit at 4% opacity or less.

## Control and chart tokens (`Pz.controls`)

Interactive controls and data graphics read their colours from `PzControls` (`theme/Materials.kt`), provided per theme by `PocketZeroTheme`. Components never hardcode a key or bar colour, so the two themes differ only in these tokens.

| Token | Dark | Light |
|---|---|---|
| `keyFill` / `keyFillPressed` (primary button) | white key, greyer when pressed | black key (#2A2A2A→#0A0A0A), darker on top when pressed (reads as sunk) |
| `selectedFill` (selected segment, selected chip) | brushed silver | solid black |
| `keyContent` | near-black text | white text |
| `disabledFill` / `disabledContent` | graphite / dim grey | #E3E3DF / #8C8C88 |
| `secondaryBorder` (secondary buttons, unselected chips) | none (bevel only) | #D6D6D1 hairline on white |
| `switchTrackOn` / `switchTrackOff` / `switchTrackDisabled` | white / inset / dimmed to 40% | black / #C2C2BD / #E0E0DC |
| `switchThumb*` | graphite knob | white knob |
| `barActive` (active or selected bar) | bright metal | near-black #050505 cylinder |
| `barInactive` | brushed graphite | silver-grey (#D5D5D0 centre) |
| `chartTrack` | inset black | #F0F0EC |
| `progressFill` / `progressTrack` | white / inset | #050505 / #E4E4E0 |

Light-mode surfaces (`LightMaterials`): white cards with a #E2E2DE hairline `outline`, shadows at half strength (`shadowScale = 0.5`), and white `smoked` overlays rather than a grey film. Light secondary and tertiary text are #5F5F5C and #8A8A86 for contrast on the off-white page.

Red and green stay semantic: spending/owing and income/owed, plus status lights. Selection checkmarks use the primary colour, not green.

Render checks: `ControlsRenderTest` draws every control in each state, and `ScreenRenderTest`/`SplitsRenderTest` write each screen in both themes to `app/build/screens/` (`name.png` dark, `name_light.png` light).


## Category colours and merchant marks

- **Category colours** (`CategoryColors`): one muted, ink-like hue per category, used for its icon everywhere (ledger
  rows, Insights, the calendar, Splits). A deeper tone on the off-white theme and a lighter one on graphite, so a
  category reads as the same colour in both. Transfers and Others stay neutral; Income uses the income colour. The
  coral accent is never a category colour, so it keeps meaning "attention". Custom categories get a stable hue from
  the same set. Charts stay monochrome.
- **Merchant marks** (`Marks`, `TransactionMark`): a recognised business shows its initial on its own brand colour
  in a raised square the size of a category chip. Only brands whose colour is well established are listed; anything
  else keeps the coloured category icon. No artwork is bundled or downloaded.
- **Payment app badge**: a small round badge for the app that reported the payment (Google Pay, PhonePe, Paytm, CRED,
  Amazon Pay), pinned to the mark's corner. Never shown for bank apps, SMS or manual entries, and left out where it
  would only repeat the brand's own mark.
