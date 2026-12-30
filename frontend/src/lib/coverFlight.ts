import { useLayoutEffect, type RefObject } from 'react'
import { EASE, MS, reducedMotion } from './motion'

/**
 * A capa que voa da grade até o cabeçalho da página do título. O React Router só liga `viewTransition` com um data router
 * (aqui é BrowserRouter), então o voo é feito à mão: uma cópia da capa fica parada sobre a página enquanto os dados não
 * chegam e, quando o cabeçalho aparece, vai até ele.
 */
interface Flight { node: HTMLElement; from: DOMRect; landing: HTMLElement | null; timer: number; stop: () => void }
let flight: Flight | null = null

/** Há uma capa esperando a página abrir? (a entrada da página então não desloca nada) */
export const coverInFlight = () => flight != null

function end(f: Flight, fade: boolean) {
  if (flight !== f) return
  flight = null
  window.clearTimeout(f.timer)
  window.removeEventListener('scroll', f.stop)
  window.removeEventListener('resize', f.stop)
  window.removeEventListener('popstate', f.stop)
  if (f.landing) f.landing.style.visibility = ''
  if (!fade) { f.node.remove(); return }
  const out = f.node.animate([{ opacity: 1 }, { opacity: 0 }], { duration: MS.fade, fill: 'forwards' })
  out.onfinish = out.oncancel = () => f.node.remove()
}

/** Chamado no clique da capa, antes de trocar de página. */
export function launchCover(cover: HTMLElement | null) {
  if (flight) end(flight, false)
  const img = cover?.querySelector('img')
  if (!cover || !img?.complete || !img.naturalWidth || reducedMotion()) return
  // sem a inclinação do mouse, para medir a capa de frente
  cover.closest<HTMLElement>('.tilt')?.style.removeProperty('transform')
  const from = cover.getBoundingClientRect()
  if (from.bottom < 0 || from.top > window.innerHeight) return
  const node = document.createElement('div')
  node.className = 'cover-flight'
  node.setAttribute('aria-hidden', 'true')
  node.style.cssText = `left:${from.left}px;top:${from.top}px;width:${from.width}px;height:${from.height}px`
  const copy = new Image()
  copy.alt = ''
  copy.src = img.currentSrc || img.src
  node.append(copy)
  document.body.append(node)
  const f: Flight = { node, from, landing: null, timer: 0, stop: () => end(f, false) }
  f.timer = window.setTimeout(() => end(f, true), MS.coverWait)
  flight = f
  window.addEventListener('popstate', f.stop)
}

function land(target: HTMLElement) {
  const f = flight
  if (!f || f.landing) return
  const to = target.getBoundingClientRect()
  // destino fora da tela (página reaberta mais abaixo): não voa
  if (to.width === 0 || to.top < 0 || to.top + to.height / 2 > window.innerHeight) { end(f, true); return }
  window.clearTimeout(f.timer)
  f.landing = target
  target.style.visibility = 'hidden'
  f.node.style.cssText = `left:${to.left}px;top:${to.top}px;width:${to.width}px;height:${to.height}px`
  const dx = f.from.left - to.left
  const dy = f.from.top - to.top
  // o arco sobe de lado em relação ao caminho; a volta é proporcional à distância, sem exagero
  const far = Math.hypot(dx, dy)
  const lift = Math.min(70, far * .16)
  const [nx, ny] = far ? [dy / far, -dx / far] : [0, 0]
  const up = ny > 0 ? -1 : 1
  const steps = 16
  const frames = Array.from({ length: steps + 1 }, (_, i) => {
    const t = i / steps
    const arc = Math.sin(Math.PI * t)
    return {
      transform: `translate(${dx * (1 - t) + nx * up * lift * arc}px, ${dy * (1 - t) + ny * up * lift * arc}px) `
        + `rotate(${(dx < 0 ? -4 : 4) * arc}deg) scale(${1 + (f.from.width / to.width - 1) * (1 - t)}, ${1 + (f.from.height / to.height - 1) * (1 - t)})`,
    }
  })
  const fly = f.node.animate(frames, { duration: MS.cover, easing: EASE, fill: 'both' })
  const arrive = () => {
    if (flight !== f) return
    target.style.visibility = ''
    // a imagem do cabeçalho pode ser outra (maior) e ainda estar chegando: a cópia segura o lugar até ela aparecer
    const img = target.querySelector('img')
    if (!img || img.complete) { end(f, true); return }
    const go = () => end(f, true)
    img.addEventListener('load', go, { once: true })
    img.addEventListener('error', go, { once: true })
    f.timer = window.setTimeout(go, MS.coverWait)
  }
  fly.onfinish = arrive
  // se a janela mudar ou rolar no meio do caminho, o destino já é outro
  window.addEventListener('scroll', f.stop, { passive: true })
  window.addEventListener('resize', f.stop)
}

/** Marca o elemento como destino do voo; a página só o monta quando os dados chegaram. */
export function useCoverLanding(ref: RefObject<HTMLElement | null>) {
  useLayoutEffect(() => {
    const target = ref.current
    if (target) land(target)
    return () => { if (target && flight?.landing === target) end(flight, false) }
  }, [ref])
}
