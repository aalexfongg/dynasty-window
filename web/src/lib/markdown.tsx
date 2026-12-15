import { Fragment, type ReactNode } from 'react'

/** A tiny, safe Markdown subset for answers: paragraphs, "- " bullet lists and **bold**. No HTML is injected. */
export function renderMarkdown(text: string): ReactNode {
  const out: ReactNode[] = []
  text
    .trim()
    .split(/\n{2,}/)
    .forEach((block, i) => {
      // Group consecutive bullet lines into a list and other lines into a paragraph.
      let run: { list: boolean; lines: string[] } | null = null
      const runs: { list: boolean; lines: string[] }[] = []
      for (const line of block.split('\n')) {
        const list = /^\s*[-*] /.test(line)
        if (!run || run.list !== list) runs.push((run = { list, lines: [] }))
        run.lines.push(list ? line.replace(/^\s*[-*] /, '') : line.replace(/^#+\s*/, ''))
      }
      runs.forEach((r, j) =>
        out.push(
          r.list ? (
            <ul key={`${i}-${j}`}>
              {r.lines.map((l, k) => (
                <li key={k}>{inline(l)}</li>
              ))}
            </ul>
          ) : (
            <p key={`${i}-${j}`}>
              {r.lines.map((l, k) => (
                <Fragment key={k}>
                  {k > 0 && <br />}
                  {inline(l)}
                </Fragment>
              ))}
            </p>
          ),
        ),
      )
    })
  return out
}

function inline(text: string): ReactNode[] {
  return text.split(/(\*\*[^*]+\*\*)/g).map((part, i) =>
    part.startsWith('**') && part.endsWith('**') && part.length > 4 ? <strong key={i}>{part.slice(2, -2)}</strong> : part,
  )
}
