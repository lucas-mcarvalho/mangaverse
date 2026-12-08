/**
 * Notificações do sistema pelo navegador (capítulos novos e versão nova do MangaVerse). As preferências ficam neste
 * navegador. O navegador só permite notificações em HTTPS ou em localhost, e elas só chegam com uma aba do MangaVerse
 * aberta (mesmo em segundo plano).
 */

export interface NotifyPrefs { chapters: boolean; appUpdates: boolean }

const PREFS_KEY = 'mangaverse:notify:prefs'
const LAST_KEY = 'mangaverse:notify:last-chapter'
const BUILD_KEY = 'mangaverse:notify:build'

export const notificationsSupported = () => typeof window !== 'undefined' && 'Notification' in window && window.isSecureContext

export const notificationPermission = (): NotificationPermission | 'unsupported' =>
  notificationsSupported() ? Notification.permission : 'unsupported'

export function loadNotifyPrefs(): NotifyPrefs {
  try {
    const p = JSON.parse(localStorage.getItem(PREFS_KEY) ?? '{}') as Partial<NotifyPrefs>
    return { chapters: p.chapters ?? true, appUpdates: p.appUpdates ?? true }
  } catch {
    return { chapters: true, appUpdates: true }
  }
}

export function saveNotifyPrefs(p: NotifyPrefs) {
  try {
    localStorage.setItem(PREFS_KEY, JSON.stringify(p))
  } catch {
    // só nesta sessão
  }
}

export async function requestNotificationPermission(): Promise<NotificationPermission | 'unsupported'> {
  if (!notificationsSupported()) return 'unsupported'
  return Notification.requestPermission()
}

/** Mostra uma notificação; ao clicar, traz a aba para frente e chama [onClick]. */
export function showNotification(title: string, options: { body?: string; icon?: string; tag?: string; onClick?: () => void }) {
  if (notificationPermission() !== 'granted') return false
  try {
    const n = new Notification(title, { body: options.body, icon: options.icon ?? '/favicon.svg', tag: options.tag })
    n.onclick = () => {
      window.focus()
      options.onClick?.()
      n.close()
    }
    return true
  } catch {
    return false // alguns navegadores (ex.: Chrome no Android) só aceitam notificações por service worker
  }
}

/**
 * Momento da notificação de capítulo mais recente já avisada. Na primeira vez guarda "agora" e devolve `null`, para
 * não avisar de uma vez tudo o que já estava no histórico.
 */
export function lastChapterNotified(): string | null {
  const v = localStorage.getItem(LAST_KEY)
  if (!v) localStorage.setItem(LAST_KEY, new Date().toISOString())
  return v
}

export function setLastChapterNotified(iso: string) {
  localStorage.setItem(LAST_KEY, iso)
}

/** Versão (build) do site que já foi avisada, para avisar uma vez só. */
export function buildNotified(build: string): boolean {
  if (localStorage.getItem(BUILD_KEY) === build) return true
  localStorage.setItem(BUILD_KEY, build)
  return false
}
