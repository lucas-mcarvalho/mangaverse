import { useRef } from 'react'

/** Camada com a cor da capa. A cor nova entra por cima da anterior com um fade, sem animar cor. */
export function Tint({ color, className }: { color: string | null; className: string }) {
  const last = useRef<{ now: string | null; before: string | null }>({ now: color, before: null })
  if (last.current.now !== color) last.current = { now: color, before: last.current.now }
  const { now, before } = last.current
  return (
    <span className={className} aria-hidden="true">
      {before && <span key={`${before}-out`} style={{ backgroundColor: before }} />}
      {now && <span key={now} className="tint-in" style={{ backgroundColor: now }} />}
    </span>
  )
}
