import { useEffect, useRef, useState, type CSSProperties, type PointerEvent, type ReactNode } from 'react'

type Snap = 'half' | 'full'

// Drag distances (px) that change the snap point. Small drags spring back.
const EXPAND_THRESHOLD = 60
const COLLAPSE_THRESHOLD = 90

/**
 * A modal bottom sheet on phones (drag the handle to snap between half and full height, or down to dismiss)
 * that becomes a side panel on wide screens via CSS. Escape and the backdrop close it, and focus returns to
 * whatever opened it.
 */
export function BottomSheet({ open, ...props }: SheetProps & { open: boolean }) {
  // Mounting the panel only while open gives every opening fresh state (half height, no drag).
  return open ? <SheetPanel {...props} /> : null
}

interface SheetProps {
  onClose: () => void
  title: ReactNode
  children: ReactNode
  headerExtra?: ReactNode
  /** Where the sheet opens on phones. Chat opens at full height so its input stays on screen. */
  initialSnap?: Snap
  className?: string
}

function SheetPanel({ onClose, title, children, headerExtra, initialSnap = 'half', className = '' }: SheetProps) {
  const [snap, setSnap] = useState<Snap>(initialSnap)
  const [drag, setDrag] = useState<number | null>(null)
  const start = useRef<number | null>(null)
  // A drag ends with a click on the handle; this stops that click from toggling the snap again.
  const dragged = useRef(false)
  const sheetRef = useRef<HTMLDivElement>(null)
  const returnFocus = useRef<HTMLElement | null>(null)
  // Callers often pass a new onClose each render; the open/close effect below must run only once.
  const onCloseRef = useRef(onClose)
  useEffect(() => {
    onCloseRef.current = onClose
  })

  useEffect(() => {
    returnFocus.current = document.activeElement as HTMLElement | null
    sheetRef.current?.focus()
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onCloseRef.current()
    }
    document.addEventListener('keydown', onKey)
    const overflow = document.body.style.overflow
    document.body.style.overflow = 'hidden'
    return () => {
      document.removeEventListener('keydown', onKey)
      document.body.style.overflow = overflow
      returnFocus.current?.focus?.()
    }
  }, [])

  const onPointerDown = (e: PointerEvent<HTMLDivElement>) => {
    start.current = e.clientY
    dragged.current = false
    setDrag(0)
    e.currentTarget.setPointerCapture?.(e.pointerId)
  }
  const onPointerMove = (e: PointerEvent<HTMLDivElement>) => {
    if (start.current === null) return
    const dy = e.clientY - start.current
    if (Math.abs(dy) > 6) dragged.current = true
    // Resist dragging up past full height.
    setDrag(snap === 'full' && dy < 0 ? dy / 4 : dy)
  }
  const onPointerUp = () => {
    const dy = drag ?? 0
    start.current = null
    setDrag(null)
    if (dy < -EXPAND_THRESHOLD) setSnap('full')
    else if (dy > COLLAPSE_THRESHOLD) {
      if (snap === 'full') setSnap('half')
      else onClose()
    }
  }

  return (
    <div className="sheet-root">
      <div className="sheet-backdrop" onClick={onClose} aria-hidden="true" />
      <div
        ref={sheetRef}
        className={`sheet glass sheet-${snap}${drag !== null ? ' sheet-dragging' : ''}${className ? ` ${className}` : ''}`}
        style={drag !== null ? ({ '--drag': `${drag}px` } as CSSProperties) : undefined}
        role="dialog"
        aria-modal="true"
        aria-labelledby="sheet-title"
        tabIndex={-1}
      >
        <div
          className="sheet-grip"
          onPointerDown={onPointerDown}
          onPointerMove={onPointerMove}
          onPointerUp={onPointerUp}
          onPointerCancel={onPointerUp}
        >
          <button
            type="button"
            className="sheet-handle"
            aria-label={snap === 'half' ? 'Expand' : 'Collapse'}
            onClick={() => {
              if (!dragged.current) setSnap(snap === 'half' ? 'full' : 'half')
            }}
          />
        </div>
        <header className="sheet-header">
          <h2 id="sheet-title" className="sheet-title">
            {title}
          </h2>
          <button type="button" className="icon-button" onClick={onClose} aria-label="Close">
            ×
          </button>
        </header>
        {headerExtra}
        <div className="sheet-body">{children}</div>
      </div>
    </div>
  )
}
