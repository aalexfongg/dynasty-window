import { render } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { renderMarkdown } from './markdown'

describe('renderMarkdown', () => {
  it('renders paragraphs, lists and bold without injecting HTML', () => {
    const { container } = render(
      <div>{renderMarkdown('Trade **Stevenson** to Team 10.\n\nOptions:\n- Team 10 <b>x</b>\n- Team 7')}</div>,
    )
    expect(container.querySelectorAll('p')).toHaveLength(2)
    expect(container.querySelector('strong')?.textContent).toBe('Stevenson')
    expect([...container.querySelectorAll('li')].map((li) => li.textContent)).toEqual(['Team 10 <b>x</b>', 'Team 7'])
    expect(container.querySelector('b')).toBeNull()
  })
})
