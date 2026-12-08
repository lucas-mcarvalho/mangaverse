import { RefreshCw, Sparkles, X } from 'lucide-react'
import { useEffect, useState } from 'react'
import { buildNotified, loadNotifyPrefs, showNotification } from '../lib/browserNotifications'

/** Identificador desta versão do site, gerado no build (o mesmo vai em /version.json). */
export const APP_BUILD = __APP_BUILD__
export const APP_VERSION = __APP_VERSION__

const CHECK_EVERY = 5 * 60_000

/**
 * Quando o servidor é atualizado (novo build do frontend), a aba aberta continua com a versão antiga. Este aviso
 * compara o /version.json publicado com o build carregado e oferece recarregar; também manda uma notificação do
 * navegador, uma vez por versão.
 */
export function AppUpdateBanner() {
  const [available, setAvailable] = useState<string | null>(null)
  const [hidden, setHidden] = useState(false)

  useEffect(() => {
    if (!import.meta.env.PROD) return
    let stop = false
    const check = async () => {
      try {
        const res = await fetch(`/version.json?t=${Date.now()}`, { cache: 'no-store' })
        if (!res.ok) return
        const info = (await res.json()) as { build?: string; version?: string }
        if (stop || !info.build || info.build === APP_BUILD) return
        setAvailable(info.version ?? info.build)
        if (loadNotifyPrefs().appUpdates && !buildNotified(info.build)) {
          showNotification('Nova versão do MangaVerse', {
            body: 'Toque para recarregar a página com a versão nova.', tag: 'mangaverse-update', onClick: () => window.location.reload(),
          })
        }
      } catch {
        // sem rede ou servidor reiniciando: tenta de novo depois
      }
    }
    check()
    const timer = setInterval(check, CHECK_EVERY)
    const onVisible = () => document.visibilityState === 'visible' && check()
    document.addEventListener('visibilitychange', onVisible)
    return () => {
      stop = true
      clearInterval(timer)
      document.removeEventListener('visibilitychange', onVisible)
    }
  }, [])

  if (!available || hidden) return null
  return (
    <div className="flex items-center gap-3 border-b border-accent-500/30 bg-accent-600/15 px-4 py-2 text-sm text-zinc-100 animate-fade-in sm:px-6">
      <Sparkles className="h-4 w-4 shrink-0 text-accent-400" />
      <span className="flex-1">Há uma versão nova do MangaVerse{available !== APP_VERSION ? ` (${available})` : ''}. Recarregue para usar.</span>
      <button className="btn-primary py-1" onClick={() => window.location.reload()}><RefreshCw className="h-3.5 w-3.5" /> Recarregar</button>
      <button className="btn-ghost p-1" onClick={() => setHidden(true)} aria-label="Fechar aviso"><X className="h-4 w-4" /></button>
    </div>
  )
}
