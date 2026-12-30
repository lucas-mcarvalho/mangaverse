import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Bell, Compass, Download, Home, Library, LogOut, Menu, Puzzle, ScanSearch, Search, Settings, Swords, X } from 'lucide-react'
import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState, type FormEvent } from 'react'
import { Link, NavLink, Outlet, useLocation, useNavigate } from 'react-router'
import { api } from '../api/client'
import type { DownloadSummary, NotificationView } from '../api/types'
import { useAuth } from '../hooks/useAuth'
import { lastChapterNotified, loadNotifyPrefs, setLastChapterNotified, showNotification } from '../lib/browserNotifications'
import { coverInFlight } from '../lib/coverFlight'
import { cx, imageUrl, timeAgo } from '../lib/format'
import { play, springAt, springMs } from '../lib/motion'
import { AppUpdateBanner } from './AppUpdateBanner'
import { GuideButton, Wordmark } from './Nori'
import { Cover } from './ui'

const nav = [
  { to: '/', label: 'Início', icon: Home, end: true },
  { to: '/explorar', label: 'Explorar', icon: Compass },
  { to: '/hqs', label: 'HQs Marvel e DC', icon: Swords },
  { to: '/pesquisa', label: 'Pesquisa global', icon: Search },
  { to: '/buscar-em-extensoes', label: 'Buscar em extensões', icon: ScanSearch },
  { to: '/biblioteca', label: 'Minha Biblioteca', icon: Library },
  { to: '/downloads', label: 'Downloads', icon: Download },
  { to: '/fontes', label: 'Fontes e extensões', icon: Puzzle },
  { to: '/configuracoes', label: 'Configurações', icon: Settings },
]

export function Layout() {
  const [open, setOpen] = useState(false)
  const location = useLocation()
  useEffect(() => setOpen(false), [location.pathname])
  useEffect(() => {
    if (!open) return
    const close = (e: KeyboardEvent) => { if (e.key === 'Escape') setOpen(false) }
    window.addEventListener('keydown', close)
    return () => window.removeEventListener('keydown', close)
  }, [open])
  const { data: summary } = useQuery({
    queryKey: ['downloads', 'summary'],
    queryFn: async () => (await api.get<DownloadSummary>('/downloads/summary')).data,
    refetchInterval: 5000,
  })
  const active = (summary?.downloading ?? 0) + (summary?.queued ?? 0)
  const navRef = useRef<HTMLElement>(null)
  const mark = useNavMark(navRef, location.pathname)
  // com uma capa voando para esta página, a entrada é só um fade: o destino dela não pode sair do lugar
  // eslint-disable-next-line react-hooks/exhaustive-deps
  const flying = useMemo(coverInFlight, [location.pathname])

  return (
    <div className="flex min-h-full">
      <aside className={cx('fixed inset-y-0 left-0 z-40 flex w-64 flex-col border-r border-ink-700 bg-ink-950 transition-transform lg:translate-x-0', open ? 'translate-x-0' : 'invisible -translate-x-full lg:visible')}>
        <div className="flex h-16 items-center gap-2.5 px-5">
          <Link to="/" className="flex items-center gap-2 text-[1.45rem]" onClick={() => setOpen(false)}>
            <img src="/favicon.svg" alt="" className="h-9 w-9" />
            <Wordmark />
          </Link>
          <button className="btn-ghost ml-auto p-1.5 lg:hidden" aria-label="Fechar menu" onClick={() => setOpen(false)}><X className="h-5 w-5" /></button>
        </div>
        <nav ref={navRef} aria-label="Principal" className="side-nav relative flex-1 space-y-1 overflow-y-auto px-3 py-2" onClick={() => setOpen(false)}>
          {nav.map(({ to, label, icon: Icon, end }) => (
            <NavLink key={to} to={to} end={end} className={({ isActive }) => cx(
              'flex items-center gap-3 rounded-lg px-3 py-2.5 text-sm font-medium transition-colors',
              isActive ? 'bg-accent-600/15 text-accent-400' : 'text-zinc-400 hover:bg-ink-800 hover:text-zinc-100')}>
              <Icon className="h-[18px] w-[18px]" />
              <span className="flex-1">{label}</span>
              {to === '/downloads' && active > 0 && (
                <span className="rounded-full bg-accent-600 px-1.5 py-0.5 text-[10px] font-bold text-white">{active}</span>
              )}
            </NavLink>
          ))}
          <span ref={mark} className="nav-mark" aria-hidden="true" />
        </nav>
        <UserBox />
      </aside>
      {open && <div className="fixed inset-0 z-30 bg-black/60 lg:hidden" onClick={() => setOpen(false)} />}
      <div className="flex min-w-0 flex-1 flex-col lg:pl-64">
        <AppUpdateBanner />
        <header className="sticky top-0 z-20 flex h-16 items-center gap-3 border-b border-ink-700/60 bg-ink-900/80 px-4 backdrop-blur-md sm:px-6">
          <button className="btn-ghost p-2 lg:hidden" onClick={() => setOpen(true)} aria-label="Menu"><Menu className="h-5 w-5" /></button>
          <QuickSearch />
          <div className="ml-auto flex shrink-0 items-center gap-1 sm:gap-3"><GuideButton /><Notifications /></div>
        </header>
        <main key={location.pathname} className={cx('route-page mx-auto w-full max-w-[1600px] flex-1 px-4 py-6 sm:px-6 lg:px-8', flying && 'route-fade')}>
          <Outlet />
        </main>
      </div>
    </div>
  )
}

/**
 * Indicador da página aberta no menu. Ele estica até o destino: a borda da frente chega primeiro (mola mais rígida) e a de
 * trás vem depois. Só `transform` é animado, então um traço de 1 px é esticado até a altura do item.
 */
function useNavMark(nav: React.RefObject<HTMLElement | null>, path: string) {
  const mark = useRef<HTMLSpanElement>(null)
  const move = useRef<{ from: [number, number]; to: [number, number]; start: number } | null>(null)
  useLayoutEffect(() => {
    const el = mark.current
    const root = nav.current
    if (!el || !root) return
    const link = root.querySelector<HTMLElement>('a[aria-current]')
    if (!link) { el.style.opacity = '0'; move.current = null; return }
    const to: [number, number] = [link.offsetTop + link.offsetHeight * .2, link.offsetTop + link.offsetHeight * .8]
    const edges = (m: NonNullable<typeof move.current>, ms: number): [number, number] => {
      const down = m.to[0] >= m.from[0]
      const [top, bottom] = [springAt(down ? 'tabBack' : 'tabFront', ms), springAt(down ? 'tabFront' : 'tabBack', ms)]
      return [m.from[0] + (m.to[0] - m.from[0]) * top, m.from[1] + (m.to[1] - m.from[1]) * bottom]
    }
    const css = ([a, b]: [number, number]) => `translateY(${a.toFixed(2)}px) scaleY(${Math.max(1, b - a).toFixed(2)})`
    const was = move.current
    // trocou de página no meio do caminho: parte de onde o indicador está
    const from = was ? edges(was, performance.now() - was.start) : null
    const next = { from: from ?? to, to, start: performance.now() }
    move.current = next
    el.style.opacity = '1'
    el.style.transform = css(to)
    if (!from) return
    const total = springMs('tabBack')
    const run = play(el, Array.from({ length: 41 }, (_, i) => ({ transform: css(edges(next, total * i / 40)) })), { duration: total, easing: 'linear' })
    return () => run?.cancel()
  }, [nav, path])
  return mark
}

function QuickSearch() {
  const navigate = useNavigate()
  const [q, setQ] = useState('')
  const submit = (e: FormEvent) => {
    e.preventDefault()
    if (q.trim()) navigate(`/pesquisa?q=${encodeURIComponent(q.trim())}`)
  }
  return (
    <form onSubmit={submit} className="relative min-w-0 max-w-xl flex-1">
      <Search className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-zinc-500" />
      <input value={q} onChange={(e) => setQ(e.target.value)} aria-label="Pesquisar em todas as fontes" placeholder="Pesquisar mangás e HQs…" className="input pl-9" />
    </form>
  )
}

function Notifications() {
  const [open, setOpen] = useState(false)
  const ref = useRef<HTMLDivElement>(null)
  const qc = useQueryClient()
  const navigate = useNavigate()
  const { data } = useQuery({
    queryKey: ['notifications'],
    queryFn: async () => (await api.get<{ unseen: number; items: NotificationView[] }>('/notifications', { params: { limit: 30 } })).data,
    refetchInterval: 60_000,
    // continua consultando com a aba em segundo plano, para a notificação do sistema chegar
    refetchIntervalInBackground: true,
  })
  const openContent = useCallback((contentId: string) => navigate(`/conteudo/${contentId}`), [navigate])
  useChapterNotifications(data?.items, openContent)
  const markSeen = useMutation({
    mutationFn: () => api.post('/notifications/seen'),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['notifications'] }),
  })
  useEffect(() => {
    const onClick = (e: MouseEvent) => ref.current && !ref.current.contains(e.target as Node) && setOpen(false)
    document.addEventListener('mousedown', onClick)
    return () => document.removeEventListener('mousedown', onClick)
  }, [])
  const toggle = () => {
    setOpen(!open)
    if (!open && data?.unseen) markSeen.mutate()
  }
  return (
    <div className="relative ml-auto" ref={ref}>
      <button className="btn-ghost relative p-2" onClick={toggle} aria-label="Notificações">
        <Bell className="h-5 w-5" />
        {!!data?.unseen && <span key={data.unseen} className="badge-pop absolute right-1 top-1 h-4 min-w-4 rounded-full bg-pink-accent px-1 text-[10px] font-bold leading-4 text-white">{data.unseen > 99 ? '99+' : data.unseen}</span>}
      </button>
      {open && (
        <div className="card absolute right-0 top-12 z-50 w-[min(92vw,380px)] overflow-hidden shadow-2xl animate-fade-in">
          <div className="border-b border-ink-700 px-4 py-3 text-sm font-semibold">Notificações</div>
          <ul className="max-h-96 divide-y divide-ink-700 overflow-y-auto">
            {!data?.items.length && <li className="p-6 text-center text-sm text-zinc-500">Nenhuma notificação ainda.</li>}
            {data?.items.map((n) => (
              <li key={n.id}>
                <Link to={n.chapterId && n.type === 'NEW_CHAPTER' ? `/conteudo/${n.contentId}` : `/conteudo/${n.contentId}`} onClick={() => setOpen(false)} className={cx('flex gap-3 px-4 py-3 hover:bg-ink-800', !n.seen && 'bg-accent-600/5')}>
                  <Cover src={n.coverUrl} alt={n.contentTitle} className="h-14 w-10 shrink-0 rounded" />
                  <div className="min-w-0 flex-1">
                    <p className={cx('text-sm', n.type.endsWith('FAILED') ? 'text-red-300' : 'text-zinc-200')}>{n.message}</p>
                    <p className="mt-1 text-xs text-zinc-500">{timeAgo(n.createdAt)}</p>
                  </div>
                </Link>
              </li>
            ))}
          </ul>
        </div>
      )}
    </div>
  )
}

/** Notificação do sistema (navegador) para capítulos novos que chegaram desde a última vez. */
function useChapterNotifications(items: NotificationView[] | undefined, open: (contentId: string) => void) {
  useEffect(() => {
    if (!items?.length) return
    const last = lastChapterNotified()
    const newest = items.reduce((max, n) => (n.createdAt > max ? n.createdAt : max), items[0].createdAt)
    if (last == null) { setLastChapterNotified(newest); return }
    const fresh = items.filter((n) => n.type === 'NEW_CHAPTER' && !n.seen && n.createdAt > last)
    if (newest > last) setLastChapterNotified(newest)
    if (!fresh.length || !loadNotifyPrefs().chapters) return
    // um aviso por título; muitos títulos de uma vez viram um resumo só
    const byContent = new Map<string, NotificationView[]>()
    fresh.forEach((n) => byContent.set(n.contentId, [...(byContent.get(n.contentId) ?? []), n]))
    if (byContent.size > 3) {
      showNotification(`${fresh.length} capítulo(s) novo(s)`, {
        body: [...byContent.values()].map((l) => l[0].contentTitle).join(', '), tag: 'mangaverse-chapters', onClick: () => open([...byContent.keys()][0]),
      })
      return
    }
    byContent.forEach((list, contentId) => {
      showNotification(list[0].contentTitle, {
        body: list.length === 1 ? list[0].message : `${list.length} capítulos novos · ${list[0].message}`,
        icon: imageUrl(list[0].coverUrl) ?? undefined, tag: `mangaverse-content-${contentId}`, onClick: () => open(contentId),
      })
    })
  }, [items, open])
}

function UserBox() {
  const { user, logout } = useAuth()
  return (
    <div className="flex items-center gap-3 border-t border-ink-700 p-4">
      <div className="flex h-9 w-9 items-center justify-center rounded-full bg-gradient-to-br from-accent-500 to-pink-accent text-sm font-bold uppercase text-white">{user?.username.slice(0, 1)}</div>
      <div className="min-w-0 flex-1">
        <p className="truncate text-sm font-medium text-zinc-100">{user?.username}</p>
        <p className="text-xs text-zinc-500">Administrador</p>
      </div>
      <button className="btn-ghost p-2" onClick={logout} title="Sair"><LogOut className="h-4 w-4" /></button>
    </div>
  )
}
