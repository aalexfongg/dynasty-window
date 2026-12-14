import { describe, expect, it } from 'vitest'
import { currentAgeSeconds, describeFormat, formatAge, formatStrength, initials, ordinal } from './format'

describe('ordinal', () => {
  it.each([
    [1, '1st'],
    [2, '2nd'],
    [3, '3rd'],
    [4, '4th'],
    [11, '11th'],
    [12, '12th'],
    [13, '13th'],
    [21, '21st'],
    [22, '22nd'],
  ])('%i -> %s', (n, expected) => expect(ordinal(n)).toBe(expected))
})

describe('formatAge', () => {
  it.each([
    [0, 'just now'],
    [59, 'just now'],
    [60, '1 minute ago'],
    [5 * 60, '5 minutes ago'],
    [3600, '1 hour ago'],
    [26 * 3600, '26 hours ago'],
    [3 * 86400, '3 days ago'],
  ])('%i seconds -> %s', (s, expected) => expect(formatAge(s)).toBe(expected))
})

describe('currentAgeSeconds', () => {
  it('grows while the page stays open', () => {
    const asOf = '2026-12-14T12:00:00Z'
    const tenMinutesLater = Date.parse(asOf) + 600_000
    expect(currentAgeSeconds({ asOf, ageSeconds: 60, stale: false }, tenMinutesLater)).toBe(600)
  })

  it("never reports younger than the server's figure", () => {
    const asOf = '2026-12-14T12:00:00Z'
    expect(currentAgeSeconds({ asOf, ageSeconds: 90_000, stale: true }, Date.parse(asOf))).toBe(90_000)
  })
})

describe('formatStrength', () => {
  it('abbreviates large sums', () => {
    expect(formatStrength(45965)).toBe('46k')
    expect(formatStrength(28400)).toBe('28.4k')
    expect(formatStrength(950)).toBe('950')
  })
})

describe('describeFormat', () => {
  it('names QB format, size and reception scoring', () => {
    expect(describeFormat({ numQbs: 2, numTeams: 12, ppr: 1, approximations: [] })).toBe('Superflex · 12 teams · PPR')
    expect(describeFormat({ numQbs: 1, numTeams: 10, ppr: 0.5, approximations: [] })).toBe('1QB · 10 teams · Half PPR')
    expect(describeFormat({ numQbs: 1, numTeams: 14, ppr: 0, approximations: [] })).toBe('1QB · 14 teams · Standard')
  })
})

describe('initials', () => {
  it('uses the first letters of two words, or the team number', () => {
    expect(initials('Gridiron Gurus')).toBe('GG')
    expect(initials('Team 14')).toBe('14')
    expect(initials('Dynasty')).toBe('DY')
    expect(initials('  ')).toBe('?')
  })
})
