// Response types for the Spring Boot API. They mirror the Java records in
// api/src/main/java/com/dynastywindow/web and .../domain, which are the contract.

/** How old the data in a response is. `stale` means the source was down and a cached copy was served. */
export interface Freshness {
  asOf: string
  ageSeconds: number
  stale: boolean
}

export interface UserAccount {
  userId: string
  username: string
  displayName: string
}

export type LeagueStatus = 'PRE_DRAFT' | 'DRAFTING' | 'IN_SEASON' | 'COMPLETE' | 'UNKNOWN'

export interface LeagueSummary {
  leagueId: string
  name: string
  season: number
  status: LeagueStatus
  dynasty: boolean
  totalRosters: number
  superflex: boolean
}

export interface UserLeaguesResponse {
  user: UserAccount
  season: number
  leagues: LeagueSummary[]
  freshness: Freshness
}

/** The market a value source was asked about; non-empty `approximations` must be shown as a notice. */
export interface ValueFormat {
  numQbs: number
  numTeams: number
  ppr: number
  approximations: string[]
}

export type WindowTier = 'CONTENDER' | 'FRINGE' | 'RETOOL' | 'REBUILD'
export type WindowTrend = 'RISING' | 'STEADY' | 'FALLING'
export type Position = 'QB' | 'RB' | 'WR' | 'TE' | 'K' | 'DEF' | 'DL' | 'LB' | 'DB' | 'OTHER'
export type PickTier = 'EARLY' | 'MID' | 'LATE' | 'UNKNOWN'

export interface WindowLabel {
  tier: WindowTier
  trend: WindowTrend
  label: string
  reasons: string[]
}

export interface ProjectedPlayer {
  playerId: string
  name: string
  position: Position
  nflTeam: string | null
  age: number | null
  marketValue: number
  projectedValue: number
}

export interface LineupSpot {
  slot: string
  player: ProjectedPlayer | null
}

export interface ValuedPick {
  season: number
  round: number
  originalRosterId: number
  tier: PickTier
  value: number
  label: string
}

export interface SeasonProjection {
  season: number
  yearOffset: number
  strength: number
  rank: number
  tier: WindowTier
  starterValue: number
  benchValue: number
  pickValue: number
  averageStarterAge: number | null
  starters: LineupSpot[]
  bench: ProjectedPlayer[]
  picks: ValuedPick[]
}

export interface TeamProjection {
  rosterId: number
  ownerId: string | null
  ownerName: string | null
  teamName: string
  window: WindowLabel
  seasons: SeasonProjection[]
}

export interface ProjectionResponse {
  leagueId: string
  leagueName: string
  seasons: number[]
  valueSource: string
  valueFormat: ValueFormat
  weights: { starters: number; bench: number; picks: number }
  teams: TeamProjection[]
  freshness: Freshness
  sources: { league: Freshness; players: Freshness; values: Freshness }
}

/** RFC 9457 problem response from ApiExceptionHandler. */
export interface ProblemDetail {
  title?: string
  detail?: string
  status?: number
  source?: string
}
