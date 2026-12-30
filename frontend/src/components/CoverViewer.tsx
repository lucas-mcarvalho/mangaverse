import { X, ZoomIn } from 'lucide-react'
import { useEffect, useRef, useState, type PointerEvent as ReactPointerEvent } from 'react'
import { createPortal } from 'react-dom'
import { useCoverLanding } from '../lib/coverFlight'
import { imageUrl } from '../lib/format'
import { Cover } from './ui'

const NOWHERE = { current: null }

/** Capa clicável: abre em tela cheia com zoom. Com `landing`, é onde pousa a capa que veio voando da grade. */
export function ZoomableCover({ src, alt, className, landing }: { src: string | null | undefined; alt: string; className?: string; landing?: boolean }) {
  const [open, setOpen] = useState(false)
  const spot = useRef<HTMLButtonElement>(null)
  useCoverLanding(landing ? spot : NOWHERE)
  if (!imageUrl(src)) return <Cover src={src} alt={alt} className={className} />
  return (
    <>
      <button ref={spot} type="button" className="group relative shrink-0 cursor-zoom-in self-start sm:self-auto" onClick={() => setOpen(true)} title="Ver a capa">
        <Cover src={src} alt={alt} className={className} />
        <span className="absolute bottom-2 right-2 rounded-full bg-black/60 p-1.5 text-white opacity-80 transition-opacity group-hover:opacity-100">
          <ZoomIn className="h-4 w-4" />
        </span>
      </button>
      {open && <CoverViewer src={imageUrl(src)!} alt={alt} onClose={() => setOpen(false)} />}
    </>
  )
}

/**
 * Capa em tela cheia. Clique (ou duplo clique) alterna o zoom no ponto clicado, a roda do mouse aproxima/afasta,
 * arrastar move a imagem ampliada; Esc ou clique fora (sem zoom) fecha.
 */
function CoverViewer({ src, alt, onClose }: { src: string; alt: string; onClose: () => void }) {
  const [scale, setScale] = useState(1)
  const [offset, setOffset] = useState({ x: 0, y: 0 })
  const drag = useRef<{ x: number; y: number; ox: number; oy: number; moved: boolean } | null>(null)

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => e.key === 'Escape' && onClose()
    window.addEventListener('keydown', onKey)
    const overflow = document.body.style.overflow
    document.body.style.overflow = 'hidden'
    return () => {
      window.removeEventListener('keydown', onKey)
      document.body.style.overflow = overflow
    }
  }, [onClose])

  const zoomAt = (next: number, clientX: number, clientY: number) => {
    const s = Math.min(5, Math.max(1, next))
    if (s === 1) { setScale(1); setOffset({ x: 0, y: 0 }); return }
    // mantém parado o ponto sob o cursor
    const cx = clientX - window.innerWidth / 2
    const cy = clientY - window.innerHeight / 2
    setOffset((o) => ({ x: cx - ((cx - o.x) * s) / scale, y: cy - ((cy - o.y) * s) / scale }))
    setScale(s)
  }

  const onPointerDown = (e: ReactPointerEvent) => {
    drag.current = { x: e.clientX, y: e.clientY, ox: offset.x, oy: offset.y, moved: false }
    ;(e.currentTarget as HTMLElement).setPointerCapture(e.pointerId)
  }
  const onPointerMove = (e: ReactPointerEvent) => {
    const d = drag.current
    if (!d) return
    const dx = e.clientX - d.x
    const dy = e.clientY - d.y
    if (Math.abs(dx) + Math.abs(dy) > 4) d.moved = true
    if (scale > 1 && d.moved) setOffset({ x: d.ox + dx, y: d.oy + dy })
  }
  const onPointerUp = (e: ReactPointerEvent) => {
    const d = drag.current
    drag.current = null
    if (d && !d.moved) zoomAt(scale > 1 ? 1 : 2.5, e.clientX, e.clientY)
  }

  return createPortal(
    <div className="fixed inset-0 z-[90] bg-black animate-fade-in" onMouseDown={(e) => e.target === e.currentTarget && scale === 1 && onClose()}
      onWheel={(e) => zoomAt(scale * (e.deltaY < 0 ? 1.2 : 1 / 1.2), e.clientX, e.clientY)}>
      <div className="absolute inset-x-0 top-0 z-10 flex items-center gap-3 bg-gradient-to-b from-black/80 to-transparent px-4 py-3">
        <p className="flex-1 truncate text-sm font-semibold text-white">{alt}</p>
        <span className="hidden text-xs text-zinc-400 sm:inline">Clique para ampliar · roda do mouse para zoom · Esc fecha</span>
        <button className="btn-ghost p-2 text-white" onClick={onClose} aria-label="Fechar"><X className="h-5 w-5" /></button>
      </div>
      <div className="flex h-full w-full items-center justify-center overflow-hidden p-4" onMouseDown={(e) => e.target === e.currentTarget && scale === 1 && onClose()}>
        <img src={src} alt={alt} draggable={false}
          className={`max-h-full max-w-full select-none object-contain shadow-2xl ${scale > 1 ? 'cursor-grab active:cursor-grabbing' : 'cursor-zoom-in'}`}
          style={{ transform: `translate(${offset.x}px, ${offset.y}px) scale(${scale})`, transition: drag.current ? 'none' : 'transform 0.15s ease-out', touchAction: 'none' }}
          onPointerDown={onPointerDown} onPointerMove={onPointerMove} onPointerUp={onPointerUp} />
      </div>
    </div>,
    document.body,
  )
}
