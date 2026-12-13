import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Check, CircleCheck, CircleX, Crosshair, Link2, Loader2, Square, Trash2 } from 'lucide-react'
import { api, errorMessage } from '../api/client'
import type { SourceHuntResponse, SourceRankingRow } from '../api/types'
import { cx, languageLabel, timeAgo } from '../lib/format'
import { Modal } from './Modal'
import { useToast } from './Toast'
import { Badge, EmptyState, ProgressBar, Spinner } from './ui'

const huntKey = (contentId: string) => ['source-hunt', contentId]

/** Estado da caçada de um título; consulta a cada 2 s enquanto ela estiver em andamento. */
export function useSourceHunt(contentId: string, enabled = true) {
  return useQuery({
    queryKey: huntKey(contentId),
    queryFn: async () => (await api.get<SourceHuntResponse>(`/contents/${contentId}/source-hunt`)).data,
    enabled,
    refetchInterval: (q) => {
      const status = q.state.data?.hunt?.status
      return status === 'PENDING' || status === 'RUNNING' ? 2000 : false
    },
  })
}

const statusText: Record<string, string> = {
  PENDING: 'Na fila', RUNNING: 'Caçando', DONE: 'Concluída', CANCELLED: 'Cancelada', FAILED: 'Falhou',
}

function scoreTone(row: SourceRankingRow): 'green' | 'amber' | 'red' {
  if (!row.pageTestOk || row.score < 40) return 'red'
  return row.score >= 70 ? 'green' : 'amber'
}

function scoreDetail(r: SourceRankingRow): string {
  return `Cobertura ${r.coverageScore}/40 · Atualização ${r.freshnessScore}/20 · Leitura ${r.pageTestScore}/15 · Idioma ${r.languageScore}/15 · Velocidade ${r.latencyScore}/10`
    + (r.latencyMs != null ? ` (${(r.latencyMs / 1000).toFixed(1)} s)` : '')
}

/**
 * Painel "Caçar a melhor fonte": progresso ao vivo, cancelar e ranking das fontes com nota de qualidade.
 * Nada é vinculado sozinho: o usuário escolhe a fonte em "Usar esta fonte".
 */
export function SourceHuntPanel({ contentId, open, onClose, onLinked }: { contentId: string; open: boolean; onClose: () => void; onLinked: () => void }) {
  const qc = useQueryClient()
  const toast = useToast()
  const { data, isLoading } = useSourceHunt(contentId, open)
  const hunt = data?.hunt
  const active = hunt?.status === 'PENDING' || hunt?.status === 'RUNNING'
  const refresh = () => qc.invalidateQueries({ queryKey: huntKey(contentId) })
  const onError = (e: unknown) => toast.error(errorMessage(e))

  const start = useMutation({
    mutationFn: async () => (await api.post<SourceHuntResponse>(`/contents/${contentId}/source-hunt`)).data,
    onSuccess: (r) => qc.setQueryData(huntKey(contentId), r), onError,
  })
  const cancel = useMutation({
    mutationFn: async () => (await api.delete<SourceHuntResponse>(`/contents/${contentId}/source-hunt`)).data,
    onSuccess: (r) => { qc.setQueryData(huntKey(contentId), r); toast.info('Cancelando… as extensões temporárias serão desinstaladas.') }, onError,
  })
  const use = useMutation({
    mutationFn: (row: SourceRankingRow) => api.post(`/contents/${contentId}/sources`, { providerCode: row.providerCode, externalId: row.externalId }),
    onSuccess: (_, row) => { toast.success(`${row.sourceName ?? 'Fonte'} vinculada.`); refresh(); onLinked() }, onError,
  })
  const uninstall = useMutation({
    mutationFn: (pkg: string) => api.post(`/sources/suwayomi/extensions/${encodeURIComponent(pkg)}/uninstall`),
    onSuccess: () => { toast.success('Extensão desinstalada.'); refresh() }, onError,
  })

  const progress = hunt && hunt.total > 0 ? (hunt.done / hunt.total) * 100 : 0
  const ranking = data?.ranking ?? []

  const actions = (row: SourceRankingRow) => (
    <div className="flex flex-wrap justify-end gap-1.5">
      {row.linked ? (
        <Badge tone="green"><Check className="h-3 w-3" /> Em uso</Badge>
      ) : row.installed ? (
        <button className={cx(row.pageTestOk ? 'btn-primary' : 'btn-secondary', 'px-2.5 py-1 text-xs')} disabled={use.isPending}
          onClick={() => use.mutate(row)} title={row.pageTestOk ? undefined : 'O teste de leitura falhou nesta fonte'}>
          {use.isPending && use.variables?.id === row.id ? <Loader2 className="h-3.5 w-3.5 animate-spin" /> : <Link2 className="h-3.5 w-3.5" />} Usar esta fonte
        </button>
      ) : (
        <Badge>Desinstalada</Badge>
      )}
      {!row.pageTestOk && row.canUninstall && row.pkgName && (
        <button className="btn-ghost px-2 py-1 text-xs text-red-300" disabled={uninstall.isPending}
          onClick={() => confirm(`Desinstalar a extensão de ${row.sourceName ?? row.pkgName}?`) && uninstall.mutate(row.pkgName!)}>
          <Trash2 className="h-3.5 w-3.5" /> Desinstalar
        </button>
      )}
    </div>
  )

  const readTest = (row: SourceRankingRow) => row.pageTestOk
    ? <span className="inline-flex items-center gap-1 text-emerald-300"><CircleCheck className="h-4 w-4" /> Lê</span>
    : <span className="inline-flex items-start gap-1 text-red-300"><CircleX className="mt-0.5 h-4 w-4 shrink-0" /> <span className="text-xs">{row.pageTestError ?? 'Falhou'}</span></span>

  return (
    <Modal open={open} onClose={onClose} title="Caçar a melhor fonte" wide>
      <div className="space-y-5">
        <div className="space-y-3">
          <p className="text-sm text-zinc-400">
            Procura o título nas fontes instaladas e testa extensões ainda não instaladas do repositório (seus idiomas primeiro).
            Cada fonte recebe uma nota com um teste real de leitura. As boas ficam instaladas para você escolher; as outras são removidas.
          </p>
          <div className="flex flex-wrap items-center gap-2">
            {active ? (
              <button className="btn-secondary" disabled={cancel.isPending} onClick={() => cancel.mutate()}>
                {cancel.isPending ? <Loader2 className="h-4 w-4 animate-spin" /> : <Square className="h-4 w-4" />} Cancelar
              </button>
            ) : (
              <button className="btn-primary" disabled={start.isPending || isLoading} onClick={() => start.mutate()}>
                {start.isPending ? <Loader2 className="h-4 w-4 animate-spin" /> : <Crosshair className="h-4 w-4" />} {hunt ? 'Caçar de novo' : 'Começar a caçada'}
              </button>
            )}
            {hunt && <Badge tone={active ? 'accent' : hunt.status === 'DONE' ? 'green' : hunt.status === 'FAILED' ? 'red' : 'zinc'}>{statusText[hunt.status]}</Badge>}
            {hunt?.finishedAt && <span className="text-xs text-zinc-500">{timeAgo(hunt.finishedAt)}</span>}
          </div>
          {hunt && active && (
            <div className="space-y-1.5">
              <div className="flex justify-between gap-2 text-xs text-zinc-400">
                <span className="truncate">{hunt.currentSource ? <>Testando <span className="text-zinc-200">{hunt.currentSource}</span></> : 'Preparando…'}</span>
                <span className="shrink-0">{hunt.done} de {hunt.total || '…'}</span>
              </div>
              <ProgressBar value={progress} />
            </div>
          )}
          {hunt?.error && <p className="text-sm text-red-300">{hunt.error}</p>}
          {hunt && hunt.log.length > 0 && (
            <details className="rounded-lg border border-ink-700 bg-ink-900/40 text-xs" open={active}>
              <summary className="cursor-pointer px-3 py-2 text-zinc-400">Registro</summary>
              <ol className="max-h-40 space-y-0.5 overflow-y-auto px-3 pb-2 font-mono text-zinc-400">
                {hunt.log.slice().reverse().map((l, i) => <li key={i}>{l}</li>)}
              </ol>
            </details>
          )}
        </div>

        <div className="space-y-2">
          <h4 className="font-semibold text-zinc-100">Ranking</h4>
          {isLoading ? <div className="flex justify-center py-6"><Spinner /></div> : ranking.length === 0 ? (
            <EmptyState title={active ? 'Avaliando fontes…' : 'Nenhuma fonte avaliada ainda'}
              description={active ? 'As fontes aparecem aqui conforme são testadas.' : 'Comece a caçada para testar as fontes deste título.'} />
          ) : (
            <>
              {/* Celular: cartões */}
              <ul className="space-y-2 sm:hidden">
                {ranking.map((r) => (
                  <li key={r.id} className={cx('card space-y-2 p-3', !r.installed && 'opacity-60')}>
                    <div className="flex items-start justify-between gap-2">
                      <div className="min-w-0">
                        <p className="truncate font-medium text-zinc-100">{r.sourceName ?? r.providerCode}</p>
                        <p className="text-xs text-zinc-500">{languageLabel(r.language)}</p>
                      </div>
                      <Badge tone={scoreTone(r)} className="text-sm" ><span title={scoreDetail(r)}>{r.score}</span></Badge>
                    </div>
                    <dl className="grid grid-cols-3 gap-2 text-xs">
                      <div><dt className="text-zinc-500">Capítulos</dt><dd>{r.chapterCount}</dd></div>
                      <div><dt className="text-zinc-500">Último</dt><dd>{r.lastChapter ?? '—'}</dd></div>
                      <div><dt className="text-zinc-500">Atualizado</dt><dd>{r.lastUpdate ? timeAgo(r.lastUpdate) : '—'}</dd></div>
                    </dl>
                    <div className="text-sm">{readTest(r)}</div>
                    {actions(r)}
                  </li>
                ))}
              </ul>
              {/* Telas maiores: tabela */}
              <div className="hidden overflow-x-auto sm:block">
                <table className="w-full text-left text-sm">
                  <thead className="text-xs uppercase text-zinc-500">
                    <tr>
                      <th className="py-2 pr-3 font-medium">Fonte</th>
                      <th className="py-2 pr-3 font-medium">Idioma</th>
                      <th className="py-2 pr-3 text-right font-medium">Caps.</th>
                      <th className="py-2 pr-3 text-right font-medium">Último</th>
                      <th className="py-2 pr-3 font-medium">Atualizado</th>
                      <th className="py-2 pr-3 font-medium">Leitura</th>
                      <th className="py-2 pr-3 text-right font-medium">Nota</th>
                      <th className="py-2" />
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-ink-700">
                    {ranking.map((r) => (
                      <tr key={r.id} className={cx(!r.installed && 'opacity-60')}>
                        <td className="max-w-[12rem] py-2 pr-3">
                          <p className="truncate font-medium text-zinc-100">{r.sourceName ?? r.providerCode}</p>
                          {r.remoteTitle && <p className="truncate text-xs text-zinc-500">{r.remoteTitle}</p>}
                        </td>
                        <td className="py-2 pr-3 text-zinc-300">{languageLabel(r.language)}</td>
                        <td className="py-2 pr-3 text-right tabular-nums">{r.chapterCount}</td>
                        <td className="py-2 pr-3 text-right tabular-nums">{r.lastChapter ?? '—'}</td>
                        <td className="py-2 pr-3 text-zinc-300">{r.lastUpdate ? timeAgo(r.lastUpdate) : '—'}</td>
                        <td className="max-w-[12rem] py-2 pr-3">{readTest(r)}</td>
                        <td className="py-2 pr-3 text-right"><span title={scoreDetail(r)}><Badge tone={scoreTone(r)}>{r.score}</Badge></span></td>
                        <td className="py-2">{actions(r)}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </>
          )}
        </div>
      </div>
    </Modal>
  )
}
