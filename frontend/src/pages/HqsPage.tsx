import { useQuery } from '@tanstack/react-query'
import { ScanSearch, Search } from 'lucide-react'
import { useEffect, useState, type FormEvent } from 'react'
import { Link, useSearchParams } from 'react-router'
import { api } from '../api/client'
import type { AggregatedResult, SearchResponse } from '../api/types'
import { Nori } from '../components/Nori'
import { flyFrom } from '../components/TitleCard'
import { Badge, Cover, EmptyState, ErrorState } from '../components/ui'
import { cx } from '../lib/format'

type Studio = 'marvel' | 'dc'

const STUDIOS: Record<Studio, { label: string; publisher: RegExp; tone: 'red' | 'blue'; picks: string[] }> = {
  marvel: {
    label: 'Marvel',
    publisher: /marvel/i,
    tone: 'red',
    picks: ['Incrível Hulk', 'Homem-Aranha', 'X-Men', 'Vingadores', 'Thor', 'Homem de Ferro', 'Capitão América', 'Demolidor',
      'Wolverine', 'Deadpool', 'Guardiões da Galáxia', 'Quarteto Fantástico', 'Pantera Negra', 'Doutor Estranho', 'Venom', 'Thanos'],
  },
  dc: {
    label: 'DC Comics',
    publisher: /\bdc\b|detective comics|vertigo/i,
    tone: 'blue',
    picks: ['Batman', 'Superman', 'Mulher-Maravilha', 'Flash', 'Lanterna Verde', 'Aquaman', 'Liga da Justiça', 'Coringa',
      'Arlequina', 'Watchmen', 'Sandman', 'Jovens Titãs', 'Asa Noturna', 'Shazam', 'Supergirl', 'Cavaleiro das Trevas'],
  },
}

/** Mantém o que a fonte diz ser da editora escolhida; sem editora informada, fica (muitas fontes não informam). */
function matches(r: AggregatedResult, studio: Studio) {
  if (!r.publisher) return true
  return STUDIOS[studio].publisher.test(r.publisher)
}

export default function HqsPage() {
  const [params, setParams] = useSearchParams()
  const studio: Studio = params.get('editora') === 'dc' ? 'dc' : 'marvel'
  const q = params.get('q') ?? ''
  const [input, setInput] = useState(q)
  useEffect(() => setInput(q), [q])
  const cfg = STUDIOS[studio]

  const { data, isFetching, error, refetch } = useQuery({
    queryKey: ['hqs', studio, q],
    queryFn: async () => (await api.get<SearchResponse>('/search', { params: { q, types: 'COMIC' } })).data,
    enabled: q.trim().length > 0,
    staleTime: 30 * 60_000,
  })
  const results = (data?.results ?? []).filter((r) => matches(r, studio))

  const go = (next: { editora?: Studio; q?: string }) => {
    const p: Record<string, string> = { editora: next.editora ?? studio }
    const text = next.q ?? q
    if (text) p.q = text
    setParams(p)
  }
  const submit = (e: FormEvent) => {
    e.preventDefault()
    if (input.trim()) go({ q: input.trim() })
  }

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-2xl font-bold text-white">HQs Marvel e DC</h1>
        <p className="text-sm text-zinc-400">Quadrinhos de super-heróis em um só lugar. Escolha a editora, um personagem ou pesquise. Resultados em português aparecem primeiro.</p>
      </div>

      <div className="flex gap-2" role="tablist" aria-label="Editora">
        {(Object.keys(STUDIOS) as Studio[]).map((s) => (
          <button key={s} role="tab" aria-selected={studio === s} className={cx('chip px-4 py-2 text-sm', studio === s && 'chip-active')} onClick={() => go({ editora: s })}>
            {STUDIOS[s].label}
          </button>
        ))}
      </div>

      <form onSubmit={submit} className="flex gap-2">
        <div className="relative flex-1">
          <Search className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-zinc-500" />
          <input className="input py-3 pl-10 text-base" value={input} onChange={(e) => setInput(e.target.value)} placeholder={`Ex.: ${cfg.picks[0]}, ${cfg.picks[1]}…`} />
        </div>
        <button className="btn-primary px-5">Pesquisar</button>
      </form>

      <div className="flex flex-wrap gap-2">
        {cfg.picks.map((p) => (
          <button key={p} className={cx('chip', q.toLowerCase() === p.toLowerCase() && 'chip-active')} onClick={() => go({ q: p })}>{p}</button>
        ))}
      </div>

      {!q.trim() && <EmptyState title={`Escolha um personagem da ${cfg.label}`} description="Ou digite um título acima para pesquisar nas fontes de HQ." />}
      {q.trim() && isFetching && <div className="flex items-center gap-3 text-sm text-zinc-400" role="status"><Nori pose="search" className="nori-sway w-16" /> Pesquisando “{q}”…</div>}
      {q.trim() && error && <ErrorState message="Não foi possível pesquisar agora." onRetry={() => refetch()} />}
      {q.trim() && data && !isFetching && (
        results.length === 0
          ? <EmptyState title="Nada encontrado nas fontes habilitadas" description="Procure também nas extensões ainda não instaladas." />
          : (
            <div className="grid grid-cols-2 gap-4 sm:grid-cols-3 md:grid-cols-4 xl:grid-cols-6">
              {results.map((r) => {
                const primary = r.sources[0]
                const to = r.libraryContentId ? `/conteudo/${r.libraryContentId}` : `/titulo/${encodeURIComponent(primary.providerCode)}/${encodeURIComponent(primary.externalId)}`
                return (
                  <Link key={r.key} to={to} onClick={flyFrom} className="group space-y-2">
                    <div data-cover className="transition-transform group-hover:scale-[1.02]"><Cover src={r.coverUrl} alt={r.title} className="aspect-[2/3] w-full rounded-lg" /></div>
                    <div className="line-clamp-2 text-sm font-medium text-zinc-100 group-hover:text-white">{r.title}</div>
                    <div className="flex flex-wrap gap-1">
                      {r.hasPreferredLanguage && <Badge tone="green">PT-BR</Badge>}
                      {r.publisher && <Badge tone={cfg.tone}>{r.publisher}</Badge>}
                      {r.libraryContentId && <Badge tone="amber">Na biblioteca</Badge>}
                    </div>
                  </Link>
                )
              })}
            </div>
          )
      )}

      {q.trim() && (
        <Link className="chip inline-flex" to={`/buscar-em-extensoes?q=${encodeURIComponent(q)}`}>
          <ScanSearch className="h-3.5 w-3.5" /> Buscar “{q}” em todas as extensões
        </Link>
      )}
    </div>
  )
}
