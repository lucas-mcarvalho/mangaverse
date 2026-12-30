import { useImperativeHandle, useLayoutEffect, useRef, useState, type ReactNode, type Ref } from 'react'
import { foldAt, foldSpan, type Box } from '../lib/fold'
import { cx } from '../lib/format'
import { MS, reducedMotion, tween } from '../lib/motion'

export interface PagerHandle {
  /** A página acompanha o dedo: deslocamento em pixels no eixo da leitura e altura em que foi puxada (0 a 1). */
  drag: (delta: number, y: number) => void
  /** Soltou. Se a posição mudar, a virada termina; se não, a página volta. Devolve quanto da folha já tinha virado (0 a 1; 0 deslizando). */
  release: () => number
}

interface Turn { lo: number; hi: number }

/**
 * Mostra a posição atual e as vizinhas (já carregando). Na dobra, a folha de cima (`lo`) é recortada na linha da dobra e
 * uma segunda cópia, refletida, faz o verso; com duas páginas o verso é a página seguinte. Deslizando, elas andam juntas.
 * Tudo é desenhado direto nos elementos: arrastar não redesenha o leitor.
 */
export function PagePager({ ref, count, unit, fold, still, double, rtl, verticalAxis, className, inner, render }: {
  ref: Ref<PagerHandle>
  /** Posições, contando a do fim do capítulo. */
  count: number; unit: number; fold: boolean; double: boolean; rtl: boolean; verticalAxis: boolean
  /** Sem efeito: a página troca na hora e não segue o dedo. */
  still: boolean
  /** Fundo do leitor, que cada folha leva junto. */
  className: string
  /** Moldura da posição atual (zoom e câmera). */
  inner: (content: ReactNode, current: boolean) => ReactNode
  render: (u: number, copy: boolean) => ReactNode
}) {
  const root = useRef<HTMLDivElement>(null)
  const flap = useRef<HTMLDivElement>(null)
  const shade = useRef<HTMLDivElement>(null)
  const cast = useRef<HTMLDivElement>(null)
  const edge = useRef<HTMLDivElement>(null)
  const [turn, setTurn] = useState<Turn | null>(null)
  const live = useRef<(Turn & { t: number; tilt: number; paper: Box | null; w: number; h: number }) | null>(null)
  const stop = useRef<(() => void) | null>(null)
  const released = useRef(false)
  const shown = useRef(unit)

  const sheet = (u: number) => root.current?.querySelector<HTMLElement>(`:scope > [data-unit="${u}"]`) ?? null
  const flatten = () => root.current?.querySelectorAll<HTMLElement>(':scope > [data-unit]').forEach((el) => { el.style.clipPath = '' })

  /** Contorno do desenho na tela: a dobra anda por ele, não pelas faixas vazias dos lados. */
  const measure = (l: NonNullable<typeof live.current>) => {
    const box = root.current!.getBoundingClientRect()
    l.w = box.width
    l.h = box.height
    let p: Box | null = null
    const add = (el: HTMLElement | null, mirrored: boolean) => el?.querySelectorAll('img[data-page-img]').forEach((img) => {
      const r = img.getBoundingClientRect()
      if (r.width < 2) return
      let a = Math.max(0, r.left - box.left)
      let b = Math.min(l.w, r.right - box.left)
      if (mirrored) [a, b] = [l.w - b, l.w - a] // o verso é a outra metade, vista por trás
      const top = Math.max(0, r.top - box.top)
      const bottom = Math.min(l.h, r.bottom - box.top)
      p = p ? { l: Math.min(p.l, a), t: Math.min(p.t, top), r: Math.max(p.r, b), b: Math.max(p.b, bottom) } : { l: a, t: top, r: b, b: bottom }
    })
    add(sheet(l.lo), false)
    add(sheet(l.hi), double)
    l.paper = p ?? { l: 0, t: 0, r: l.w, b: l.h }
  }

  const draw = () => {
    const l = live.current
    const top = l && sheet(l.lo)
    if (!l || !top || !flap.current || !shade.current || !cast.current || !edge.current) return
    if (!l.paper) measure(l)
    const f = foldAt(l.t, l.w, l.h, l.paper!, rtl, double, l.tilt)
    top.style.clipPath = f.front
    flap.current.style.clipPath = f.flapClip
    flap.current.style.transform = f.flap
    shade.current.style.transform = f.shade
    cast.current.style.transform = f.cast
    edge.current.style.transform = f.edge
    cast.current.style.opacity = edge.current.style.opacity = f.strength.toFixed(3)
  }

  const finish = () => {
    stop.current?.()
    stop.current = null
    live.current = null
    released.current = false
    flatten()
    setTurn(null)
  }

  const show = (lo: number, hi: number, t: number, tilt: number) => {
    const l = live.current
    if (l && l.lo === lo && l.hi === hi) { l.t = t; l.tilt = tilt; draw(); return }
    flatten()
    live.current = { lo, hi, t, tilt, paper: null, w: 0, h: 0 }
    setTurn({ lo, hi })
  }

  const run = (to: 0 | 1, ms: number) => {
    stop.current?.()
    const l = live.current
    if (!l) return
    stop.current = tween(l.t, to, ms, (t) => { l.t = t; draw() }, finish)
  }

  const slide = (px: number, moving: boolean) => {
    const el = root.current
    if (!el) return
    el.style.setProperty('--drag', `${px}px`)
    el.toggleAttribute('data-dragging', moving)
  }

  // a cópia da folha acabou de entrar na página: desenha antes de o navegador pintar
  useLayoutEffect(() => {
    if (!turn) return
    const from = sheet(turn.lo)?.querySelector('[data-scroller]')
    const copy = flap.current?.querySelector('[data-scroller]')
    if (from && copy && !double) copy.scrollTop = from.scrollTop
    draw()
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [turn])

  useLayoutEffect(() => {
    const before = shown.current
    shown.current = unit
    if (before === unit) return
    slide(0, false)
    if (still) { finish(); return }
    if (reducedMotion()) {
      finish()
      sheet(unit)?.animate([{ opacity: 0 }, { opacity: 1 }], MS.fade)
      return
    }
    if (!fold || Math.abs(unit - before) !== 1) { if (live.current) finish(); return }
    const [lo, hi] = [Math.min(unit, before), Math.max(unit, before)]
    const to = unit === hi ? 1 : 0
    const l = live.current
    if (l && l.lo === lo && l.hi === hi) {
      // já estava levantada: termina de onde o dedo largou, ou volta se mudaram de ideia no meio
      const dragged = released.current
      released.current = false
      run(to, dragged ? MS.turnRelease : MS.turn * Math.max(.4, Math.abs(to - l.t)))
      return
    }
    // virada rápida em sequência: a anterior se completa na hora e esta começa do zero
    stop.current?.()
    show(lo, hi, 1 - to, .55)
    run(to, MS.turn)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [unit])

  // trocou de modo (dobra, deslizar, sentido, duas páginas): nada fica pela metade
  useLayoutEffect(() => () => { stop.current?.(); stop.current = null; live.current = null; flatten(); setTurn(null); slide(0, false) },
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [fold, still, double, rtl, verticalAxis])

  useImperativeHandle(ref, () => ({
    drag(delta, y) {
      if (still || reducedMotion()) return
      const forward = delta < 0 !== rtl
      const other = unit + (forward ? 1 : -1)
      if (!fold || other < 0 || other >= count || delta === 0) {
        if (live.current) finish()
        // sem página para esse lado, ela resiste
        slide(fold || other < 0 || other >= count ? delta * .18 : delta, true)
        return
      }
      slide(0, false)
      if (stop.current) finish()
      const [lo, hi] = forward ? [unit, other] : [other, unit]
      const tilt = Math.max(-1, Math.min(1, (y - .42) * 2.4))
      const l = live.current
      if (!l || l.lo !== lo || l.hi !== hi) show(lo, hi, forward ? 0 : 1, tilt)
      const now = live.current!
      if (!now.paper) measure(now)
      const span = foldSpan(now.w, now.paper!, rtl, double)
      const part = Math.min(1, Math.abs(delta) / Math.max(1, span.from - span.to))
      show(lo, hi, forward ? part : 1 - part, tilt)
    },
    release() {
      slide(0, false)
      const now = live.current
      if (!now || stop.current) return 0
      released.current = true
      // a troca de posição chega neste mesmo instante; se não chegar, a folha volta para o lugar
      requestAnimationFrame(() => {
        const l = live.current
        if (l && released.current && !stop.current) { released.current = false; run(l.lo === shown.current ? 0 : 1, MS.turnRelease) }
      })
      return now.lo === unit ? now.t : 1 - now.t
    },
  }))

  const dir = rtl && !verticalAxis ? -1 : 1
  const mounted = new Set([unit - 1, unit, unit + 1, turn?.lo ?? unit, turn?.hi ?? unit])
  const visible = [...mounted].filter((u) => u >= 0 && u < count).sort((a, b) => a - b)
  return (
    <div ref={root} className="pager relative h-full w-full overflow-hidden">
      {visible.map((u) => {
        const offset = (u - unit) * 100 * dir
        const move = verticalAxis ? `translate3d(0, calc(${offset}% + var(--drag, 0px)), 0)` : `translate3d(calc(${offset}% + var(--drag, 0px)), 0, 0)`
        const seen = u === unit || u === turn?.lo || u === turn?.hi
        return (
          <div key={u} data-unit={u} className={cx('pager-sheet absolute inset-0', className)} aria-hidden={u !== unit} inert={u !== unit}
            style={fold || still ? { transform: u === unit && !turn ? 'translate3d(var(--drag, 0px), 0, 0)' : undefined, visibility: seen ? 'visible' : 'hidden', zIndex: turn && u === turn.lo ? 2 : 0 } : { transform: move }}>
            {inner(render(u, false), u === unit)}
          </div>
        )
      })}
      {turn && (
        <>
          <div ref={cast} className="fold-strip fold-cast z-[1]" aria-hidden="true" />
          <div ref={edge} className="fold-strip fold-edge z-[3]" aria-hidden="true" />
          <div ref={flap} className={cx('absolute inset-0 z-[4] origin-top-left', turn.hi === count - 1 && double && className)} aria-hidden="true" inert>
            <div className={cx('h-full w-full', !double && 'fold-back')} style={double ? { transform: 'scaleX(-1)' } : undefined}>
              {render(double ? turn.hi : turn.lo, true)}
            </div>
            <div ref={shade} className="fold-strip fold-shade" />
          </div>
        </>
      )}
    </div>
  )
}
