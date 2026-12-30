import { EASE, MS, reducedMotion } from './motion'

/** Cortina diagonal entre um capítulo e outro, com o número do próximo. Fica fora do React porque o leitor é remontado. */
let current: { node: HTMLElement; timer: number; covered: boolean; ready: boolean; opening: boolean } | null = null

const CLOSED = 'polygon(100% 0, 100% 0, 140% 100%, 140% 100%)'
const COVER = 'polygon(-40% 0, 100% 0, 140% 100%, 0 100%)'
const GONE = 'polygon(-40% 0, -40% 0, 0 100%, 0 100%)'

/** Fecha a cortina e chama `go` com a tela coberta. Com movimento reduzido, só chama `go`. */
export function closeCurtain(label: string, go: () => void) {
  if (reducedMotion()) { go(); return }
  current?.node.remove()
  if (current) window.clearTimeout(current.timer)
  const node = document.createElement('div')
  node.className = 'chapter-curtain'
  node.setAttribute('aria-hidden', 'true')
  const text = document.createElement('span')
  text.textContent = label
  node.append(text)
  document.body.append(node)
  const c = { node, timer: 0, covered: false, ready: false, opening: false }
  current = c
  node.animate([{ clipPath: CLOSED }, { clipPath: COVER }], { duration: MS.curtain, easing: EASE, fill: 'both' }).onfinish = () => {
    if (current !== c) return
    c.covered = true
    go()
    if (c.ready) open()
    // capítulo lento ou com erro: a cortina não fica presa na frente
    else c.timer = window.setTimeout(open, MS.coverWait)
  }
}

/** O capítulo novo está na tela. */
export function curtainReady() {
  if (!current) return
  current.ready = true
  if (current.covered) open()
}

function open() {
  const c = current
  if (!c || c.opening) return
  c.opening = true
  window.clearTimeout(c.timer)
  const a = c.node.animate([{ clipPath: COVER }, { clipPath: GONE }], { duration: MS.curtain, delay: MS.fade, easing: EASE, fill: 'both' })
  a.onfinish = a.oncancel = () => { c.node.remove(); if (current === c) current = null }
}
