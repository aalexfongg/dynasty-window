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

// ---- Trade suggestions (TradeController.TradesResponse) ----

export type DepthStatus = 'THIN' | 'SOLID' | 'STRONG' | 'DEEP'

/** One team's depth at a position group this season. */
export interface PositionDepth {
  position: Position
  status: DepthStatus
  dedicatedSlots: number
  starterValue: number
  medianStarterValue: number
  shortfall: number
  /** The slot furthest below its league median, e.g. "RB2"; null when no slot is below. */
  weakestSlot: string | null
  startableBackups: number
  backupValue: number
  needScore: number
  depthScore: number
  /** Everyone starting at the position (FLEX included) plus half the two best startable backups. */
  roomValue: number
  /** Where the room ranks in the league, 1 = best. */
  leagueRank: number
}

/** A manager's trading tendencies across every season of the league (counts and ages, never re-priced). */
export interface ManagerProfile {
  userId: string
  seasons: number
  trades: number
  tradesPerSeason: number
  playersAcquired: number
  playersSent: number
  picksAcquired: number
  picksSent: number
  positionsAcquired: Partial<Record<Position, number>>
  positionsSent: Partial<Record<Position, number>>
  averageAgeAcquired: number | null
  averageAgeSent: number | null
  highlights: string[]
}

export interface TeamOutlook {
  rosterId: number
  teamName: string
  ownerName: string | null
  window: WindowLabel
  windowWeights: number[]
  windowStrength: number
  depth: PositionDepth[]
  /** How well this team's depth complements yours (0 for your own team). */
  fitWithYou: number
  profile: ManagerProfile | null
}

export interface TradeAsset {
  kind: 'PLAYER' | 'PICK'
  id: string
  name: string
  position: Position | null
  nflTeam: string | null
  age: number | null
  marketValue: number
}

export interface TradeImpact {
  before: number
  after: number
  changePct: number
  perSeasonChange: number[]
}

export interface TradeFairness {
  giveValue: number
  getValue: number
  premium: number
  /** Who receives the best asset (and so pays the consolidation premium). */
  bestAssetTo: 'you' | 'partner' | null
  /** Credited to the side receiving fewer players, for the roster spots it frees (0 in an even-count trade). */
  waiverCredit: number
  /** How many more players one side receives than the other. */
  rosterSpots: number
  /** Who receives fewer players and so frees the spots. */
  spotsFreedBy: 'you' | 'partner' | null
  /** What one open roster spot is worth in this league: its best free agents' market value. */
  waiverValue: number
  ratio: number
}

export interface TradeSuggestion {
  id: string
  partnerRosterId: number
  partnerTeamName: string
  partnerOwnerName: string | null
  partnerTier: WindowTier
  shape: string
  give: TradeAsset[]
  get: TradeAsset[]
  positions: Position[]
  mine: TradeImpact
  partner: TradeImpact
  fairness: TradeFairness
  partnerWindowFit: number
  profileNudge: number
  acceptance: number
  score: number
  reasons: string[]
}

export interface TradesResponse {
  leagueId: string
  leagueName: string
  seasons: number[]
  valueSource: string
  valueFormat: ValueFormat
  rosterId: number
  teams: TeamOutlook[]
  suggestions: TradeSuggestion[]
  history: { seasons: number[]; trades: number; complete: boolean; freshness: Freshness | null }
  settings: { minFairness: number; maxPremium: number; fullPremiumGap: number; minGainPct: number }
  freshness: Freshness
  sources: { league: Freshness; players: Freshness; values: Freshness }
}
