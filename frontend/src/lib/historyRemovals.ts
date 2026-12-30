import { useSyncExternalStore } from 'react'
import { api } from '../api/client'
import { MS } from './motion'

/**
 * Remoções do histórico que ainda dá para desfazer. O pedido ao servidor só sai quando o tempo do "Desfazer" acaba: até lá
 * nada foi apagado, então desfazer devolve exatamente o que havia.
 */
interface Pending { timer: number; done: () => void; failed: (e: unknown) => void }
const pending = new Map<string, Pending>()
let ids: ReadonlySet<string> = new Set()
const listeners = new Set<() => void>()

function changed(update: (s: Set<string>) => void) {
  const next = new Set(ids)
  update(next)
  ids = next
  listeners.forEach((l) => l())
}

/** Volta a mostrar o título (desfeito, falhou ou a lista do servidor já veio sem ele). */
export const showAgain = (entryId: string) => changed((s) => s.delete(entryId))

async function send(entryId: string, p: Pending) {
  pending.delete(entryId)
  window.clearTimeout(p.timer)
  try {
    await api.delete(`/library/${entryId}/history`)
    p.done()
  } catch (e) {
    showAgain(entryId)
    p.failed(e)
  }
}

export function removeLater(entryId: string, done: () => void, failed: (e: unknown) => void) {
  if (pending.has(entryId)) return
  const p: Pending = { timer: 0, done, failed }
  p.timer = window.setTimeout(() => send(entryId, p), MS.undo)
  pending.set(entryId, p)
  changed((s) => s.add(entryId))
}

/** `false` se o pedido já tinha saído. */
export function undoRemoval(entryId: string): boolean {
  const p = pending.get(entryId)
  if (!p) return false
  window.clearTimeout(p.timer)
  pending.delete(entryId)
  showAgain(entryId)
  return true
}

/** Envia já o que está esperando: abrir um capítulo cria histórico novo, que a remoção atrasada não pode apagar. */
export const flushRemovals = () => { [...pending].forEach(([id, p]) => send(id, p)) }

// aba fechada durante a espera: o pedido segue mesmo sem a página
window.addEventListener('pagehide', () => {
  const token = document.cookie.match(/(?:^|; )XSRF-TOKEN=([^;]*)/)?.[1]
  pending.forEach((p, id) => {
    window.clearTimeout(p.timer)
    fetch(`/api/library/${id}/history`, { method: 'DELETE', keepalive: true, credentials: 'include', headers: token ? { 'X-XSRF-TOKEN': decodeURIComponent(token) } : {} }).catch(() => undefined)
  })
  pending.clear()
})

/** Títulos que saíram do histórico e ainda não devem voltar para a tela. */
export function useRemovedFromHistory(): ReadonlySet<string> {
  return useSyncExternalStore((l) => { listeners.add(l); return () => listeners.delete(l) }, () => ids)
}
