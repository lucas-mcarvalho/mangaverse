import { useEffect, useRef, type PointerEvent } from 'react'
import { MS, reducedMotion } from './motion'

const MAX_DEG = 12
/** Mouse parado por este tempo em cima da capa: o atalho "Continuar" sobe. */
const REST_MS = 350

/**
 * Inclina a capa acompanhando o mouse, com um brilho no lado levantado. Mexe direto no estilo, sem redesenhar o cartão.
 * O elemento recebe `data-rest` quando o mouse para.
 */
export function useTilt() {
  const ref = useRef<HTMLDivElement>(null)
  const state = useRef({ frame: 0, rest: 0 })
  const clear = () => { cancelAnimationFrame(state.current.frame); window.clearTimeout(state.current.rest) }
  useEffect(() => clear, [])

  const onPointerMove = (e: PointerEvent) => {
    const el = ref.current
    if (!el || e.pointerType !== 'mouse') return
    clear()
    const { clientX, clientY } = e
    state.current.rest = window.setTimeout(() => { el.dataset.rest = '' }, REST_MS)
    if (reducedMotion()) return
    state.current.frame = requestAnimationFrame(() => {
      // a moldura de fora não gira: medir por ela evita que a capa trema na borda
      const box = el.parentElement!.getBoundingClientRect()
      const x = Math.min(1, Math.max(0, (clientX - box.left) / box.width)) - .5
      const y = Math.min(1, Math.max(0, (clientY - box.top) / box.height)) - .5
      el.style.transition = `transform ${MS.tap}ms linear`
      el.style.transform = `perspective(700px) rotateX(${(-y * 2 * MAX_DEG).toFixed(2)}deg) rotateY(${(x * 2 * MAX_DEG).toFixed(2)}deg)`
      const shine = el.querySelector<HTMLElement>('.tilt-shine')
      if (shine) shine.style.transform = `translate(${(x * 60).toFixed(1)}%, ${(y * 60).toFixed(1)}%)`
    })
  }
  const onPointerLeave = () => {
    clear()
    const el = ref.current
    if (!el) return
    delete el.dataset.rest
    el.style.transition = ''
    el.style.transform = ''
  }
  return { ref, handlers: { onPointerMove, onPointerLeave } }
}
