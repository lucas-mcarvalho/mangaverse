/**
 * Movimento: todos os tempos, curvas e molas da web ficam aqui. `installMotion` os publica como variáveis CSS
 * (--t-*, --snap, --spring-*), então o index.css usa os mesmos valores.
 */

/** Tempos em milissegundos. */
export const MS = {
  tap: 120, screen: 240, cover: 360, turn: 520, turnRelease: 280, controls: 200, count: 600, stagger: 40,
  spotlight: 440, tint: 500, exit: 180, layoutStagger: 20, shortcut: 180, coverWait: 1500, panel: 360, curtain: 260,
  thumbLag: 60, thumbLoad: 160, sway: 800, cut: 260, ring: 180, leafGap: 80, leaf: 520, undo: 5000, theme: 480, fade: 120,
} as const

/** Curva padrão, a mesma de --snap. */
const CURVE = [.2, .78, .22, 1] as const
export const EASE = `cubic-bezier(${CURVE.join(',')})`

/** Molas no formato do Compose: [amortecimento, rigidez]. */
const SPRINGS = {
  tabFront: [.86, 700], tabBack: [.86, 190], flip: [.8, 300], badge: [.45, 480], layout: [.85, 300],
  favorite: [.42, 420], zoom: [.8, 260], check: [.45, 480], theme: [.65, 200],
} as const
export type SpringName = keyof typeof SPRINGS

export const reducedMotion = () => window.matchMedia('(prefers-reduced-motion: reduce)').matches

/** Posição da mola (0 → 1) depois de `ms`. */
export function springAt(name: SpringName, ms: number): number {
  const [damping, stiffness] = SPRINGS[name]
  const w = Math.sqrt(stiffness)
  const wd = w * Math.sqrt(1 - damping * damping)
  const t = Math.max(0, ms) / 1000
  return 1 - Math.exp(-damping * w * t) * (Math.cos(wd * t) + damping * w / wd * Math.sin(wd * t))
}

/** Tempo até a mola parar (a 0,2% do destino). */
export function springMs(name: SpringName): number {
  const [damping, stiffness] = SPRINGS[name]
  return Math.round(Math.log(500) / (damping * Math.sqrt(stiffness)) * 1000)
}

const easings = new Map<SpringName, string>()
/** A mola convertida para linear(), que serve tanto no CSS quanto na Web Animations API. */
export function springEasing(name: SpringName): string {
  let css = easings.get(name)
  if (!css) {
    const steps = 48
    const total = springMs(name)
    css = CSS.supports('transition-timing-function', 'linear(0, 1)')
      ? `linear(${Array.from({ length: steps + 1 }, (_, i) => i === steps ? 1 : +springAt(name, total * i / steps).toFixed(4)).join(', ')})`
      : EASE
    easings.set(name, css)
  }
  return css
}
export const springTiming = (name: SpringName) => ({ duration: springMs(name), easing: springEasing(name) })

export function installMotion() {
  const root = document.documentElement.style
  root.setProperty('--snap', EASE)
  for (const [name, ms] of Object.entries(MS)) root.setProperty(`--t-${name}`, `${ms}ms`)
  for (const name of Object.keys(SPRINGS) as SpringName[]) root.setProperty(`--spring-${name}`, `${springMs(name)}ms ${springEasing(name)}`)
}

/** Anima com a Web Animations API; com movimento reduzido não faz nada e devolve `null`. */
export function play(el: Element, frames: Keyframe[], timing: KeyframeAnimationOptions): Animation | null {
  if (reducedMotion()) return null
  const animation = el.animate(frames, { easing: EASE, ...timing })
  animation.finished.catch(() => undefined) // cancelar é normal: não vira erro no console
  return animation
}

/** Valor da curva padrão no instante `x` (0 → 1), para o que é desenhado quadro a quadro. */
export function ease(x: number): number {
  if (x <= 0) return 0
  if (x >= 1) return 1
  const [x1, y1, x2, y2] = CURVE
  const at = (a: number, b: number, t: number) => 3 * a * t * (1 - t) ** 2 + 3 * b * t * t * (1 - t) + t ** 3
  let lo = 0
  let hi = 1
  for (let i = 0; i < 20; i++) {
    const mid = (lo + hi) / 2
    if (at(x1, x2, mid) < x) lo = mid; else hi = mid
  }
  return at(y1, y2, (lo + hi) / 2)
}

/** Leva um número de `from` a `to` na curva padrão. Devolve a função que interrompe (sem chamar `done`). */
export function tween(from: number, to: number, ms: number, frame: (v: number) => void, done?: () => void): () => void {
  let id = 0
  const start = performance.now()
  const step = (now: number) => {
    const p = Math.min(1, Math.max(0, (now - start) / ms))
    frame(from + (to - from) * ease(p))
    if (p < 1) id = requestAnimationFrame(step); else done?.()
  }
  id = requestAnimationFrame(step)
  return () => cancelAnimationFrame(id)
}
