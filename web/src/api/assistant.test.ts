import { describe, expect, it } from 'vitest'
import { bodyHashHeader } from './assistant'

describe('bodyHashHeader', () => {
  it('sends the SHA-256 of the body, which Lambda needs for POSTs signed by CloudFront', async () => {
    // echo -n '{"a":1}' | sha256sum
    expect(await bodyHashHeader('{"a":1}')).toEqual({
      'x-amz-content-sha256': '015abd7f5cc57a2dd94b7590f04ad8084273905ee33ec5cebeae62276a97f862',
    })
  })
})
