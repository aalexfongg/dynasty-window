import { useMemo, useState } from 'react'
import {
  CartesianGrid,
  Line,
  LineChart,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
  type TooltipContentProps,
} from 'recharts'
import type { ProjectionResponse, TeamProjection } from '../../api/types'
import { formatStrength, ordinal } from '../../lib/format'
import { prefersReducedMotion } from '../../lib/motion'
import { chartRows, teamKey, type ChartMetric } from '../../lib/projection'

// Emphasis chart: your line in the accent, the focused team in a second hue, everyone else in gray.
// Colors come from CSS custom properties so dark-surface values live in one place (index.css).
const COLORS = { you: 'var(--series-you)', focus: 'var(--series-focus)', rest: 'var(--series-rest)' }

/**
 * @param focused the emphasized team: the one under the pointer or keyboard focus, else the pinned one
 * @param onHover called with a team as the pointer or focus moves onto it, and null when it leaves
 * @param onPin called when a team is clicked, to keep it emphasized (null unpins)
 */
export function WindowChart({ projection, userRosterId, focused, pinned, onHover, onPin }: {
  projection: ProjectionResponse
  userRosterId?: number
  focused: number | null
  pinned: number | null
  onHover: (rosterId: number | null) => void
  onPin: (rosterId: number | null) => void
}) {
  const [metric, setMetric] = useState<ChartMetric>('strength')
  const rows = useMemo(() => chartRows(projection, metric), [projection, metric])
  // Animate the draw-in and the strength/rank morph only. Once lines are drawn, hover styling changes apply
  // instantly; otherwise Recharts replays the draw-in on every highlight.
  const [animating, setAnimating] = useState(true)
  const animate = animating && !prefersReducedMotion()
  const teamCount = projection.teams.length
  const lastIndex = projection.seasons.length - 1

  // Draw muted lines first so the emphasized ones sit on top.
  const ordered = useMemo(() => {
    const weight = (t: TeamProjection) => (t.rosterId === focused ? 2 : t.rosterId === userRosterId ? 1 : 0)
    return [...projection.teams].sort((a, b) => weight(a) - weight(b))
  }, [projection.teams, focused, userRosterId])

  const byKey = useMemo(() => new Map(projection.teams.map((t) => [teamKey(t), t])), [projection.teams])

  return (
    <section className="card chart-card" aria-labelledby="chart-heading">
      <div className="card-head">
        <div>
          <h2 id="chart-heading">Window outlook</h2>
          <p className="muted small">
            {metric === 'strength'
              ? 'Projected roster strength by season. Higher is better.'
              : 'Projected league rank by season. Up is better.'}
          </p>
        </div>
        <div className="segmented" role="group" aria-label="Chart metric">
          {(['strength', 'rank'] as const).map((m) => (
            <button
              key={m}
              type="button"
              aria-pressed={metric === m}
              className={metric === m ? 'is-active' : undefined}
              onClick={() => {
                if (m === metric) return
                setAnimating(true)
                setMetric(m)
              }}
            >
              {m === 'strength' ? 'Strength' : 'Rank'}
            </button>
          ))}
        </div>
      </div>

      <div className="chart-frame" aria-hidden="true">
        <ResponsiveContainer width="100%" height="100%">
          <LineChart
            data={rows}
            accessibilityLayer={false}
            margin={{ top: 12, right: 64, bottom: 4, left: 4 }} onMouseLeave={() => onHover(null)}>
            <CartesianGrid vertical={false} stroke="var(--grid)" />
            <XAxis
              dataKey="season"
              tickLine={false}
              axisLine={false}
              tick={{ fill: 'var(--text-secondary)', fontSize: 12 }}
              padding={{ left: 16, right: 16 }}
            />
            {metric === 'strength' ? (
              <YAxis
                key="strength"
                width={44}
                tickLine={false}
                axisLine={false}
                tick={{ fill: 'var(--text-secondary)', fontSize: 12 }}
                tickFormatter={formatStrength}
                domain={[(min: number) => Math.floor((min * 0.9) / 5000) * 5000, (max: number) => Math.ceil((max * 1.03) / 5000) * 5000]}
              />
            ) : (
              <YAxis
                key="rank"
                width={44}
                reversed
                tickLine={false}
                axisLine={false}
                tick={{ fill: 'var(--text-secondary)', fontSize: 12 }}
                domain={[1, teamCount]}
                ticks={rankTicks(teamCount)}
                tickFormatter={(v: number) => ordinal(v)}
                allowDecimals={false}
              />
            )}
            <Tooltip
              cursor={{ stroke: 'var(--grid-strong)', strokeWidth: 1 }}
              content={(props) => (
                <ChartTooltip {...props} metric={metric} byKey={byKey} focused={focused} userRosterId={userRosterId} />
              )}
            />
            {ordered.map((team) => {
              const isYou = team.rosterId === userRosterId
              const isFocus = team.rosterId === focused
              const emphasized = isYou || isFocus
              const stroke = isFocus ? COLORS.focus : isYou ? COLORS.you : COLORS.rest
              return (
                <Line
                  key={team.rosterId}
                  type="monotone"
                  dataKey={teamKey(team)}
                  name={team.teamName}
                  stroke={stroke}
                  strokeWidth={emphasized ? 3 : 1.5}
                  strokeOpacity={emphasized || focused === null ? 1 : 0.45}
                  dot={emphasized ? { r: 4, strokeWidth: 2, fill: 'var(--surface-1)' } : false}
                  activeDot={emphasized ? { r: 6, strokeWidth: 0, fill: stroke } : false}
                  isAnimationActive={animate}
                  animationDuration={900}
                  animationEasing="ease-out"
                  onAnimationEnd={() => setAnimating(false)}
                  onMouseEnter={() => onHover(team.rosterId)}
                  onClick={() => onPin(team.rosterId === pinned ? null : team.rosterId)}
                  label={
                    emphasized
                      ? (p: { x?: number | string; y?: number | string; index?: number }) =>
                          p.index === lastIndex ? (
                            <text
                              key={`label-${team.rosterId}`}
                              x={Number(p.x) + 10}
                              y={Number(p.y) + 4}
                              fill="var(--text-primary)"
                              fontSize={12}
                              fontWeight={600}
                            >
                              {isYou ? 'You' : shortName(team.teamName)}
                            </text>
                          ) : (
                            <g key={`label-${team.rosterId}-${p.index}`} />
                          )
                      : false
                  }
                />
              )
            })}
          </LineChart>
        </ResponsiveContainer>
      </div>

      <TeamFocusList
        teams={projection.teams}
        userRosterId={userRosterId}
        focused={focused}
        pinned={pinned}
        onHover={onHover}
        onPin={onPin}
      />
    </section>
  )
}

function rankTicks(n: number): number[] {
  const step = n > 10 ? 3 : 2
  const ticks = [1]
  for (let r = 1 + step; r < n; r += step) ticks.push(r)
  if (ticks[ticks.length - 1] !== n) ticks.push(n)
  return ticks
}

function shortName(name: string): string {
  return name.length > 10 ? `${name.slice(0, 9)}…` : name
}

function ChartTooltip({ active, payload, label, metric, byKey, focused, userRosterId }: TooltipContentProps & {
  metric: ChartMetric
  byKey: Map<string, TeamProjection>
  focused: number | null
  userRosterId?: number
}) {
  if (!active || !payload?.length) return null
  const entries = payload
    .map((p) => ({ team: byKey.get(String(p.dataKey)), value: Number(p.value) }))
    .filter((e): e is { team: TeamProjection; value: number } => !!e.team)
  const pick = entries.filter((e) => e.team.rosterId === focused || e.team.rosterId === userRosterId)
  // With nothing emphasized, show the top three that season.
  const shown = pick.length
    ? pick
    : [...entries].sort((a, b) => (metric === 'rank' ? a.value - b.value : b.value - a.value)).slice(0, 3)
  return (
    <div className="chart-tooltip glass">
      <strong>{label}</strong>
      <ul>
        {shown.map(({ team, value }) => (
          <li key={team.rosterId}>
            <span
              className="swatch"
              style={{
                background:
                  team.rosterId === focused ? COLORS.focus : team.rosterId === userRosterId ? COLORS.you : COLORS.rest,
              }}
            />
            <span className="tooltip-name">{team.rosterId === userRosterId ? `${team.teamName} (you)` : team.teamName}</span>
            <span className="tooltip-value">{metric === 'rank' ? ordinal(value) : formatStrength(value)}</span>
          </li>
        ))}
      </ul>
    </div>
  )
}

/**
 * The chart's legend and keyboard equivalent: one button per team. Hover or focus highlights its line;
 * click pins the highlight so it survives moving the pointer away.
 */
function TeamFocusList({ teams, userRosterId, focused, pinned, onHover, onPin }: {
  teams: TeamProjection[]
  userRosterId?: number
  focused: number | null
  pinned: number | null
  onHover: (rosterId: number | null) => void
  onPin: (rosterId: number | null) => void
}) {
  return (
    <ul className="focus-list" aria-label="Highlight a team on the chart">
      {teams.map((team) => {
        const isYou = team.rosterId === userRosterId
        const isFocus = team.rosterId === focused
        const isPinned = team.rosterId === pinned
        return (
          <li key={team.rosterId}>
            <button
              type="button"
              className={`focus-chip${isFocus ? ' is-focus' : ''}${isYou ? ' is-you' : ''}`}
              aria-pressed={isPinned}
              onMouseEnter={() => onHover(team.rosterId)}
              onMouseLeave={() => onHover(null)}
              onFocus={() => onHover(team.rosterId)}
              onBlur={() => onHover(null)}
              onClick={() => onPin(isPinned ? null : team.rosterId)}
            >
              <span
                className="swatch"
                style={{ background: isFocus ? COLORS.focus : isYou ? COLORS.you : COLORS.rest }}
                aria-hidden="true"
              />
              {isYou ? `${team.teamName} (you)` : team.teamName}
            </button>
          </li>
        )
      })}
    </ul>
  )
}
