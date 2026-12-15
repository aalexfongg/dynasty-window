/**
 * Splits a server-sent event stream into the JSON payloads of its `data:` lines. Chunks from the network
 * can end anywhere, so the parser keeps the unfinished tail until the rest arrives.
 */
export class SseParser {
  private buffer = ''

  /** Feeds a chunk of text and returns every event completed by it. */
  push(chunk: string): unknown[] {
    this.buffer += chunk.replace(/\r\n/g, '\n')
    const events: unknown[] = []
    let end: number
    while ((end = this.buffer.indexOf('\n\n')) !== -1) {
      const block = this.buffer.slice(0, end)
      this.buffer = this.buffer.slice(end + 2)
      const data = block
        .split('\n')
        .filter((line) => line.startsWith('data:'))
        .map((line) => line.slice(5).replace(/^ /, ''))
        .join('\n')
      if (!data) continue
      try {
        events.push(JSON.parse(data))
      } catch {
        // Not JSON: skip it rather than break the whole answer.
      }
    }
    return events
  }
}
