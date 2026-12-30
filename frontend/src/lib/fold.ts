/**
 * Geometria da página que dobra. A folha é virada por uma reta que varre a tela da borda solta até a lombada: o que já
 * passou da reta aparece refletido nela, como papel. As contas são feitas com a lombada à esquerda e espelhadas no fim
 * quando ela fica à direita (Dir. → Esq.).
 */
export interface Box { l: number; t: number; r: number; b: number }
interface Point { x: number; y: number }

export interface FoldShape {
  /** Recorte da folha que continua plana. */
  front: string
  /** Recorte (antes de refletir) e reflexão da parte dobrada. */
  flapClip: string
  flap: string
  /** Faixas de luz e sombra: na dobra, embaixo dela e na borda solta. */
  shade: string
  cast: string
  edge: string
  strength: number
}

const MAX_TILT = 13 * Math.PI / 180
const EMPTY = 'polygon(0 0,0 0,0 0)'

/** Parte do polígono em que `side` é ≥ 0. */
function cut(poly: Point[], side: (p: Point) => number): Point[] {
  const out: Point[] = []
  poly.forEach((p, i) => {
    const q = poly[(i + 1) % poly.length]
    const a = side(p)
    const b = side(q)
    if (a >= 0) out.push(p)
    if ((a > 0 && b < 0) || (a < 0 && b > 0)) out.push({ x: p.x + (q.x - p.x) * a / (a - b), y: p.y + (q.y - p.y) * a / (a - b) })
  })
  return out
}
const corners = (b: Box): Point[] => [{ x: b.l, y: b.t }, { x: b.r, y: b.t }, { x: b.r, y: b.b }, { x: b.l, y: b.b }]
const mirror = (b: Box, w: number): Box => ({ ...b, l: w - b.r, r: w - b.l })

/** De onde até onde a reta anda, com a lombada à esquerda. Duas páginas: para no meio, onde as folhas se encontram. */
export function foldSpan(w: number, paper: Box, rtl: boolean, double: boolean): { from: number; to: number } {
  const p = rtl ? mirror(paper, w) : paper
  return { from: p.r, to: double ? w / 2 : Math.min(p.l / 2, w / 2) - 8 }
}

/**
 * @param t     0 = folha no lugar, 1 = folha virada
 * @param paper contorno da folha na tela
 * @param tilt  −1 a 1: por qual altura ela foi puxada (positivo = por baixo)
 */
export function foldAt(t: number, w: number, h: number, paper: Box, rtl: boolean, double: boolean, tilt: number): FoldShape {
  const p = rtl ? mirror(paper, w) : paper
  const span = foldSpan(w, paper, rtl, double)
  const x = span.from + (span.to - span.from) * t
  let a = tilt * MAX_TILT * Math.sin(Math.PI * Math.min(1, Math.max(0, t)))
  // duas páginas: a dobra nunca passa da lombada
  if (double) a = Math.sign(a) * Math.min(Math.abs(a), Math.atan(Math.max(0, x - w / 2) / (h / 2)))
  const cos = Math.cos(a)
  const sin = Math.sin(a)
  const side = (q: Point) => (q.x - x) * cos + (q.y - h / 2) * sin
  const flat = cut(corners({ l: 0, t: 0, r: w, b: h }), (q) => -side(q))
  const lifted = cut(corners(double ? { ...p, l: Math.max(p.l, w / 2) } : p), side)

  const s = rtl ? -1 : 1
  const mx = (v: number) => rtl ? w - v : v
  const css = (poly: Point[]) => poly.length < 3 ? EMPTY : `polygon(${poly.map((q) => `${mx(q.x).toFixed(1)}px ${q.y.toFixed(1)}px`).join(',')})`
  // reflexão na reta que passa por (px, h/2) com direção (dx, cos)
  const px = mx(x)
  const dx = -sin * s
  const m = { a: 2 * dx * dx - 1, b: 2 * dx * cos, d: 2 * cos * cos - 1 }
  const e = px - (m.a * px + m.b * h / 2)
  const f = h / 2 - (m.b * px + m.d * h / 2)
  const deg = a * s * 180 / Math.PI
  const free = { x: mx(p.r), y: (p.t + p.b) / 2 }
  const fx = m.a * free.x + m.b * free.y + e
  const fy = m.b * free.x + m.d * free.y + f
  const width = Math.max(0, p.r - x)
  return {
    front: css(flat),
    flapClip: css(lifted),
    flap: `matrix(${[m.a, m.b, m.b, m.d, e, f].map((v) => v.toFixed(5)).join(',')})`,
    // a luz da curva fica mais estreita quando há pouco papel levantado
    shade: `translate(${px.toFixed(1)}px, ${h / 2}px) rotate(${deg.toFixed(3)}deg) scale(${(s * Math.min(1, width / (w * .4))).toFixed(4)}, 1)`,
    cast: `translate(${px.toFixed(1)}px, ${h / 2}px) rotate(${deg.toFixed(3)}deg)`,
    edge: `translate(${fx.toFixed(1)}px, ${fy.toFixed(1)}px) rotate(${(2 * deg).toFixed(3)}deg) scale(${s}, 1)`,
    strength: Math.min(1, t * 8, (1 - t) * 8),
  }
}
