import { Check, Download, HardDrive } from 'lucide-react'
import { useEffect, useRef } from 'react'
import type { DownloadStatus } from '../api/types'
import { MS, play, reducedMotion } from '../lib/motion'
import { Badge } from './ui'
import { downloadStatusLabel } from '../lib/format'

const R = 9
const TURN = 2 * Math.PI * R

/**
 * Botão de baixar um capítulo: vira anel de progresso e termina com um check que pula. O check só aparece para o que
 * terminou com a página aberta; o que já estava no disco mostra o selo de sempre.
 */
export function DownloadButton({ downloadable, downloaded, status, progress, label, onDownload }: {
  downloadable: boolean; downloaded: boolean; status: DownloadStatus | null; progress: number | undefined; label: string; onDownload: () => void
}) {
  const busy = !downloaded && (status === 'QUEUED' || status === 'DOWNLOADING')
  const watched = useRef(false)
  if (busy) watched.current = true
  if (downloaded) {
    return (
      <Badge tone="green">
        {watched.current ? <Check className="check-pop h-3 w-3" strokeWidth={3} /> : <HardDrive className="h-3 w-3" />} No disco
      </Badge>
    )
  }
  if (busy) {
    const value = Math.round(Math.min(100, Math.max(0, progress ?? 0)))
    return (
      <span className="download-ring" role="progressbar" aria-label={`${downloadStatusLabel[status!]}: ${label}`} aria-valuenow={value} aria-valuemin={0} aria-valuemax={100}
        title={status === 'QUEUED' ? 'Na fila' : `Baixando: ${value}%`}>
        <svg viewBox="0 0 24 24" className={status === 'QUEUED' ? 'queued' : undefined} aria-hidden="true">
          <circle cx="12" cy="12" r={R} className="track" />
          <circle cx="12" cy="12" r={R} className="value" strokeDasharray={TURN} strokeDashoffset={TURN * (1 - (status === 'QUEUED' ? .22 : value / 100))} />
        </svg>
      </span>
    )
  }
  if (status) return <Badge tone={status === 'FAILED' ? 'red' : 'accent'}>{downloadStatusLabel[status]}</Badge>
  if (!downloadable) return null
  return <button className="btn-ghost p-1.5" title="Baixar" aria-label={`Baixar ${label}`} onClick={onDownload}><Download className="h-4 w-4" /></button>
}

/** Folhas caindo na caixa (CBZ): uma para cada página que chegou de verdade, sem amontoar. */
export function LeafBox({ pages }: { pages: number }) {
  const box = useRef<HTMLSpanElement>(null)
  const seen = useRef(pages)
  const queue = useRef({ left: 0, timer: 0 })
  useEffect(() => {
    const q = queue.current
    // recomeço do download zera a conta
    const fresh = pages - seen.current
    seen.current = pages
    if (fresh <= 0 || reducedMotion() || document.hidden) return
    // o servidor é consultado a cada 1,5 s: o que chegou nesse meio-tempo cai antes da próxima consulta
    q.left = Math.min(q.left + fresh, Math.floor(1500 / MS.leafGap))
    const gap = Math.max(MS.leafGap, 1300 / q.left)
    const drop = () => {
      q.timer = 0
      if (!box.current || q.left <= 0) return
      q.left--
      const leaf = document.createElement('i')
      leaf.className = 'leaf'
      box.current.prepend(leaf)
      const side = Math.random() * 14 - 7
      const spin = Math.random() * 50 - 25
      const a = play(leaf, [
        { transform: `translate(${side}px, -30px) rotate(${spin}deg)`, opacity: 0 },
        { transform: `translate(${side * .5}px, -14px) rotate(${-spin * .6}deg)`, opacity: 1, offset: .45 },
        { transform: 'translate(0, 8px) rotate(0deg)', opacity: 1 },
      ], { duration: MS.leaf, easing: 'cubic-bezier(.4,0,.8,.6)', fill: 'both' })
      if (a) a.onfinish = a.oncancel = () => leaf.remove(); else leaf.remove()
      if (q.left > 0) q.timer = window.setTimeout(drop, gap)
    }
    if (!q.timer) drop()
  }, [pages])
  useEffect(() => { const q = queue.current; return () => { window.clearTimeout(q.timer); q.timer = 0; q.left = 0 } }, [])
  return <span ref={box} className="leaf-box" aria-hidden="true"><b>CBZ</b></span>
}
