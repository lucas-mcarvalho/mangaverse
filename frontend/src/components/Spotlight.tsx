import { ChevronLeft, ChevronRight, Pause, Play } from 'lucide-react'
import { useEffect, useRef, useState, type ReactNode } from 'react'
import { Link } from 'react-router'
import { Cover } from './ui'

export interface Slide {
  title: string
  coverUrl: string | null
  to: string
  label: string
  details?: ReactNode
  actions: ReactNode
}

export function Spotlight({ slides, label, auto = false }: { slides: Slide[]; label: string; auto?: boolean }) {
  const [position, setPosition] = useState(0)
  const [paused, setPaused] = useState(() => window.matchMedia('(prefers-reduced-motion: reduce)').matches)
  const [hover, setHover] = useState(false)
  const start = useRef<{ x: number; y: number } | null>(null)
  const count = slides.length
  const index = Math.min(position, count - 1)
  const current = slides[index]

  useEffect(() => {
    if (!auto || paused || hover || count < 2) return
    const id = window.setInterval(() => {
      if (!document.hidden) setPosition(i => (i + 1) % count)
    }, 8000)
    return () => window.clearInterval(id)
  }, [auto, paused, hover, count])

  if (!current) return null
  function select(next: number) {
    setPaused(true)
    setPosition((next + count) % count)
  }
  return (
    <section className="spotlight ink-panel" aria-label={label} aria-roledescription="carrossel"
      onMouseEnter={() => setHover(true)} onMouseLeave={() => setHover(false)}
      onFocus={e => { if (e.target.matches(':focus-visible')) setPaused(true) }}
      onKeyDown={e => {
        if (e.key === 'ArrowRight') select(index + 1)
        if (e.key === 'ArrowLeft') select(index - 1)
      }}
      onTouchStart={e => {
        const t = e.touches[0]
        start.current = e.touches.length === 1 ? { x: t.clientX, y: t.clientY } : null
      }}
      onTouchEnd={e => {
        if (!start.current) return
        const dx = e.changedTouches[0].clientX - start.current.x
        const dy = e.changedTouches[0].clientY - start.current.y
        if (Math.abs(dx) > Math.max(48, Math.abs(dy) * 1.5)) select(index + (dx < 0 ? 1 : -1))
        start.current = null
      }}>
      <div aria-live={auto && !paused ? 'off' : 'polite'} aria-atomic="true">
        <div key={current.to} className="spotlight-body">
          <div className="spotlight-copy">
            <p className="kicker">{current.label}</p>
            <h2><Link to={current.to}>{current.title}</Link></h2>
            {current.details}
          </div>
          <Link className="spotlight-art" to={current.to} tabIndex={-1} aria-hidden="true">
            <Cover src={current.coverUrl} alt={current.title} className="aspect-[2/3] w-full rounded-md" />
          </Link>
          <div className="spotlight-actions">{current.actions}</div>
        </div>
      </div>
      {count > 1 && (
        <div className="slide-controls">
          <div className="flex items-center gap-1">
            {slides.map((slide, i) => (
              <button key={slide.to} onClick={() => select(i)} aria-label={`Mostrar ${slide.title}`} aria-current={i === index} />
            ))}
          </div>
          <div className="flex items-center gap-1">
            <span className="mr-2 text-xs font-bold tabular-nums">{index + 1} / {count}</span>
            {auto && <button className="btn-ghost p-2" onClick={() => setPaused(!paused)} aria-label={paused ? 'Reproduzir destaques' : 'Pausar destaques'}>
              {paused ? <Play size={16} /> : <Pause size={16} />}
            </button>}
            <button className="btn-ghost p-2" onClick={() => select(index - 1)} aria-label="Anterior"><ChevronLeft size={20} /></button>
            <button className="btn-ghost p-2" onClick={() => select(index + 1)} aria-label="Próximo"><ChevronRight size={20} /></button>
          </div>
        </div>
      )}
    </section>
  )
}
