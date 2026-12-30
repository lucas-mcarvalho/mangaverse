import { useEffect, useImperativeHandle, useRef, useState, type Ref } from 'react'
import { MS, play, springTiming } from '../lib/motion'

/** Quanto arrastar depois do fim para abrir o próximo capítulo (px). */
export const NEXT_PULL = 96
const R = 42
const TURN = 2 * Math.PI * R

export interface RingHandle { set: (px: number) => void }

/** Anel do fim do capítulo: enche conforme se continua arrastando, com o número do próximo no meio. */
export function NextRing({ ref, label, vertical }: { ref: Ref<RingHandle>; label: string; vertical: boolean }) {
  const box = useRef<HTMLDivElement>(null)
  const value = useRef<SVGCircleElement>(null)
  const text = useRef<HTMLParagraphElement>(null)
  useImperativeHandle(ref, () => ({
    set(px) {
      const el = box.current
      if (!el || !value.current || !text.current) return
      const p = Math.min(1, Math.max(0, px / NEXT_PULL))
      el.style.transition = p === 0 ? `opacity ${MS.controls}ms` : 'none'
      el.style.opacity = String(Math.min(1, p * 2.5))
      value.current.style.transition = p === 0 ? `stroke-dashoffset ${MS.controls}ms` : 'none'
      value.current.style.strokeDashoffset = String(TURN * (1 - p))
      const full = p === 1
      if (full === 'full' in el.dataset) return
      if (full) { el.dataset.full = ''; play(el.querySelector('svg')!, [{ transform: 'scale(.86)' }, { transform: 'none' }], springTiming('check')) } else delete el.dataset.full
      text.current.textContent = full ? 'Solte para abrir' : 'Continue arrastando'
    },
  }), [])
  return (
    <div ref={box} className="next-ring" data-vertical={vertical || undefined} aria-hidden="true">
      <svg viewBox="0 0 100 100">
        <circle cx="50" cy="50" r={R} />
        <circle ref={value} cx="50" cy="50" r={R} className="value" strokeWidth="6" strokeDasharray={TURN} strokeDashoffset={TURN} transform="rotate(-90 50 50)" />
        <text x="50" y="51">{label}</text>
      </svg>
      <p ref={text}>Continue arrastando</p>
    </div>
  )
}

/**
 * Miniatura que acompanha a barra de páginas, 60 ms atrás do dedo. Página ainda não baixada só é pedida quando o dedo
 * para um instante: arrastar pelo capítulo todo não baixa tudo.
 */
export function PageThumb({ page, total, src, ready, rtl }: { page: number | null; total: number; src: string | undefined; ready: boolean; rtl: boolean }) {
  const el = useRef<HTMLDivElement>(null)
  const placed = useRef(false)
  const [image, setImage] = useState<string | null>(null)
  useEffect(() => {
    if (page == null) { placed.current = false; return }
    const place = () => {
      const track = el.current?.parentElement
      if (!track || !el.current) return
      const f = total > 1 ? page / (total - 1) : 0
      el.current.style.transform = `translateX(${8 + (rtl ? 1 - f : f) * (track.clientWidth - 16)}px)`
    }
    if (!placed.current) { placed.current = true; place(); return }
    // sem cancelar a anterior: cada posição chega com o mesmo atraso
    window.setTimeout(place, MS.thumbLag)
  }, [page, total, rtl])
  useEffect(() => {
    if (page == null || !src) { setImage(null); return }
    if (ready) { setImage(src); return }
    setImage(null)
    const id = window.setTimeout(() => setImage(src), MS.thumbLoad)
    return () => window.clearTimeout(id)
  }, [page, src, ready])
  if (page == null) return null
  return (
    <div ref={el} className="page-thumb" aria-hidden="true">
      <div>{image ? <img key={image} src={image} alt="" draggable={false} /> : page + 1}</div>
    </div>
  )
}
