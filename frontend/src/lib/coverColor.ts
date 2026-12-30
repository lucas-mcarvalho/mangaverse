import { useEffect, useState } from 'react'
import { imageUrl } from './format'

const cache = new Map<string, Promise<string | null>>()

/** Cor que mais aparece na capa, escurecida para o texto claro continuar legível por cima. */
function coverColor(url: string): Promise<string | null> {
  let color = cache.get(url)
  if (!color) {
    color = new Promise((resolve) => {
      const img = new Image()
      img.onload = () => { try { resolve(pick(img)) } catch { resolve(null) } }
      img.onerror = () => { cache.delete(url); resolve(null) }
      img.src = url
    })
    cache.set(url, color)
  }
  return color
}

function pick(img: HTMLImageElement): string | null {
  const n = 24
  const canvas = document.createElement('canvas')
  canvas.width = canvas.height = n
  const ctx = canvas.getContext('2d')
  if (!ctx) return null
  ctx.drawImage(img, 0, 0, n, n)
  const px = ctx.getImageData(0, 0, n, n).data
  // média por matiz: a cor viva de um canto não se perde no cinza do resto
  const hues = Array.from({ length: 12 }, () => ({ weight: 0, r: 0, g: 0, b: 0 }))
  for (let i = 0; i < px.length; i += 4) {
    const [r, g, b] = [px[i], px[i + 1], px[i + 2]]
    const max = Math.max(r, g, b)
    const chroma = max - Math.min(r, g, b)
    if (chroma < 24) continue
    const h = max === r ? ((g - b) / chroma + 6) % 6 : max === g ? (b - r) / chroma + 2 : (r - g) / chroma + 4
    const bin = hues[Math.floor(h * 2) % 12]
    bin.weight += chroma; bin.r += r * chroma; bin.g += g * chroma; bin.b += b * chroma
  }
  const best = hues.reduce((a, b) => (b.weight > a.weight ? b : a))
  if (best.weight === 0) return null // capa em preto e branco: fica a cor do tema
  const rgb = [best.r, best.g, best.b].map((v) => v / best.weight)
  const k = Math.min(1, 150 / Math.max(...rgb))
  return `rgb(${rgb.map((v) => Math.round(v * k)).join(' ')})`
}

export function useCoverColor(src: string | null | undefined): string | null {
  const url = imageUrl(src)
  const [color, setColor] = useState<string | null>(null)
  useEffect(() => {
    let alive = true
    if (!url) setColor(null)
    else coverColor(url).then((c) => { if (alive) setColor(c) })
    return () => { alive = false }
  }, [url])
  return color
}
