import { useEffect, useRef, useState, type ReactNode } from 'react'
import { MS, reducedMotion } from '../lib/motion'

/** O esqueleto vira resultado com um corte na diagonal. Resultado que já estava guardado entra direto. */
export function SkeletonCut({ loading, skeleton, children }: { loading: boolean; skeleton: ReactNode; children: ReactNode }) {
  const [cutting, setCutting] = useState(false)
  const was = useRef(loading)
  if (was.current !== loading) {
    const finished = was.current && !loading
    was.current = loading
    if (cutting !== (finished && !reducedMotion())) setCutting(finished && !reducedMotion())
  }
  useEffect(() => {
    if (!cutting) return
    const id = window.setTimeout(() => setCutting(false), MS.cut)
    return () => window.clearTimeout(id)
  }, [cutting])
  if (loading) return <div aria-hidden="true">{skeleton}</div>
  return (
    <div className="relative">
      {cutting && <div className="absolute inset-0 overflow-hidden" aria-hidden="true">{skeleton}</div>}
      <div className={cutting ? 'cut-in relative' : 'relative'}>{children}</div>
    </div>
  )
}
