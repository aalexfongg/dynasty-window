import { describe, expect, it } from 'vitest'
import { SseParser } from './sse'

describe('SseParser', () => {
  it('parses events split across chunks', () => {
    const parser = new SseParser()
    expect(parser.push('data: {"type":"te')).toEqual([])
    expect(parser.push('xt","text":"Hi"}\n\ndata: {"type":"done"}')).toEqual([{ type: 'text', text: 'Hi' }])
    expect(parser.push('\n\n')).toEqual([{ type: 'done' }])
  })

  it('handles CRLF, comments and bad JSON', () => {
    const parser = new SseParser()
    expect(parser.push(': keep-alive\r\n\r\ndata: nope\r\n\r\ndata: {"a":1}\r\n\r\n')).toEqual([{ a: 1 }])
  })
})
