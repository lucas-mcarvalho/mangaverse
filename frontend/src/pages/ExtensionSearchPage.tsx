import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { BookOpen, CircleCheck, CircleX, Download, Loader2, ScanSearch, Square } from 'lucide-react'
import { useState, type FormEvent } from 'react'
import { Link, useSearchParams } from 'react-router'
import { api, errorMessage } from '../api/client'
import type { ExtensionSearchResponse, ExtensionSearchRow } from '../api/types'
import { Nori } from '../components/Nori'
import { useToast } from '../components/Toast'
import { Badge, Cover, EmptyState, ErrorState, ProgressBar, Spinner } from '../components/ui'
import { cx, languageLabel, timeAgo } from '../lib/format'

const KEY = ['extension-search']

const LIMITS = [
  { value: 30, label: '30 extensões (mais rápido)' },
  { value: 60, label: '60 extensões' },
  { value: -1, label: 'Todas as extensões (demora)' },
]

const statusText: Record<string, string> = {
  PENDING: 'Na fila', RUNNING: 'Procurando', DONE: 'Concluída', CANCELLED: 'Cancelada', FAILED: 'Falhou',
}

function scoreTone(r: ExtensionSearchRow): 'green' | 'amber' | 'red' {
  if (!r.pageTestOk || r.score < 40) return 'red'
  return r.score >= 70 ? 'green' : 'amber'
}

function scoreDetail(r: ExtensionSearchRow): string {
  return `Cobertura ${r.coverageScore}/40 · Atualização ${r.freshnessScore}/20 · Leitura ${r.pageTestScore}/15 · Idioma ${r.languageScore}/15 · Velocidade ${r.latencyScore}/10`
    + (r.latencyMs != null ? ` (${(r.latencyMs / 1000).toFixed(1)} s)` : '')
}

/**
 * Busca em todas as extensões: procura o título nas fontes instaladas e nas extensões ainda não instaladas do
 * repositório e mostra as que têm a obra, da melhor para a pior. O usuário escolhe qual instalar.
 */
export default function ExtensionSearchPage() {
  const qc = useQueryClient()
  const toast = useToast()
  const [params] = useSearchParams()
  const [input, setInput] = useState(params.get('q') ?? '')
  const [limit, setLimit] = useState(30)
  const onError = (e: unknown) => toast.error(errorMessage(e))

  const { data, isLoading, error, refetch } = useQuery({
    queryKey: KEY,
    queryFn: async () => (await api.get<ExtensionSearchResponse>('/extension-search')).data,
    refetchInterval: (q) => {
      const s = q.state.data?.search?.status
      return s === 'PENDING' || s === 'RUNNING' ? 2000 : false
    },
  })
  const search = data?.search
  const active = search?.status === 'PENDING' || search?.status === 'RUNNING'
  const results = data?.results ?? []

  const start = useMutation({
    mutationFn: async (query: string) => (await api.post<ExtensionSearchResponse>('/extension-search', { query, limit })).data,
    onSuccess: (r) => qc.setQueryData(KEY, r), onError,
  })
  const cancel = useMutation({
    mutationFn: async () => (await api.delete<ExtensionSearchResponse>('/extension-search')).data,
    onSuccess: (r) => { qc.setQueryData(KEY, r); toast.info('Cancelando… a extensão em teste será desinstalada.') }, onError,
  })
  const install = useMutation({
    mutationFn: (row: ExtensionSearchRow) => api.post(`/sources/suwayomi/extensions/${encodeURIComponent(row.pkgName!)}/install`),
    onSuccess: (_, row) => {
      toast.success(`${row.extensionName ?? 'Extensão'} instalada. Já dá para abrir o título.`)
      qc.invalidateQueries({ queryKey: KEY })
      qc.invalidateQueries({ queryKey: ['providers'] })
    },
    onError,
  })

  const submit = (e: FormEvent) => {
    e.preventDefault()
    const q = input.trim()
    if (q.length >= 2) start.mutate(q)
  }

  const progress = search && search.total > 0 ? (search.done / search.total) * 100 : 0

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-2xl font-bold text-white">Buscar em todas as extensões</h1>
        <p className="text-sm text-zinc-400">
          Digite o nome de um título: o MangaVerse procura nas fontes instaladas e testa as extensões ainda não instaladas
          (nos seus idiomas). Cada fonte que tem a obra ganha uma nota com um teste real de leitura. Nada fica instalado:
          escolha a melhor e toque em <span className="text-zinc-200">Instalar</span>.
        </p>
      </div>

      <form onSubmit={submit} className="flex flex-col gap-2 sm:flex-row">
        <div className="relative flex-1">
          <ScanSearch className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-zinc-500" />
          <input autoFocus className="input py-3 pl-10 text-base" value={input} onChange={(e) => setInput(e.target.value)}
            placeholder="Ex.: Solo Leveling, Berserk…" disabled={active} />
        </div>
        <select className="input py-3 sm:w-60" value={limit} onChange={(e) => setLimit(Number(e.target.value))} disabled={active}
          aria-label="Quantas extensões testar">
          {LIMITS.map((l) => <option key={l.value} value={l.value}>{l.label}</option>)}
        </select>
        {active ? (
          <button type="button" className="btn-secondary px-5" disabled={cancel.isPending} onClick={() => cancel.mutate()}>
            {cancel.isPending ? <Loader2 className="h-4 w-4 animate-spin" /> : <Square className="h-4 w-4" />} Cancelar
          </button>
        ) : (
          <button className="btn-primary px-5" disabled={start.isPending || input.trim().length < 2}>
            {start.isPending ? <Loader2 className="h-4 w-4 animate-spin" /> : <ScanSearch className="h-4 w-4" />} Buscar
          </button>
        )}
      </form>

      {error && <ErrorState message={errorMessage(error)} onRetry={refetch} />}
      {isLoading && <div className="flex justify-center py-6"><Spinner /></div>}

      {search && (
        <div className="card space-y-3 p-4">
          <div className="flex flex-wrap items-center gap-2">
            <span className="font-medium text-zinc-100">“{search.query}”</span>
            <Badge tone={active ? 'accent' : search.status === 'DONE' ? 'green' : search.status === 'FAILED' ? 'red' : 'zinc'}>{statusText[search.status]}</Badge>
            {search.finishedAt && <span className="text-xs text-zinc-500">{timeAgo(search.finishedAt)}</span>}
          </div>
          {active && (
            <div className="flex items-center gap-3">
            <Nori pose="search" className="nori-sway w-14" />
            <div className="min-w-0 flex-1 space-y-1.5">
              <div className="flex justify-between gap-2 text-xs text-zinc-400">
                <span className="truncate">{search.currentSource ? <>Testando <span className="text-zinc-200">{search.currentSource}</span></> : 'Preparando…'}</span>
                <span className="shrink-0">{search.done} de {search.total || '…'}</span>
              </div>
              <ProgressBar value={progress} />
            </div>
            </div>
          )}
          {search.error && <p className="text-sm text-red-300">{search.error}</p>}
          {search.log.length > 0 && (
            <details className="rounded-lg border border-ink-700 bg-ink-900/40 text-xs">
              <summary className="cursor-pointer px-3 py-2 text-zinc-400">Registro</summary>
              <ol className="max-h-48 space-y-0.5 overflow-y-auto px-3 pb-2 font-mono text-zinc-400">
                {search.log.slice().reverse().map((l, i) => <li key={i}>{l}</li>)}
              </ol>
            </details>
          )}
        </div>
      )}

      {search && results.length === 0 && !isLoading && (
        <EmptyState title={active ? 'Procurando…' : 'Nenhuma extensão tem esse título'}
          description={active ? 'As fontes que têm o título aparecem aqui conforme são testadas.'
            : 'Tente outro nome (ou o nome em inglês/japonês), ou teste mais extensões.'} />
      )}

      {results.length > 0 && (
        <ol className="grid gap-3 lg:grid-cols-2">
          {results.map((r, i) => (
            <li key={r.id} className="card flex gap-3 p-3">
              <Cover src={r.coverUrl} alt={r.remoteTitle ?? ''} className="h-32 w-24 shrink-0 rounded-md" />
              <div className="min-w-0 flex-1 space-y-2">
                <div className="flex items-start justify-between gap-2">
                  <div className="min-w-0">
                    <p className="truncate font-semibold text-zinc-100">
                      <span className="mr-1 text-zinc-500">{i + 1}.</span>{r.extensionName ?? r.sourceName ?? r.providerCode}
                    </p>
                    <p className="truncate text-xs text-zinc-400">
                      {languageLabel(r.language)}{r.sourceName && r.sourceName !== r.extensionName ? ` · ${r.sourceName}` : ''}
                    </p>
                    <p className="truncate text-sm text-zinc-300" title={r.remoteTitle ?? undefined}>{r.remoteTitle}</p>
                  </div>
                  <span title={scoreDetail(r)}><Badge tone={scoreTone(r)} className="text-sm">{r.score}</Badge></span>
                </div>
                <div className="flex flex-wrap gap-1.5">
                  {r.wasInstalled ? <Badge tone="blue">Já instalada</Badge> : r.installed ? <Badge tone="green">Instalada agora</Badge> : <Badge>Não instalada</Badge>}
                  {!r.exact && <Badge tone="amber">Nome parecido</Badge>}
                </div>
                <dl className="grid grid-cols-3 gap-2 text-xs">
                  <div><dt className="text-zinc-500">Capítulos</dt><dd>{r.chapterCount}</dd></div>
                  <div><dt className="text-zinc-500">Último</dt><dd>{r.lastChapter ?? '—'}</dd></div>
                  <div><dt className="text-zinc-500">Atualizado</dt><dd>{r.lastUpdate ? timeAgo(r.lastUpdate) : '—'}</dd></div>
                </dl>
                <div className="text-sm">
                  {r.pageTestOk
                    ? <span className="inline-flex items-center gap-1 text-emerald-300"><CircleCheck className="h-4 w-4" /> Leitura funcionando</span>
                    : <span className="inline-flex items-start gap-1 text-red-300"><CircleX className="mt-0.5 h-4 w-4 shrink-0" /> <span className="text-xs">{r.pageTestError ?? 'Leitura falhou'}</span></span>}
                </div>
                <div className="flex flex-wrap gap-2">
                  {r.installed ? (
                    <Link className={cx(r.pageTestOk ? 'btn-primary' : 'btn-secondary', 'px-3 py-1.5 text-xs')}
                      to={`/titulo/${encodeURIComponent(r.providerCode)}/${encodeURIComponent(r.externalId)}`}>
                      <BookOpen className="h-3.5 w-3.5" /> Abrir título
                    </Link>
                  ) : r.pkgName ? (
                    <button className={cx(r.pageTestOk ? 'btn-primary' : 'btn-secondary', 'px-3 py-1.5 text-xs')}
                      disabled={install.isPending} onClick={() => install.mutate(r)}
                      title={r.pageTestOk ? undefined : 'O teste de leitura falhou nesta fonte'}>
                      {install.isPending && install.variables?.id === r.id ? <Loader2 className="h-3.5 w-3.5 animate-spin" /> : <Download className="h-3.5 w-3.5" />} Instalar extensão
                    </button>
                  ) : null}
                </div>
              </div>
            </li>
          ))}
        </ol>
      )}
    </div>
  )
}
