/** Returns a message when the username can't be valid, so we don't send a request that is sure to 404. */
export function validateUsername(raw: string): string | null {
  const value = raw.trim()
  if (!value) return 'Enter your Sleeper username.'
  if (/\s/.test(value)) return "Sleeper usernames don't contain spaces."
  if (value.length > 40) return 'That is longer than any Sleeper username.'
  if (/[/?#%\\]/.test(value)) return 'Usernames only use letters, numbers and underscores.'
  return null
}
