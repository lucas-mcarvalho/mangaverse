import { useLayoutEffect, useRef, type ReactNode } from 'react'
import { MS, play, reducedMotion, springTiming } from '../lib/motion'
import { cx } from '../lib/format'

export type GridLayout = 'grid' | 'list'
interface Spot { el: HTMLElement; x: number; y: number; w: number; h: number; cover: { x: number; y: number; w: number; h: number } | null }

/**
 * Grade em que as capas deslizam para o lugar novo quando a lista muda (filtro, ordem) e vão de um formato ao outro entre
 * grade e lista. Cada item é um filho com `data-flip`; a capa dele leva `data-cover`.
 */
export function FlipGrid({ layout, className, children }: { layout: GridLayout; className?: string; children: ReactNode }) {
  const grid = useRef<HTMLDivElement>(null)
  const ghosts = useRef<HTMLDivElement>(null)
  const before = useRef<{ spots: Map<string, Spot>; layout: GridLayout; width: number } | null>(null)
  const running = useRef(new Map<Element, Animation>())

  useLayoutEffect(() => {
    const root = grid.current!
    const spots = new Map<string, Spot>()
    // offset* ignora transformações: mede o lugar definitivo mesmo com uma animação no meio
    root.querySelectorAll<HTMLElement>(':scope > [data-flip]').forEach((el) => {
      const cover = el.querySelector<HTMLElement>('[data-cover]')
      let c: Spot['cover'] = null
      if (cover) {
        let x = 0
        let y = 0
        for (let n: HTMLElement | null = cover; n && n !== root; n = n.offsetParent as HTMLElement | null) { x += n.offsetLeft; y += n.offsetTop }
        c = { x, y, w: cover.offsetWidth, h: cover.offsetHeight }
      }
      spots.set(el.dataset.flip!, { el, x: el.offsetLeft, y: el.offsetTop, w: el.offsetWidth, h: el.offsetHeight, cover: c })
    })
    const old = before.current
    before.current = { spots, layout, width: root.offsetWidth }
    // janela redimensionada: as colunas mudam sozinhas, sem animação
    if (!old || reducedMotion() || (old.width !== root.offsetWidth && old.layout === layout)) return

    const top = root.getBoundingClientRect().top
    const seen = (y: number, h: number) => y + top < window.innerHeight + 80 && y + h + top > -80
    const move = (el: HTMLElement, frames: Keyframe[], timing: KeyframeAnimationOptions) => {
      running.current.get(el)?.cancel()
      const a = play(el, frames, timing)
      if (!a) return
      running.current.set(el, a)
      a.onfinish = () => { if (running.current.get(el) === a) running.current.delete(el) }
    }
    /** Deslocamento em que o elemento está agora, se foi pego no meio de uma animação. */
    const shift = (el: HTMLElement) => {
      if (!running.current.has(el)) return { x: 0, y: 0 }
      const m = new DOMMatrixReadOnly(getComputedStyle(el).transform)
      return { x: m.m41, y: m.m42 }
    }

    let order = 0
    if (old.layout !== layout) {
      spots.forEach((now, key) => {
        const was = old.spots.get(key)
        if (!was?.cover || !now.cover || (!seen(was.cover.y, was.cover.h) && !seen(now.cover.y, now.cover.h))) return
        const delay = MS.layoutStagger * order++
        const cover = now.el.querySelector<HTMLElement>('[data-cover]')!
        running.current.get(now.el)?.cancel()
        move(cover, [
          { transformOrigin: '0 0', transform: `translate(${was.cover.x - now.cover.x}px, ${was.cover.y - now.cover.y}px) scale(${was.cover.w / now.cover.w}, ${was.cover.h / now.cover.h})` },
          { transformOrigin: '0 0', transform: 'none' },
        ], { ...springTiming('layout'), delay, fill: 'backwards' })
        now.el.querySelectorAll('[data-text]').forEach((t) => play(t, [{ opacity: 0 }, { opacity: 1 }], { duration: MS.screen, delay: delay + MS.fade, fill: 'backwards' }))
      })
      return
    }
    spots.forEach((now, key) => {
      const was = old.spots.get(key)
      if (!was) return
      const at = shift(now.el)
      const dx = was.x + at.x - now.x
      const dy = was.y + at.y - now.y
      if ((!dx && !dy) || (!seen(was.y, was.h) && !seen(now.y, now.h))) return
      move(now.el, [{ transform: `translate(${dx}px, ${dy}px)` }, { transform: 'none' }], springTiming('flip'))
    })
    // quem saiu já não está na página: uma cópia encolhe no lugar antigo
    old.spots.forEach((was, key) => {
      if (spots.has(key) || !seen(was.y, was.h) || !ghosts.current || order++ > 40) return
      const copy = was.el.cloneNode(true) as HTMLElement
      copy.removeAttribute('data-flip')
      copy.inert = true
      copy.style.cssText = `position:absolute;left:${was.x}px;top:${was.y}px;width:${was.w}px;height:${was.h}px`
      ghosts.current.append(copy)
      const a = play(copy, [{ opacity: 1, transform: 'none' }, { opacity: 0, transform: 'scale(.8)' }], { duration: MS.exit, fill: 'forwards' })
      if (!a) { copy.remove(); return }
      a.onfinish = a.oncancel = () => copy.remove()
    })
  })

  return (
    <div className="relative">
      <div ref={grid} className={cx('relative', className)}>{children}</div>
      <div ref={ghosts} className="pointer-events-none absolute inset-0" aria-hidden="true" />
    </div>
  )
}
