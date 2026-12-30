import { createContext, useCallback, useContext, useState, type ReactNode } from 'react'
import { CheckCircle2, Info, Undo2, X, XCircle } from 'lucide-react'
import { cx } from '../lib/format'
import { MS } from '../lib/motion'

type ToastKind = 'success' | 'error' | 'info'
interface ToastItem { id: number; kind: ToastKind; message: string; undo?: () => void }

const ToastContext = createContext<(kind: ToastKind, message: string, undo?: () => void) => void>(() => {})

export function ToastProvider({ children }: { children: ReactNode }) {
  const [items, setItems] = useState<ToastItem[]>([])
  const close = (id: number) => setItems((list) => list.filter((t) => t.id !== id))
  const push = useCallback((kind: ToastKind, message: string, undo?: () => void) => {
    const id = Date.now() + Math.random()
    setItems((list) => [...list.slice(-3), { id, kind, message, undo }])
    setTimeout(() => close(id), undo ? MS.undo : kind === 'error' ? 7000 : 4000)
  }, [])
  return (
    <ToastContext.Provider value={push}>
      {children}
      <div className="pointer-events-none fixed bottom-4 right-4 z-[100] flex w-[min(92vw,380px)] flex-col gap-2" role="status" aria-live="polite">
        {items.map((t) => (
          <div key={t.id} className={cx('pointer-events-auto relative flex items-start gap-3 overflow-hidden rounded-xl border px-4 py-3 text-sm shadow-2xl backdrop-blur animate-fade-in',
            t.kind === 'success' && 'border-emerald-500/30 bg-emerald-950/80 text-emerald-100',
            t.kind === 'error' && 'border-red-500/30 bg-red-950/80 text-red-100',
            t.kind === 'info' && 'border-ink-600 bg-ink-800/90 text-zinc-100')}>
            {t.kind === 'success' ? <CheckCircle2 className="mt-0.5 h-4 w-4 shrink-0" /> : t.kind === 'error' ? <XCircle className="mt-0.5 h-4 w-4 shrink-0" /> : <Info className="mt-0.5 h-4 w-4 shrink-0" />}
            <span className="flex-1">{t.message}</span>
            {t.undo && (
              <button className="-my-1 flex shrink-0 items-center gap-1.5 rounded-lg px-2 py-1 font-bold text-accent-400 hover:bg-white/10" onClick={() => { t.undo!(); close(t.id) }}>
                <Undo2 className="h-4 w-4" /> Desfazer
              </button>
            )}
            <button onClick={() => close(t.id)} className="opacity-60 hover:opacity-100" aria-label="Fechar aviso"><X className="h-4 w-4" /></button>
            {t.undo && <span className="undo-bar" aria-hidden="true" />}
          </div>
        ))}
      </div>
    </ToastContext.Provider>
  )
}

export function useToast() {
  const push = useContext(ToastContext)
  return {
    success: (m: string) => push('success', m),
    error: (m: string) => push('error', m),
    info: (m: string) => push('info', m),
    /** Aviso com "Desfazer", que some junto com a barra de 5 s. */
    undo: (m: string, action: () => void) => push('info', m, action),
  }
}
