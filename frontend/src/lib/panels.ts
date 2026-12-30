/**
 * Acha os quadros de uma página pelas calhas: as faixas lisas, da cor da margem, que separam um quadro do outro. A página
 * é cortada em tiras na horizontal, cada tira na vertical, e assim por diante até não haver mais calha.
 */
export interface Panel { x: number; y: number; w: number; h: number } // frações da página (0 a 1)

/** Lado maior da cópia analisada: basta para as calhas e leva poucos milissegundos. */
const SIZE = 640
const TOLERANCE = 28
const MIN_SIDE = .09
const MIN_AREA = .015
const MAX_DEPTH = 5

/** `null` quando a página não tem quadros reconhecíveis (página dupla, capa, tira longa): mostre-a inteira. */
export function findPanels(img: HTMLImageElement, rtl: boolean): Panel[] | null {
  if (!img.naturalWidth || img.naturalHeight / img.naturalWidth > 3) return null
  const k = SIZE / Math.max(img.naturalWidth, img.naturalHeight)
  const w = Math.max(1, Math.round(img.naturalWidth * k))
  const h = Math.max(1, Math.round(img.naturalHeight * k))
  const canvas = document.createElement('canvas')
  canvas.width = w
  canvas.height = h
  const ctx = canvas.getContext('2d', { willReadFrequently: true })
  if (!ctx) return null
  try {
    ctx.fillStyle = '#fff'
    ctx.fillRect(0, 0, w, h)
    ctx.drawImage(img, 0, 0, w, h)
    const rgba = ctx.getImageData(0, 0, w, h).data
    const luma = new Uint8Array(w * h)
    for (let i = 0; i < luma.length; i++) luma[i] = (rgba[i * 4] * 77 + rgba[i * 4 + 1] * 150 + rgba[i * 4 + 2] * 29) >> 8
    return panelsOf(luma, w, h, rtl)
  } catch {
    return null // imagem de outro endereço: o navegador não deixa ler os pontos
  }
}

export function panelsOf(luma: Uint8Array, w: number, h: number, rtl: boolean): Panel[] | null {
  const paper = marginColor(luma, w, h)
  if (paper == null) return null
  const ink = (x: number, y: number) => Math.abs(luma[y * w + x] - paper) > TOLERANCE
  const gap = Math.max(2, Math.round(Math.max(w, h) * .006))
  const found: { x0: number; y0: number; x1: number; y1: number }[] = []

  /** Trechos com desenho ao longo de um eixo; o que fica entre eles é calha. */
  const runs = (x0: number, y0: number, x1: number, y1: number, rows: boolean): [number, number][] => {
    const [from, to, a, b] = rows ? [y0, y1, x0, x1] : [x0, x1, y0, y1]
    const allowed = Math.floor((b - a) * .004) // poeira não fecha a calha, mas as duas bordas de um quadro vazio sim
    const out: [number, number][] = []
    let start = -1
    let blank = 0
    for (let i = from; i < to; i++) {
      let n = 0
      for (let j = a; j < b && n <= allowed; j++) if (rows ? ink(j, i) : ink(i, j)) n++
      if (n > allowed) { if (start < 0) start = i; blank = 0 } else if (start >= 0 && ++blank >= gap) { out.push([start, i - blank + 1]); start = -1 }
    }
    if (start >= 0) out.push([start, to - blank])
    return out
  }
  const split = (x0: number, y0: number, x1: number, y1: number, rows: boolean, depth: number, stuck: boolean) => {
    const parts = runs(x0, y0, x1, y1, rows)
    if (!rows && rtl) parts.reverse()
    if (!parts.length) return
    const done = parts.length === 1 && stuck
    for (const [a, b] of parts) {
      const box = rows ? { x0, y0: a, x1, y1: b } : { x0: a, y0, x1: b, y1 }
      if (done || depth >= MAX_DEPTH) found.push(box)
      else split(box.x0, box.y0, box.x1, box.y1, !rows, depth + 1, parts.length === 1)
    }
  }
  split(0, 0, w, h, true, 0, false)

  const panels = found
    .map((b) => ({ x: b.x0 / w, y: b.y0 / h, w: (b.x1 - b.x0) / w, h: (b.y1 - b.y0) / h }))
    .filter((p) => p.w >= MIN_SIDE && p.h >= MIN_SIDE * .6 && p.w * p.h >= MIN_AREA)
  // um quadro só é a própria página; muitos pedacinhos são desenho solto, não quadros
  return panels.length >= 2 && panels.length <= 16 && panels.reduce((sum, p) => sum + p.w * p.h, 0) > .3 ? panels : null
}

/** Cor da margem: a mais comum na borda da página, se dominar a borda. */
function marginColor(luma: Uint8Array, w: number, h: number): number | null {
  const bins = new Uint32Array(16)
  let total = 0
  const add = (i: number) => { bins[luma[i] >> 4]++; total++ }
  for (let x = 0; x < w; x++) { add(x); add((h - 1) * w + x) }
  for (let y = 0; y < h; y++) { add(y * w); add(y * w + w - 1) }
  let best = 0
  for (let i = 1; i < 16; i++) if (bins[i] > bins[best]) best = i
  const near = bins[best] + (bins[best - 1] ?? 0) + (bins[best + 1] ?? 0)
  return near < total * .45 ? null : best === 15 ? 255 : best === 0 ? 0 : best * 16 + 8
}
