# Frontend design direction (phase 4)

A short brief for the league picker and window projector pages. It takes cues from how good sports apps feel,
Sleeper in particular, without borrowing any product's branding, logos, colors, or exact layouts.

## Feel

- **Dark first, mobile first.** Most dynasty managers check their league on a phone. Design at 375 px wide, then
  let the layout open up to two columns on tablets and desktops. A near-black background with slightly lighter
  surfaces, one accent color for "you", and four window colors (Contender, Fringe, Retool, Rebuild) that pass
  contrast checks on dark surfaces and are never the only way information is shown (labels always appear as text).
- **Sports-app energy, not a spreadsheet.** Big rank numbers, team avatars or initials in rounded tiles, short
  labels in pill badges, and data that animates into place.
- **Your team first.** The signed-in manager's team is pinned and highlighted everywhere; league-mates follow.

## Pages

1. **League picker.** Username field with inline validation, then the user's leagues as cards (name, team count,
   1QB or superflex, dynasty badge). Dynasty leagues first. Remember the last username and league in local storage.
2. **Window projector.**
   - Top: a hero card for the user's team with its label ("Contender (closing window)"), this season's rank, and the
     reasons from `window.reasons` as a short list.
   - Chart: every team's strength across the three seasons (`teams[].seasons[].strength`), one line per team, the
     user's line bold and the rest muted. Tap or hover a line to highlight it and show a tooltip; a toggle switches
     between strength and rank (ranks plot inverted so up is better).
   - Table: rank, team, label badge, and strength per season with a small up or down rank delta. On phones it
     collapses into stacked cards; on wider screens it is a sortable table with a sticky header.
   - Team detail: tapping a team opens a bottom sheet (side panel on desktop) with that season's optimal lineup
     (`starters`), bench, and counted picks, and a season switcher.
   - Footer: "Values from FantasyCalc" credit and data age from `freshness`. When `freshness.stale` is true, show a
     calm banner ("Showing values from 26 hours ago; FantasyCalc is unavailable"). When `valueFormat.approximations`
     is non-empty, show it as an info notice.

## Techniques to use

| Technique | Where | Notes |
|---|---|---|
| Skeleton loaders | Every page while data loads | Shimmering placeholders shaped like the real cards, table rows and chart, instead of spinners |
| Animated charts | Projector chart | Lines draw in on load and morph when toggling strength/rank (Recharts or visx) |
| Glass cards | Hero card, bottom sheet | Translucent surface with `backdrop-filter: blur()`, a subtle border and soft shadow; solid fallback where unsupported |
| View Transitions API | League picker to projector, opening team detail | Shared-element transition from the league card to the page header |
| Bottom sheet | Team detail on phones | Drag to dismiss, snaps to half and full height |
| Container queries | Cards and table | Components adapt to their container, not just the viewport |
| Responsive table | Projector table | Cards on narrow screens, sticky header and first column on wide ones |
| Optimistic, cached data | All fetches | TanStack Query: cache per league, show cached data instantly, refetch in the background |
| Micro-interactions | Buttons, badges, toggles | Short spring animations on press and change |
| Reduced motion | Everywhere | Respect `prefers-reduced-motion`: no draw-in or shimmer, instant transitions |

## Accessibility and quality bars

- Keyboard reachable chart (a focusable list of teams that highlights lines) and a data table equivalent.
- WCAG AA contrast on dark surfaces; window colors paired with text labels.
- Lighthouse performance and accessibility scores of 90+ on mobile.
- Component tests with Vitest and Testing Library; a Playwright smoke test for picker to projector.
