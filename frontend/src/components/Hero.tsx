import { useEffect, useRef, type ReactNode } from 'react'
import { useCoverColor } from '../lib/coverColor'
import { imageUrl } from '../lib/format'
import { reducedMotion } from '../lib/motion'
import { Tint } from './Tint'
import { Cover } from './ui'

/** Cabeçalho da página do título: tingido com a cor da capa, encolhe com a rolagem até virar uma barra. */
export function Hero({ coverUrl, title, children }: { coverUrl: string | null; title: string; children: ReactNode }) {
  const bg = imageUrl(coverUrl)
  const color = useCoverColor(coverUrl)
  const hero = useRef<HTMLDivElement>(null)
  const content = useRef<HTMLDivElement>(null)
  const bar = useRef<HTMLDivElement>(null)

  useEffect(() => {
    let frame = 0
    const update = () => {
      frame = 0
      if (!hero.current || !content.current || !bar.current) return
      const p = Math.min(1, Math.max(0, window.scrollY / Math.max(1, hero.current.offsetHeight - 48)))
      const shown = Math.min(1, Math.max(0, (p - .72) / .28))
      const still = reducedMotion()
      content.current.style.transform = p > 0 && !still ? `scale(${1 - .14 * p})` : ''
      content.current.style.opacity = p > 0 && !still ? String(1 - .85 * p) : ''
      bar.current.style.visibility = shown > 0 ? 'visible' : 'hidden'
      bar.current.style.opacity = String(shown)
      bar.current.style.transform = still ? '' : `translateY(${(shown - 1) * 100}%)`
    }
    const schedule = () => { if (!frame) frame = requestAnimationFrame(update) }
    update()
    window.addEventListener('scroll', schedule, { passive: true })
    window.addEventListener('resize', schedule)
    return () => {
      cancelAnimationFrame(frame)
      window.removeEventListener('scroll', schedule)
      window.removeEventListener('resize', schedule)
    }
  }, [])

  return (
    <>
      {/* repete o que o cabeçalho já diz: o leitor de tela não precisa dela */}
      <div className="hero-bar-slot" aria-hidden="true">
        <div ref={bar} className="hero-bar" style={{ visibility: 'hidden' }}>
          <Cover src={coverUrl} alt="" className="h-10 w-7 shrink-0 rounded" />
          <span className="truncate font-bold text-white">{title}</span>
        </div>
      </div>
      <div ref={hero} className="relative -mx-4 -mt-6 overflow-hidden px-4 pb-8 pt-8 sm:-mx-6 sm:px-6 lg:-mx-8 lg:px-8">
        {bg && <div className="absolute inset-0 scale-110 bg-cover bg-center opacity-25 blur-2xl" style={{ backgroundImage: `url("${bg}")` }} />}
        <Tint color={color} className="hero-tint" />
        <div className="absolute inset-0 bg-gradient-to-b from-ink-900/40 via-ink-900/80 to-ink-900" />
        <div ref={content} className="relative flex origin-bottom-left flex-col gap-6 sm:flex-row sm:items-end">{children}</div>
      </div>
    </>
  )
}
