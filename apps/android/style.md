# OpenClaw Android UI Style Guide

Scope: all native Android UI in `apps/android` (Jetpack Compose).
Goal: one coherent visual system across onboarding, settings, and future screens.

## 1. Design Direction

- Clean, quiet surfaces.
- Strong readability first.
- One clear primary action per screen state.
- Progressive disclosure for advanced controls.
- Predictable flows: validate early, fail clearly.

## 2. Style Baseline

The Android app shares the Control UI theme families, color modes, and accent colors,
but keeps native geometry: compact spacing, phone-sized touch targets, and the
existing sidebar shell. Do not copy the Control UI web layout.

Baseline traits for the Claw family:

- Dark canvas with a slight blue cast; panels barely lighter than the canvas.
- Red accent for the current page, the selected state, and the primary action.
- Hairline borders and layered surfaces for structure; near-zero shadow.
- Medium/semibold typography (no thin text).
- Divider-and-spacing layout over card nesting.

## 3. Core Tokens

These are the Claw family's shared Control UI tokens. Other families and custom
accents use the same semantic roles; components must not hardcode Claw colors.

New local settings start in Dark mode. Gateway appearance settings can select Light
or System mode; System follows the device. Keep geometry consistent across modes
and families.

Dark:

- Canvas: `#0E1015`
- Card surface: `#161920`
- Elevated surface: `#191C24`
- Pressed/hover surface: `#1F2330`
- Border: `#1E2028`
- Border strong: `#2E3040`
- Text strong: `#F4F4F5`
- Text body: `#BCBCC0`
- Text muted: `#8B8B94`
- Accent: `#FF5C5C`
- Accent soft: accent at about 10 percent opacity
- Primary button: `#D13C3C`
- Secondary accent: `#14B8A6`
- Success `#22C55E`, warning `#F59E0B`, danger `#F87171`

Light:

- Canvas `#F7F7F9`, surface `#FFFFFF`, pressed `#EFEFF3`
- Border `#E4E4EA`, border strong `#CFCFD8`
- Text `#101014` / `#52525B` / `#787885`
- Accent and primary button `#C23434`, secondary accent `#0F8F81`
- Success `#15803D`, warning `#B45309`, danger `#B91C1C`

Rules:

- Do not introduce per-screen colors when a theme token fits.
- Soft status and accent fills are alpha-based so one token composites over canvas,
  card, and row surfaces.
- Do not rely on the Material default color roles. `ClawTheme.kt` maps every token
  into `MaterialTheme`, including the container roles Material uses for selection.

### Derived roles

`ClawRoles.kt` derives these from the active palette, so they work in every theme family.
New shared components use them; older screens move over one at a time.

- `fill`: text at 7% in Dark and 6% in Light. Selected rows, neutral buttons, and the
  sent message bubble. Red stays for unread, one primary action, and danger.
- `hairline`: text at 9%, or the family's `border` where that is stronger. Card edges and
  dividers.
- `hairlineStrong`: text at 15%, or `borderStrong` where that is stronger. Composer,
  chips, and pills.
- `hairlineOn(background)` and `hairlineStrongOn(background)`: the same rules for lines
  drawn on something other than `surface`, such as the canvas or a sheet.
- `captionColor`: `textSubtle` where it reaches 4.5:1 on `surfaceRaised`, otherwise
  `textMuted`. Use it on `canvas`, `surface`, and `surfaceRaised`.
- `captionColorOn(background)` and `statusColorOn(tone, background)`: the caption, or a
  warning or danger tone, where it reaches 4.5:1 on that exact background, otherwise
  `text`. Use them for text on top of `fill`, and pass `fill` composited over the surface
  behind it. `rowBackground(surface, selected)` does that for rows.
- `drawerScrim`: 50% in Dark, 32% in Light. `sheetScrim`: 62% in Dark, 42% in Light.

Archive can be undone, so it is neutral. Only permanent actions such as Delete use `danger`.

## 4. Typography

Primary type family: Manrope (`400/500/600/700`).

Scale (`ClawTheme.type`):

- `display`: `22sp / 28sp`, bold — the page name, once per screen
- `title`: `17sp / 22sp`, semibold — panel and sheet titles
- `section`: `14sp / 18sp`, semibold — group headings and row titles
- `body`: `14sp / 19sp`, medium
- `label`: `14sp / 18sp`, semibold — buttons and chips
- `caption`: `12sp / 16sp`, medium — secondary and helper copy
- `captionSmall`: `11sp / 14sp`, medium, `0.4sp` tracking — eyebrows and status text
- `mono`: `13sp / 18sp` — commands, setup codes, endpoint-like values
- `row`: `16sp / 22sp`, medium — titles in shared session, sheet, and grouped rows
- `rowCaption`: `13sp / 18sp`, medium — second lines and times in those rows
- `reading`: `16sp / 25sp`, regular — assistant replies and long text
- `sectionQuiet`: `13sp / 18sp`, semibold, sentence case — labels above grouped content

Use `tabularNumerals()` for times, counts, and table figures. Manrope's default digits
vary in width.

Use the shared scale for screen typography. The compact chat composer is a deliberate
exception: its input uses `16sp / 22sp` for readable editing without expanding the
toolbar. Add other recurring sizes to the scale instead of overriding each screen.
Hard rule: avoid ultra-thin weights on light backgrounds.

## 5. Layout And Spacing

- Respect safe drawing insets.
- Keep content hierarchy mostly via spacing + dividers.
- Spacing scale (`ClawTheme.spacing`), all multiples of 4:
  `xxxs 4`, `xxs 8`, `xs 12`, `sm 16`, `md 20`, `lg 24`, `xl 32`, `xxl 40`.
- Page gutter on phones is `sm` (16dp) horizontally and `xxs` (8dp) vertically. Use a
  wider gutter only when a screen has a stronger local constraint.
- Touch target and visible shape are separate sizes. Every control keeps a `touchTarget`
  (48dp) hit area and ripple; what it paints inside is smaller: `control` 36dp for
  capsules and segments, `iconSlot` 32dp for a bordered icon circle, `icon` 18dp for a
  bare glyph. Never grow the painted shape to reach the target.
- `row` (48dp) is the minimum height for a full-width list or detail row.
- Shared v3 components paint `iconV3` 20dp glyphs, `iconChevron` 16dp chevrons,
  `iconLarge` 24dp Talk controls, and `dock` 44dp drawer footer controls.
- Radius scale (`ClawTheme.radii`): `row 6`, `control 10`, `button 10`, `panel 12`,
  `sheet 16`, `pill 18`. `pill` is full-round for a `control`-height capsule only;
  taller surfaces use `panel`. Shared v3 components add `rowHighlight 12`, `group 16` for
  grouped cards and bubbles, and `sheetV3 24` for sheets, the drawer edge, and the open
  composer.
- Panels are a flat surface plus a 1dp border. Do not add tonal or shadow elevation,
  and do not nest a panel inside a panel.
- One emphasis zone per screen. Prefer a divider or whitespace over another card.
- Prefer one bordered list over a grid of cards for status and reference data.

## 6. Buttons And Actions

- Primary action: filled accent button, visually dominant.
- Secondary action: lower emphasis (outlined/text/surface button).
- Icon-only buttons must remain legible and keep a 48dp target. `ClawIconButton` paints
  a 32dp bordered circle inside it; `ClawPlainIconButton` paints only the 18dp glyph.
- `ClawDesignTheme` holds Material's own minimum interactive size at 48dp so Material
  controls and Claw controls agree on one floor.
- Back buttons in action rows use the shared icon-button primitives and retain the
  same 48dp target.

### Icons

Use `ClawIcons` through `ClawIcon`. The paths sit on a 24-unit grid, and `ClawIcon` scales
the stroke (`40 / size`) so it paints at 1.67dp at every size. Do not mix in filled
Material icons or emoji.

### Shared v3 components

- `ClawTopBar`: 56dp, no divider by default. `ClawCircleIconButton` paints a 36dp circle
  inside a 48dp target. Describe a status dot in words with `dotDescription`.
- `ClawSessionRow`: one line at rest. A second line appears only for live work, something
  that needs you, a failure, or an outside channel. The status slot shows work, then
  attention, then failure, then unread. Pass every long-press action as an accessibility
  action too. Pass the color painted behind the row as `surface` so its text stays readable
  when selected.
- `ClawGroupedCard`: a `surface` card with 52dp rows and dividers that start at the text.
- `ClawSheetContainer`, `ClawFilterSheet`, `ClawActionSheet`: open them through
  `rememberClawSheetController()`, which keeps the sheet clear of a hinge. Order actions as
  everyday, organizing, then Archive and Delete. Header actions move below the title when
  long labels or large text would squeeze it.
- `ClawCapsuleComposerChrome`, `ClawActivityPillStrip`, `ClawJumpToLatestPill`: the frame
  around the chat composer. The caller owns the field and its state. Opening first drops the
  controls below the field, then widens the field and reveals the options; closing reverses
  that, so the field never crosses a control.

Callers pass localized labels; these components contain no copy of their own.

### Motion

`ClawMotion` holds the durations: drawer and sheets 320ms, expansion 240ms, all on
`StandardEasing` with no overshoot. Get specs from `rememberClawMotionSpec`, which switches
to an instant change when system animations are off. Material does not expose the timing of
its modal sheet, so `ClawSheetContainer` keeps Material's own sheet motion.

- Collapsible sections use `ClawExpandable`. It clips only while moving, so a row dragged out
  of an open section stays visible.
- Lists that reorder use `animateItem` with `ClawMotion.itemSpec` and stable keys. The spec is
  null when system animations are off, which skips the animation.
- Disclosures inside the chat transcript use `ClawReveal`: full height at once with a fade,
  and an instant close. Animating height there leaves blank space in the reversed list.
- Open and close the drawer with `DrawerState.moveTo` and the shared drawer spec.
- Secondary routes and the command palette preview system Back through
  `rememberPredictiveBackPreview`. Back always closes a moving or open drawer first.
- A swipe on a table or code block opens the drawer only when that block was already at its
  leading edge when the finger went down.
- Threads refreshes with `PullToRefreshBox`, a `surfaceRaised` indicator, and a matching
  TalkBack action.

### Haptics

Use `rememberClawHaptics`: `commit` for pin, archive, and accepted sends, only after the
action succeeds and never when it is rejected; `select` for a changed filter. Long-press
menus already get feedback from `combinedClickable`. Never add haptics to scrolling,
pulling, or a tap that changes nothing.

### Launch

The system splash uses the canvas color of the chosen appearance and stays up until the first
screen is ready, for at most 1.5 seconds. Do not draw a separate startup screen. Splash colors
in `res/values*/colors.xml` must match the `canvas` token.

## 7. Inputs And Forms

- Always show explicit label or clear context title.
- Keep helper copy short and actionable.
- Validate before advancing steps.
- Prefer immediate inline errors over hidden failure states.
- Keep optional advanced fields explicit (`Manual`, `Advanced`, etc.).

## 8. Progress And Multi-Step Flows

- Use clear step count (`Step X of N`).
- Use labeled progress rail/indicator when steps are discrete.
- Keep navigation predictable: back/next behavior should never surprise.

## 9. Accessibility

- Minimum practical touch target: `48dp`, even where the painted shape is smaller.
- Do not rely on color alone for status.
- Preserve high contrast for all text tiers.
- Add meaningful `contentDescription` for icon-only controls.

## 10. Architecture Rules

- Durable UI state in `MainViewModel`.
- Composables: state in, callbacks out.
- No business/network logic in composables.
- Keep side effects explicit (`LaunchedEffect`, activity result APIs).

## 11. Source Of Truth

Tokens and shared components:

- `app/src/main/java/ai/openclaw/app/ui/design/ClawTheme.kt` (palette, spacing, radii,
  type, and the Material color-scheme bridge)
- `app/src/main/java/ai/openclaw/app/ui/design/ClawSurfaces.kt`
- `app/src/main/java/ai/openclaw/app/ui/design/ClawComponents.kt`
- `app/src/main/java/ai/openclaw/app/ui/design/ClawNavigation.kt`
- `app/src/main/java/ai/openclaw/app/ui/design/ClawRoles.kt`, `ClawMotion.kt`, and
  `ClawHaptics.kt`
- `app/src/main/java/ai/openclaw/app/ui/design/ClawIcons.kt` and `ClawControls.kt`
- `app/src/main/java/ai/openclaw/app/ui/design/ClawTopBar.kt`
- `app/src/main/java/ai/openclaw/app/ui/design/ClawSessionRow.kt`
- `app/src/main/java/ai/openclaw/app/ui/design/ClawGroupedCard.kt`
- `app/src/main/java/ai/openclaw/app/ui/design/ClawSheets.kt`
- `app/src/main/java/ai/openclaw/app/ui/design/ClawCapsuleComposerChrome.kt`

Shell and screens:

- `app/src/main/java/ai/openclaw/app/ui/SidebarShell.kt`
- `app/src/main/java/ai/openclaw/app/ui/SidebarContent.kt`
- `app/src/main/java/ai/openclaw/app/ui/ShellScreen.kt`
- `app/src/main/java/ai/openclaw/app/ui/PredictiveBack.kt`
- `app/src/main/java/ai/openclaw/app/ui/SettingsScreens.kt`
- `app/src/main/java/ai/openclaw/app/ui/OnboardingFlow.kt`
- `app/src/main/java/ai/openclaw/app/MainViewModel.kt`

If style and implementation diverge, update both in the same change.
