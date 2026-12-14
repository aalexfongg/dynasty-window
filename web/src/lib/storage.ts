// The last username and league, so a returning manager lands back where they were.
// Storage can be unavailable (private mode, blocked cookies), so every access is best-effort.

const KEY = 'dynasty-window:last'

export interface LastVisit {
  username?: string
  userId?: string
  leagueId?: string
  leagueName?: string
}

export function loadLastVisit(): LastVisit {
  try {
    const raw = localStorage.getItem(KEY)
    if (!raw) return {}
    const parsed: unknown = JSON.parse(raw)
    return parsed && typeof parsed === 'object' ? (parsed as LastVisit) : {}
  } catch {
    return {}
  }
}

export function saveLastVisit(update: LastVisit): void {
  try {
    localStorage.setItem(KEY, JSON.stringify({ ...loadLastVisit(), ...update }))
  } catch {
    // Ignore: remembering the last league is a convenience.
  }
}
