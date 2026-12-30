import { useQuery } from '@tanstack/react-query'
import { AlertTriangle, CheckCircle2, Clock, History, ScanSearch, Search, SlidersHorizontal, X } from 'lucide-react'
import { useEffect, useLayoutEffect, useMemo, useState, type FormEvent } from 'react'
import { Link, useLocation, useSearchParams } from 'react-router'
import { api, errorMessage } from '../api/client'
import type { AggregatedResult, ContentType, ProviderView, SearchResponse } from '../api/types'
import { Modal } from '../components/Modal'
import { Nori } from '../components/Nori'
import { SkeletonCut } from '../components/SkeletonCut'
import { flyFrom } from '../components/TitleCard'
import { Badge, Cover, EmptyState, ErrorState } from '../components/ui'
import { useAdultMode } from '../hooks/useAdultMode'
import { cx, languageLabel, typeLabel } from '../lib/format'

const TYPES: ContentType[] = ['MANGA', 'MANHWA', 'MANHUA', 'COMIC']
const EXAMPLES = ['One Piece', 'Berserk', 'Solo Leveling', 'Batman Absolute', 'Amazing Spider-Man', 'Invincible']
const SOURCES_KEY = 'mangaverse:search:sources'
const RECENT_KEY = 'mangaverse:search:recent'

function readList(key: string): string[] {
  try {
    const v = JSON.parse(localStorage.getItem(key) ?? '[]')
    return Array.isArray(v) ? v.filter((x) => typeof x === 'string') : []
  } catch {
    return []
  }
}

function writeList(key: string, list: string[]) {
  try {
    localStorage.setItem(key, JSON.stringify(list))
  } catch {
    // só nesta sessão
  }
}

/** Filtro rápido de conteúdo +18 nas fontes da pesquisa. */
type AdultFilter = 'all' | 'no-adult' | 'only-adult'

export default function SearchPage() {
  const [params, setParams] = useSearchParams()
  const q = params.get('q') ?? ''
  const types = (params.get('tipos') ?? '').split(',').filter(Boolean) as ContentType[]
  // ?fonte=… vem do botão "pesquisar nesta fonte": vale só para esta pesquisa, sem mudar a escolha salva
  const single = params.get('fonte') ?? ''
  const [input, setInput] = useState(q)
  useEffect(() => setInput(q), [q])
  const { adultMode } = useAdultMode()
  const [chosen, setChosen] = useState<string[]>(() => readList(SOURCES_KEY))
  const [pickerOpen, setPickerOpen] = useState(false)
  const [recent, setRecent] = useState<string[]>(() => readList(RECENT_KEY))

  const providers = useQuery({
    queryKey: ['providers'],
    queryFn: async () => (await api.get<ProviderView[]>('/providers')).data,
  })
  const searchable = useMemo(() => (providers.data ?? []).filter((p) => p.enabled && p.supportsSearch && (adultMode || !p.adult)), [providers.data, adultMode])
  const adultCodes = useMemo(() => new Set(searchable.filter((p) => p.adult).map((p) => p.code)), [searchable])
  // fontes escolhidas que ainda existem; nenhuma = todas
  const selected = useMemo(() => chosen.filter((c) => searchable.some((p) => p.code === c)), [chosen, searchable])
  const codes = single ? [single] : selected
  const adultFilter: AdultFilter = !single && selected.length > 0 && adultCodes.size > 0
    ? selected.every((c) => adultCodes.has(c)) && selected.length === adultCodes.size ? 'only-adult'
      : selected.every((c) => !adultCodes.has(c)) && selected.length === searchable.length - adultCodes.size ? 'no-adult' : 'all'
    : 'all'

  const { data, isFetching, error, refetch } = useQuery({
    queryKey: ['search', q, types.join(','), codes.join(',')],
    queryFn: async () => (await api.get<SearchResponse>('/search', { params: { q, types: types.join(',') || undefined, providers: codes.join(',') || undefined } })).data,
    // espera a lista de fontes para não pesquisar em todas antes de saber quais foram escolhidas
    enabled: q.trim().length > 0 && !providers.isPending,
    // voltar de um título mostra os mesmos resultados, sem consultar as fontes de novo
    staleTime: 30 * 60_000,
    gcTime: 30 * 60_000,
  })
  useRestoreScroll(!!data)

  const keep = (extra: Record<string, string>) => ({
    ...(q ? { q } : {}), ...(types.length ? { tipos: types.join(',') } : {}), ...(single ? { fonte: single } : {}), ...extra,
  })
  const run = (text: string) => {
    const t = text.trim()
    if (!t) return
    const next = [t, ...recent.filter((r) => r.toLowerCase() !== t.toLowerCase())].slice(0, 12)
    setRecent(next)
    writeList(RECENT_KEY, next)
    setParams(keep({ q: t }))
  }
  const submit = (e: FormEvent) => {
    e.preventDefault()
    run(input)
  }
  const toggleType = (t: ContentType) => {
    const next = types.includes(t) ? types.filter((x) => x !== t) : [...types, t]
    const p = keep({})
    delete p.tipos
    setParams({ ...p, ...(next.length ? { tipos: next.join(',') } : {}) })
  }
  const choose = (list: string[]) => {
    const all = list.length === searchable.length ? [] : list
    setChosen(all)
    writeList(SOURCES_KEY, all)
    if (single) {
      const p = keep({})
      delete p.fonte
      setParams(p)
    }
  }
  const applyAdultFilter = (f: AdultFilter) => choose(
    f === 'all' ? [] : searchable.filter((p) => (f === 'only-adult') === adultCodes.has(p.code)).map((p) => p.code),
  )
  const removeRecent = (r: string) => {
    const next = recent.filter((x) => x !== r)
    setRecent(next)
    writeList(RECENT_KEY, next)
  }

  const singleName = single ? providers.data?.find((p) => p.code === single)?.name ?? 'Fonte indisponível' : null
  const label = single ? `Só em ${singleName}` : selected.length === 0 ? `Fontes: todas (${searchable.length})` : `Fontes: ${selected.length} de ${searchable.length}`

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-2xl font-bold text-white">Pesquisa global</h1>
        <p className="text-sm text-zinc-400">Pesquise em todas as fontes habilitadas ou escolha em quais. Resultados com tradução em português aparecem primeiro.</p>
      </div>
      <form onSubmit={submit} className="flex gap-2">
        <div className="relative flex-1">
          <Search className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-zinc-500" />
          <input autoFocus className="input py-3 pl-10 text-base" value={input} onChange={(e) => setInput(e.target.value)} placeholder="Ex.: Solo Leveling, Batman Absolute…" />
        </div>
        <button className="btn-primary px-5">Pesquisar</button>
      </form>
      <div className="flex flex-wrap items-center gap-2">
        <button className={cx('chip', (single || selected.length > 0) && 'chip-active')} onClick={() => setPickerOpen(true)}>
          <SlidersHorizontal className="h-3.5 w-3.5" /> {label}
        </button>
        {(single || selected.length > 0) && <button className="chip" onClick={() => choose([])}><X className="h-3 w-3" /> Usar todas</button>}
        <Link className="chip" to={`/buscar-em-extensoes${q ? `?q=${encodeURIComponent(q)}` : ''}`} title="Procura também nas extensões ainda não instaladas e ordena pela qualidade de leitura">
          <ScanSearch className="h-3.5 w-3.5" /> Buscar em todas as extensões
        </Link>
        {adultMode && adultCodes.size > 0 && !single && (
          <div className="flex rounded-full border border-ink-600 p-0.5 text-xs" role="group" aria-label="Conteúdo +18">
            {([['all', 'Tudo'], ['no-adult', 'Sem +18'], ['only-adult', 'Só +18']] as const).map(([f, text]) => (
              <button key={f} onClick={() => applyAdultFilter(f)}
                className={cx('rounded-full px-2.5 py-0.5 font-medium transition-colors', adultFilter === f
                  ? f === 'only-adult' ? 'bg-pink-500/20 text-pink-300' : 'bg-accent-600/20 text-accent-400'
                  : 'text-zinc-400 hover:text-white')}>
                {text}
              </button>
            ))}
          </div>
        )}
        <span className="mx-1 hidden h-5 w-px bg-ink-600 sm:block" />
        {TYPES.map((t) => (
          <button key={t} className={cx('chip', types.includes(t) && 'chip-active')} onClick={() => toggleType(t)}>{typeLabel[t]}</button>
        ))}
      </div>

      {!q && (
        <div className="space-y-4">
          {recent.length > 0 && (
            <div className="space-y-2">
              <div className="flex items-center gap-3">
                <h2 className="text-sm font-semibold text-zinc-300">Pesquisas recentes</h2>
                <button className="text-xs text-zinc-500 hover:text-white" onClick={() => { setRecent([]); writeList(RECENT_KEY, []) }}>Limpar</button>
              </div>
              <div className="flex flex-wrap gap-2">
                {recent.map((r) => (
                  <span key={r} className="chip pr-1.5">
                    <button className="flex items-center gap-1.5" onClick={() => run(r)}><History className="h-3 w-3 text-zinc-500" /> {r}</button>
                    <button className="text-zinc-500 hover:text-white" onClick={() => removeRecent(r)} aria-label={`Remover ${r}`}><X className="h-3 w-3" /></button>
                  </span>
                ))}
              </div>
            </div>
          )}
          <div className="flex flex-wrap gap-2">
            <span className="text-sm text-zinc-500">Experimente:</span>
            {EXAMPLES.map((e) => <button key={e} className="chip" onClick={() => run(e)}>{e}</button>)}
          </div>
        </div>
      )}

      {data && (
        <div className="flex flex-wrap gap-2">
          {data.providers.map((p, i) => (
            <span key={`${q}${p.code}`} title={p.message ?? ''} style={{ animationDelay: `calc(var(--t-stagger) * ${Math.min(i, 12)})` }} className={cx('badge-in inline-flex items-center gap-1.5 rounded-lg border px-2.5 py-1 text-xs',
              p.status === 'OK' ? 'border-emerald-500/30 text-emerald-300' : p.status === 'SKIPPED' ? 'border-ink-600 text-zinc-500' : 'border-amber-500/30 text-amber-300')}>
              {p.status === 'OK' ? <CheckCircle2 className="h-3.5 w-3.5" /> : p.status === 'TIMEOUT' ? <Clock className="h-3.5 w-3.5" /> : <AlertTriangle className="h-3.5 w-3.5" />}
              {p.name}{adultCodes.has(p.code) && <span className="font-bold text-pink-300">18+</span>}: {p.status === 'OK' ? `${p.count} resultado(s)` : p.status === 'SKIPPED' ? 'não consultada (limite)' : p.message}
              {p.status !== 'SKIPPED' && <span className="text-zinc-500">· {(p.tookMs / 1000).toFixed(1)}s</span>}
            </span>
          ))}
        </div>
      )}

      {isFetching && (
        <div className="flex items-center gap-3 text-sm text-zinc-400" role="status"><Nori pose="search" className="nori-sway w-16" /> Consultando fontes…</div>
      )}
      {error && <ErrorState message={errorMessage(error)} onRetry={refetch} />}
      {data && !isFetching && data.results.length === 0 && (
        <EmptyState title="Nenhum resultado" description="Tente outro nome, um título alternativo, outras fontes, ou procure nas extensões que você ainda não instalou."
          action={<Link className="btn-primary" to={`/buscar-em-extensoes?q=${encodeURIComponent(q)}`}><ScanSearch className="h-4 w-4" /> Buscar em todas as extensões</Link>} />
      )}
      {(isFetching || (data && data.results.length > 0)) && (
        <SkeletonCut key={q} loading={isFetching && !data} skeleton={<ResultsSkeleton />}>
          <div className={cx(RESULTS, isFetching && 'opacity-60')}>
            {data?.results.map((r) => <ResultCard key={r.key} result={r} adultCodes={adultCodes} />)}
          </div>
        </SkeletonCut>
      )}

      <SourcesPicker open={pickerOpen} onClose={() => setPickerOpen(false)} sources={searchable} adultCodes={adultCodes}
        selected={single ? [single] : selected} onApply={(list) => { choose(list); setPickerOpen(false) }} />
    </div>
  )
}

/** Volta para a mesma rolagem quando a página é reaberta pelo "voltar" do navegador. */
function useRestoreScroll(ready: boolean) {
  const { key } = useLocation()
  useLayoutEffect(() => {
    const saved = sessionStorage.getItem(`mangaverse:scroll:${key}`)
    if (ready && saved) window.scrollTo(0, Number(saved))
  }, [ready, key])
  useEffect(() => {
    // ao abrir um título, a página nova ainda dispara rolagem antes deste efeito sair: só grava enquanto a
    // entrada do histórico for a desta pesquisa
    const save = () => {
      if ((window.history.state as { key?: string } | null)?.key === key) sessionStorage.setItem(`mangaverse:scroll:${key}`, String(window.scrollY))
    }
    window.addEventListener('scroll', save, { passive: true })
    return () => window.removeEventListener('scroll', save)
  }, [key])
}

/** Escolha das fontes da pesquisa, com atalhos (todas, sem +18, só +18, só PT-BR). Fica salva neste navegador. */
function SourcesPicker({ open, onClose, sources, adultCodes, selected, onApply }: {
  open: boolean; onClose: () => void; sources: ProviderView[]; adultCodes: Set<string>; selected: string[]; onApply: (codes: string[]) => void
}) {
  const [sel, setSel] = useState<Set<string>>(new Set(selected))
  const [filter, setFilter] = useState('')
  useEffect(() => {
    if (open) { setSel(new Set(selected)); setFilter('') }
    // só ao abrir: a escolha em andamento não é refeita a cada mudança de fora
  }, [open])
  const toggle = (code: string) => setSel((s) => { const n = new Set(s); if (n.has(code)) n.delete(code); else n.add(code); return n })
  const codes = (pred: (p: ProviderView) => boolean) => new Set(sources.filter(pred).map((p) => p.code))
  const same = (a: Set<string>) => a.size === sel.size && [...a].every((c) => sel.has(c))
  const ptBr = codes((p) => (p.language ?? '').toLowerCase().startsWith('pt'))
  const noAdult = codes((p) => !adultCodes.has(p.code))
  const shown = sources.filter((p) => !filter.trim() || p.name.toLowerCase().includes(filter.trim().toLowerCase()))
  return (
    <Modal open={open} onClose={onClose} title="Pesquisar só nestas fontes">
      <div className="space-y-3">
        <p className="text-xs text-zinc-500">Nenhuma marcada = pesquisa em todas. A escolha fica salva neste navegador.</p>
        <div className="flex flex-wrap gap-2">
          <button className={cx('chip', sel.size === sources.length && 'chip-active')} onClick={() => setSel(new Set(sources.map((p) => p.code)))}>Todas</button>
          <button className={cx('chip', sel.size === 0 && 'chip-active')} onClick={() => setSel(new Set())}>Nenhuma</button>
          {adultCodes.size > 0 && <>
            <button className={cx('chip', sel.size > 0 && same(noAdult) && 'chip-active')} onClick={() => setSel(noAdult)}>Sem +18</button>
            <button className={cx('chip', sel.size > 0 && same(adultCodes) && 'border-pink-500 bg-pink-500/20 text-pink-300')} onClick={() => setSel(new Set(adultCodes))}>Só +18</button>
          </>}
          {ptBr.size > 0 && <button className={cx('chip', sel.size > 0 && same(ptBr) && 'chip-active')} onClick={() => setSel(ptBr)}>Só PT-BR</button>}
        </div>
        <div className="relative">
          <Search className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-zinc-500" />
          <input className="input pl-9" placeholder="Filtrar fontes" value={filter} onChange={(e) => setFilter(e.target.value)} />
        </div>
        <ul className="max-h-80 divide-y divide-ink-700 overflow-y-auto rounded-lg border border-ink-700">
          {shown.map((p) => (
            <li key={p.code}>
              <label className="flex cursor-pointer items-center gap-3 px-3 py-2 text-sm hover:bg-ink-800">
                <input type="checkbox" className="accent-accent-500" checked={sel.has(p.code)} onChange={() => toggle(p.code)} />
                <span className="flex-1 truncate">{p.name}</span>
                {adultCodes.has(p.code) && <Badge tone="red">18+</Badge>}
                {p.language && <span className="text-xs text-zinc-500">{languageLabel(p.language)}</span>}
              </label>
            </li>
          ))}
          {shown.length === 0 && <li className="p-4 text-center text-sm text-zinc-500">Nenhuma fonte.</li>}
        </ul>
        <button className="btn-primary w-full" onClick={() => onApply([...sel])}>
          {sel.size === 0 || sel.size === sources.length ? 'Pesquisar em todas' : `Pesquisar em ${sel.size} fonte(s)`}
        </button>
      </div>
    </Modal>
  )
}

const RESULTS = 'grid gap-4 md:grid-cols-2 2xl:grid-cols-3'

function ResultsSkeleton() {
  return (
    <div className={RESULTS}>
      {Array.from({ length: 6 }).map((_, i) => (
        <div key={i} className="card flex gap-4 p-3">
          <div className="skeleton h-40 w-28 shrink-0 rounded-lg" />
          <div className="flex-1 space-y-2.5 pt-1">
            <div className="skeleton h-4 w-3/4 rounded" />
            <div className="skeleton h-3 w-1/2 rounded" />
            <div className="skeleton h-14 rounded" />
          </div>
        </div>
      ))}
    </div>
  )
}

function ResultCard({ result: r, adultCodes }: { result: AggregatedResult; adultCodes: Set<string> }) {
  const primary = r.sources[0]
  const to = r.libraryContentId ? `/conteudo/${r.libraryContentId}` : `/titulo/${encodeURIComponent(primary.providerCode)}/${encodeURIComponent(primary.externalId)}`
  const adult = r.sources.some((s) => adultCodes.has(s.providerCode))
  return (
    <div className="card group flex gap-4 p-3 transition-colors hover:border-accent-500/40">
      <Link to={to} onClick={flyFrom} className="shrink-0"><div data-cover><Cover src={r.coverUrl} alt={r.title} className="h-40 w-28 rounded-lg" /></div></Link>
      <div className="flex min-w-0 flex-1 flex-col gap-2">
        <div>
          <Link to={to} className="line-clamp-2 font-semibold text-zinc-100 hover:text-white">{r.title}</Link>
          {r.altTitles.length > 0 && <p className="line-clamp-1 text-xs text-zinc-500">{r.altTitles.slice(0, 3).join(' · ')}</p>}
        </div>
        <div className="flex flex-wrap gap-1">
          {r.type && <Badge tone={r.type === 'COMIC' ? 'blue' : 'accent'}>{typeLabel[r.type]}</Badge>}
          {adult && <Badge tone="red">18+</Badge>}
          {r.hasPreferredLanguage && <Badge tone="green">PT-BR</Badge>}
          {r.libraryContentId && <Badge tone="amber">Na biblioteca</Badge>}
          {r.year && <Badge>{r.year}</Badge>}
          {r.publisher && <Badge>{r.publisher}</Badge>}
        </div>
        {r.description && <p className="line-clamp-3 text-xs leading-relaxed text-zinc-400">{r.description}</p>}
        <div className="mt-auto flex flex-wrap gap-1.5 pt-1">
          {r.sources.map((s) => (
            <Link key={s.providerCode + s.externalId} to={`/titulo/${encodeURIComponent(s.providerCode)}/${encodeURIComponent(s.externalId)}`}
              className={cx('rounded-md px-2 py-0.5 text-[11px] hover:text-white', adultCodes.has(s.providerCode) ? 'bg-pink-500/15 text-pink-200 hover:bg-pink-500/25' : 'bg-ink-700 text-zinc-300 hover:bg-ink-600')}
              title={s.languages.map(languageLabel).join(', ')}>
              {s.providerName}
            </Link>
          ))}
        </div>
      </div>
    </div>
  )
}
