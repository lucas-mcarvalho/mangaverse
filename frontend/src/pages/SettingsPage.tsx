import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Bell, Check, Cpu, FolderOpen, Radar, Save } from 'lucide-react'
import { useEffect, useLayoutEffect, useRef, useState, type MouseEvent, type ReactNode } from 'react'
import { api, errorMessage } from '../api/client'
import type { MonitorStatus, Settings } from '../api/types'
import { AdultModeToggle } from '../components/AdultModeToggle'
import { APP_VERSION } from '../components/AppUpdateBanner'
import { DirectoryPicker } from '../components/DirectoryPicker'
import { useToast } from '../components/Toast'
import { Badge, ErrorState, PageLoader, Spinner, Toggle } from '../components/ui'
import {
  loadNotifyPrefs, notificationPermission, requestNotificationPermission, saveNotifyPrefs, showNotification, type NotifyPrefs,
} from '../lib/browserNotifications'
import { cx, timeAgo } from '../lib/format'
import { play, springAt, springMs } from '../lib/motion'
import { ACCENTS, BACKGROUNDS, loadTheme, saveTheme, spreadTheme, type Theme } from '../lib/theme'

const ADULT_RATINGS = ['erotica', 'pornographic']
const RATINGS = [
  { id: 'safe', label: 'Livre' }, { id: 'suggestive', label: 'Sugestivo' }, { id: 'erotica', label: 'Erótico' }, { id: 'pornographic', label: 'Adulto' },
]

export default function SettingsPage() {
  const qc = useQueryClient()
  const toast = useToast()
  const { data, isLoading, error, refetch } = useQuery({ queryKey: ['settings'], queryFn: async () => (await api.get<Settings>('/settings')).data })
  const monitor = useQuery({ queryKey: ['monitor'], queryFn: async () => (await api.get<MonitorStatus>('/monitor')).data, refetchInterval: 10_000 })
  const [form, setForm] = useState<Settings | null>(null)
  const [languages, setLanguages] = useState('')
  const [picker, setPicker] = useState<'manga' | 'comic' | null>(null)
  useEffect(() => {
    if (data) {
      setForm(data)
      setLanguages(data.languages.join(', '))
    }
  }, [data])

  const save = useMutation({
    mutationFn: async () => (await api.put<Settings>('/settings', {
      mangaLibraryPath: form!.mangaLibraryPath, comicLibraryPath: form!.comicLibraryPath,
      maxConcurrentDownloads: form!.maxConcurrentDownloads, autoDownloadEnabled: form!.autoDownloadEnabled,
      monitorEnabled: form!.monitorEnabled, monitorIntervalMinutes: form!.monitorIntervalMinutes,
      languages: languages.split(',').map((l) => l.trim()).filter(Boolean), contentRatings: form!.contentRatings,
      translationThreads: form!.translationThreads,
    })).data,
    onSuccess: (s) => { qc.setQueryData(['settings'], s); qc.invalidateQueries({ queryKey: ['monitor'] }); toast.success('Configurações salvas.') },
    onError: (e) => toast.error(errorMessage(e)),
  })
  const runMonitor = useMutation({
    mutationFn: () => api.post('/monitor/run'),
    onSuccess: () => { toast.info('Verificação iniciada em segundo plano.'); qc.invalidateQueries({ queryKey: ['monitor'] }) },
    onError: (e) => toast.error(errorMessage(e)),
  })

  if (isLoading || !form) return error ? <ErrorState message={errorMessage(error)} onRetry={refetch} /> : <PageLoader />
  const set = (patch: Partial<Settings>) => setForm({ ...form, ...patch })

  return (
    <div className="max-w-4xl space-y-6">
      <div className="flex items-end justify-between gap-4">
        <div>
          <h1 className="text-2xl font-bold text-white">Configurações</h1>
          <p className="text-sm text-zinc-400">Armazenamento, downloads, monitoramento, tradução e preferências de conteúdo.</p>
        </div>
        <button className="btn-primary" disabled={save.isPending} onClick={() => save.mutate()}>
          {save.isPending ? <Spinner className="h-4 w-4 text-white" /> : <Save className="h-4 w-4" />} Salvar
        </button>
      </div>

      <Section title="Armazenamento" description="Pastas onde os downloads são salvos. Só é possível escolher pastas dentro dos diretórios permitidos (MANGAVERSE_STORAGE_ALLOWED_ROOTS).">
        <PathField label="Mangás, manhwas e manhuas" value={form.mangaLibraryPath} onChange={(v) => set({ mangaLibraryPath: v })} onBrowse={() => setPicker('manga')} />
        <PathField label="HQs" value={form.comicLibraryPath} onChange={(v) => set({ comicLibraryPath: v })} onBrowse={() => setPicker('comic')} />
        <div className="flex flex-wrap gap-1.5 text-xs text-zinc-400">Diretórios permitidos: {form.allowedRoots.map((r) => <Badge key={r} className="font-mono">{r}</Badge>)}</div>
        <p className="text-xs text-zinc-500">Leitura de CBR: {form.cbrSupported ? <span className="text-emerald-300">disponível via {form.cbrTool}</span> : <span className="text-amber-300">instale bsdtar (libarchive), unrar ou 7z</span>}</p>
      </Section>

      <Section title="Downloads">
        <label className="flex items-center justify-between gap-4 text-sm">
          <span>Downloads simultâneos</span>
          <input type="number" min={1} max={6} className="input w-24" value={form.maxConcurrentDownloads} onChange={(e) => set({ maxConcurrentDownloads: Number(e.target.value) })} />
        </label>
        <Toggle checked={form.autoDownloadEnabled} onChange={(v) => set({ autoDownloadEnabled: v })} label="Permitir downloads automáticos de novos capítulos (por título, quando ativado na biblioteca)" />
      </Section>

      <Section title="Monitoramento de novos capítulos" description="As fontes são consultadas no intervalo definido, respeitando limites de requisições. Intervalo mínimo: 30 minutos.">
        <Toggle checked={form.monitorEnabled} onChange={(v) => set({ monitorEnabled: v })} label="Monitoramento automático ativado" />
        <label className="flex items-center justify-between gap-4 text-sm">
          <span>Verificar a cada (minutos)</span>
          <input type="number" min={30} max={10080} step={30} className="input w-28" value={form.monitorIntervalMinutes} onChange={(e) => set({ monitorIntervalMinutes: Number(e.target.value) })} />
        </label>
        <div className="flex items-center justify-between gap-3 rounded-lg bg-ink-800 p-3 text-sm">
          <span className="text-zinc-400">Última verificação: {timeAgo(monitor.data?.lastRunAt)} {monitor.data?.running && <Badge tone="accent"><Spinner className="h-3 w-3" /> em andamento</Badge>}</span>
          <button className="btn-secondary" disabled={runMonitor.isPending || monitor.data?.running} onClick={() => runMonitor.mutate()}><Radar className="h-4 w-4" /> Verificar agora</button>
        </div>
      </Section>

      <Section title="Notificações do navegador" description="Avisos do sistema enquanto houver uma aba do MangaVerse aberta (mesmo minimizada). Valem só para este navegador.">
        <BrowserNotificationSettings monitorEnabled={form.monitorEnabled} />
      </Section>

      <Section title="Aparência" description="Cor de destaque e tom de fundo. A mudança vale na hora e fica salva neste navegador.">
        <AppearanceSettings />
      </Section>

      <Section title="Conteúdo +18" description="Separa completamente o conteúdo adulto do resto do MangaVerse. A mudança vale na hora, sem precisar salvar.">
        <AdultModeToggle />
      </Section>

      <Section title="Idiomas e conteúdo">
        <label className="block space-y-1.5 text-sm">
          <span>Idiomas de tradução (em ordem de prioridade)</span>
          <input className="input font-mono" value={languages} onChange={(e) => setLanguages(e.target.value)} placeholder="pt-br, en" />
          <span className="text-xs text-zinc-500">O primeiro idioma é priorizado na pesquisa, nos downloads automáticos e na escolha de capítulos.</span>
        </label>
        <div className="space-y-1.5 text-sm">
          <span>Classificação de conteúdo (MangaDex)</span>
          <div className="flex flex-wrap gap-2">
            {RATINGS.map((r) => {
              const locked = !data?.adultMode && ADULT_RATINGS.includes(r.id)
              const on = form.contentRatings.includes(r.id) && !locked
              return <button key={r.id} disabled={locked} title={locked ? 'Ligue o modo +18 para usar' : undefined}
                className={cx('chip', on && 'chip-active', locked && 'cursor-not-allowed opacity-40')}
                onClick={() => set({ contentRatings: on ? form.contentRatings.filter((x) => x !== r.id) : [...form.contentRatings, r.id] })}>{r.label}</button>
            })}
          </div>
          {!data?.adultMode && <span className="text-xs text-zinc-500">Erótico e Adulto só valem com o modo +18 ligado.</span>}
        </div>
      </Section>

      <Section title="Tradução" description="Mais núcleos deixam cada página mais rápida, mas o computador fica mais ocupado enquanto a tradução roda. Vale a partir da próxima página processada.">
        <label className="block space-y-2 text-sm">
          <span className="flex items-center justify-between gap-4">
            <span className="flex items-center gap-2"><Cpu className="h-4 w-4 text-zinc-400" /> Núcleos da CPU para o tradutor</span>
            <span className="font-mono text-zinc-200">{form.translationThreads} de {form.availableCpus}</span>
          </span>
          <input type="range" min={1} max={form.availableCpus} step={1} className="w-full accent-accent-500" value={form.translationThreads}
            onChange={(e) => set({ translationThreads: Number(e.target.value) })} />
          <span className="text-xs text-zinc-500">
            {form.translationThreads >= form.availableCpus ? 'Todos os núcleos: tradução mais rápida, mas outros programas ficam lentos durante o processamento.'
              : form.translationThreads > form.availableCpus / 2 ? 'Mais da metade dos núcleos: rápido, com o computador ainda utilizável.'
                : 'Uso moderado: deixa a maior parte do processador livre para outras tarefas.'}
          </span>
        </label>
      </Section>

      <Section title="Integrações">
        <p className="text-sm">Comic Vine: {form.comicVineConfigured ? <Badge tone="green">configurado</Badge> : <Badge tone="amber">defina COMICVINE_API_KEY no .env</Badge>}</p>
        <p className="text-sm">Suwayomi: <span className="font-mono text-xs text-zinc-400">{form.suwayomiUrl}</span></p>
      </Section>

      <PasswordSection />

      <DirectoryPicker open={picker != null} initial={picker === 'comic' ? form.comicLibraryPath : form.mangaLibraryPath} onClose={() => setPicker(null)}
        onSelect={(p) => { set(picker === 'comic' ? { comicLibraryPath: p } : { mangaLibraryPath: p }); setPicker(null) }} />
    </div>
  )
}

function BrowserNotificationSettings({ monitorEnabled }: { monitorEnabled: boolean }) {
  const toast = useToast()
  const [prefs, setPrefs] = useState(loadNotifyPrefs)
  const [permission, setPermission] = useState(notificationPermission)
  const update = (patch: Partial<NotifyPrefs>) => {
    const next = { ...prefs, ...patch }
    setPrefs(next)
    saveNotifyPrefs(next)
  }
  const ask = async () => {
    const p = await requestNotificationPermission()
    setPermission(p)
    if (p === 'granted') showNotification('Notificações ligadas', { body: 'O MangaVerse vai avisar de capítulos novos e de versões novas.' })
    else if (p === 'denied') toast.error('O navegador bloqueou as notificações. Libere nas permissões do site (ícone ao lado do endereço).')
  }
  return (
    <div className="space-y-3">
      {permission === 'unsupported' ? (
        <p className="rounded-lg bg-amber-500/10 p-3 text-sm text-amber-200">
          Este navegador não permite notificações aqui. Elas só funcionam com o MangaVerse aberto em HTTPS ou em localhost.
        </p>
      ) : permission !== 'granted' ? (
        <div className="flex flex-wrap items-center justify-between gap-3 rounded-lg bg-ink-800 p-3 text-sm">
          <span className="text-zinc-300">{permission === 'denied' ? 'Notificações bloqueadas pelo navegador. Libere nas permissões do site.' : 'O navegador ainda não deixou o MangaVerse mostrar notificações.'}</span>
          {permission === 'default' && <button className="btn-primary" onClick={ask}><Bell className="h-4 w-4" /> Permitir notificações</button>}
        </div>
      ) : (
        <div className="flex flex-wrap items-center justify-between gap-3 rounded-lg bg-ink-800 p-3 text-sm">
          <span className="text-emerald-300">Notificações permitidas neste navegador.</span>
          <button className="btn-secondary" onClick={() => showNotification('Teste do MangaVerse', { body: 'As notificações estão funcionando.' })}>Testar</button>
        </div>
      )}
      <div className="flex flex-col gap-2">
        <Toggle checked={prefs.chapters} onChange={(v) => update({ chapters: v })} label="Capítulos novos dos títulos monitorados" />
        {prefs.chapters && !monitorEnabled && <p className="text-xs text-amber-300">O monitoramento automático está desligado: ligue-o acima para os capítulos novos serem encontrados.</p>}
        <Toggle checked={prefs.appUpdates} onChange={(v) => update({ appUpdates: v })} label="Versão nova do MangaVerse (o servidor foi atualizado)" />
      </div>
      <p className="text-xs text-zinc-500">Versão em uso: {APP_VERSION}</p>
    </div>
  )
}

function AppearanceSettings() {
  const [theme, setTheme] = useState(loadTheme)
  const change = (patch: Partial<Theme>, e: MouseEvent<HTMLElement>) => {
    const next = { ...theme, ...patch }
    setTheme(next)
    // pelo teclado o clique não tem posição: a cor sai do centro do botão
    const box = e.currentTarget.getBoundingClientRect()
    const [x, y] = e.detail === 0 ? [box.left + box.width / 2, box.top + box.height / 2] : [e.clientX, e.clientY]
    spreadTheme(x, y, () => saveTheme(next))
  }
  // o aro da cor escolhida salta de uma para a outra
  const colors = useRef<HTMLDivElement>(null)
  const ring = useRef<HTMLSpanElement>(null)
  const last = useRef<{ x: number; y: number } | null>(null)
  useLayoutEffect(() => {
    const el = ring.current
    const chosen = colors.current?.querySelector<HTMLElement>('[aria-pressed=true]')
    if (!el || !chosen) return
    const place = () => {
      last.current = { x: chosen.offsetLeft, y: chosen.offsetTop }
      el.style.transform = `translate(${chosen.offsetLeft}px, ${chosen.offsetTop}px)`
    }
    const from = last.current
    place()
    const to = last.current!
    window.addEventListener('resize', place)
    const jump = from && (from.x !== to.x || from.y !== to.y)
    const total = springMs('theme')
    const run = jump ? play(el, Array.from({ length: 31 }, (_, i) => {
      const p = springAt('theme', total * i / 30)
      const hop = Math.sin(Math.PI * Math.min(1, Math.max(0, p))) * 16
      return { transform: `translate(${from.x + (to.x - from.x) * p}px, ${from.y + (to.y - from.y) * p - hop}px)` }
    }), { duration: total, easing: 'linear' }) : null
    return () => { window.removeEventListener('resize', place); run?.cancel() }
  }, [theme.accent])
  return (
    <div className="space-y-4">
      <div className="space-y-2 text-sm">
        <span>Cor de destaque</span>
        <div ref={colors} className="relative flex flex-wrap gap-3">
          <span ref={ring} className="theme-ring" aria-hidden="true" />
          {ACCENTS.map((a) => (
            <button key={a.id} onClick={(e) => change({ accent: a.id }, e)} title={a.label} aria-label={a.label} aria-pressed={theme.accent === a.id}
              className="flex h-9 w-9 items-center justify-center rounded-full transition-transform hover:scale-110"
              style={{ background: `linear-gradient(135deg, ${a.c400}, ${a.c600})` }}>
              {theme.accent === a.id && <Check className="h-4 w-4 text-white" />}
            </button>
          ))}
        </div>
      </div>
      <div className="space-y-2 text-sm">
        <span>Fundo</span>
        <div className="flex flex-wrap gap-2">
          {BACKGROUNDS.map((b) => (
            <button key={b.id} onClick={(e) => change({ background: b.id }, e)} aria-pressed={theme.background === b.id}
              className={cx('flex items-center gap-2 rounded-lg border px-3 py-2 text-sm transition-colors', theme.background === b.id ? 'border-accent-500 text-white' : 'border-ink-600 text-zinc-300 hover:border-ink-500')}>
              <span className="h-5 w-5 rounded border border-white/20" style={{ background: `linear-gradient(135deg, ${b.ink[900]} 50%, ${b.ink[700]} 50%)` }} />
              {b.label}
            </button>
          ))}
        </div>
      </div>
    </div>
  )
}

function Section({ title, description, children }: { title: string; description?: string; children: ReactNode }) {
  return (
    <section className="card space-y-4 p-5">
      <div>
        <h2 className="font-semibold text-zinc-100">{title}</h2>
        {description && <p className="mt-0.5 text-xs text-zinc-500">{description}</p>}
      </div>
      {children}
    </section>
  )
}

function PathField({ label, value, onChange, onBrowse }: { label: string; value: string; onChange: (v: string) => void; onBrowse: () => void }) {
  return (
    <label className="block space-y-1.5 text-sm">
      <span>{label}</span>
      <div className="flex gap-2">
        <input className="input font-mono text-xs" value={value} onChange={(e) => onChange(e.target.value)} />
        <button type="button" className="btn-secondary shrink-0" onClick={onBrowse}><FolderOpen className="h-4 w-4" /> Procurar</button>
      </div>
    </label>
  )
}

function PasswordSection() {
  const toast = useToast()
  const [current, setCurrent] = useState('')
  const [next, setNext] = useState('')
  const change = useMutation({
    mutationFn: () => api.post('/auth/password', { currentPassword: current, newPassword: next }),
    onSuccess: () => { setCurrent(''); setNext(''); toast.success('Senha alterada.') },
    onError: (e) => toast.error(errorMessage(e)),
  })
  return (
    <Section title="Alterar senha">
      <form className="grid gap-3 sm:grid-cols-[1fr_1fr_auto]" onSubmit={(e) => { e.preventDefault(); change.mutate() }}>
        <input className="input" type="password" placeholder="Senha atual" value={current} onChange={(e) => setCurrent(e.target.value)} autoComplete="current-password" />
        <input className="input" type="password" placeholder="Nova senha (mín. 8)" value={next} onChange={(e) => setNext(e.target.value)} minLength={8} autoComplete="new-password" />
        <button className="btn-secondary" disabled={!current || next.length < 8 || change.isPending}>Alterar</button>
      </form>
    </Section>
  )
}
