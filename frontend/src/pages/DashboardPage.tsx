import { useQuery } from '@tanstack/react-query'
import { ArrowRight, BookOpen, BookMarked, CheckCircle2, Download, Heart, Library, Radar, Sparkles } from 'lucide-react'
import { useLayoutEffect, useRef, useState, type ReactNode } from 'react'
import { Link } from 'react-router'
import { api, errorMessage } from '../api/client'
import type { Dashboard } from '../api/types'
import { Nori } from '../components/Nori'
import { Spotlight } from '../components/Spotlight'
import { CardGridSkeleton, HorizontalRow, TitleCard, useCascade } from '../components/TitleCard'
import { RemoveFromHistoryButton } from '../components/RemoveFromHistoryButton'
import { RemoveFromLibraryButton } from '../components/RemoveFromLibraryButton'
import { Cover, ErrorState, ProgressBar, SectionTitle } from '../components/ui'
import { downloadStatusLabel, timeAgo } from '../lib/format'
import { useRemovedFromHistory } from '../lib/historyRemovals'
import { MS, reducedMotion, tween } from '../lib/motion'

export default function DashboardPage() {
  const { data, isLoading, error, refetch } = useQuery({
    queryKey: ['dashboard'],
    queryFn: async () => (await api.get<Dashboard>('/dashboard')).data,
    refetchInterval: 15_000,
  })
  const removed = useRemovedFromHistory()
  if (isLoading) return <CardGridSkeleton />
  if (error || !data) return <ErrorState message={errorMessage(error)} onRetry={refetch} />
  const s = data.stats
  const empty = s.titles === 0
  const reading = data.continueReading.filter(c => !removed.has(c.entryId))

  return (
    <div className="space-y-10">
      <div className="space-y-5">
        <h1 className="sr-only">Início</h1>
        {reading.length > 0 ? (
          <Spotlight label="Continuar lendo" slides={reading.slice(0, 6).map(c => ({
            title: c.title, coverUrl: c.coverUrl, to: `/ler/${c.chapterId}`, label: 'Continuar lendo',
            details: <div className="max-w-sm space-y-2">
              <p className="text-sm text-zinc-300">{c.chapterLabel} {c.totalPages > 0 && `· pág. ${c.page + 1}/${c.totalPages}`}</p>
              {(c.completed || c.totalPages > 0) && <ProgressBar value={c.completed ? 100 : (c.page + 1) / c.totalPages * 100} tone={c.completed ? 'green' : 'accent'} />}
            </div>,
            actions: <>
              <Link to={`/ler/${c.chapterId}`} className="btn-primary"><BookOpen size={17} /> Continuar</Link>
              <Link to={`/conteudo/${c.contentId}`} className="btn-secondary">Ver obra</Link>
              <RemoveFromHistoryButton entryId={c.entryId} title={c.title} />
              <RemoveFromLibraryButton entryId={c.entryId} contentId={c.contentId} title={c.title} />
            </>,
          }))} />
        ) : (
          <section className="welcome ink-panel">
            <div>
              <p className="kicker">MangaVerse</p>
              <h2>{empty ? 'Sua primeira leitura' : 'O que vamos ler hoje?'}</h2>
              <p className="max-w-md text-sm leading-relaxed text-zinc-300">{empty
                ? 'Procure um título nas suas fontes ou importe os volumes que você já tem.'
                : 'Escolha uma obra da biblioteca ou descubra os destaques do catálogo.'}</p>
            </div>
            <Nori pose={empty ? 'search' : 'read'} />
            <div className="spotlight-actions">
              <Link to={empty ? '/pesquisa' : '/biblioteca'} className="btn-primary">{empty ? 'Pesquisar' : 'Minha biblioteca'} <ArrowRight size={16} /></Link>
              <Link to={empty ? '/biblioteca?importar=1' : '/explorar'} className="btn-secondary">{empty ? 'Importar arquivos' : 'Explorar'}</Link>
            </div>
          </section>
        )}
        {!empty && <div className="stats">
          <Stat icon={<Library />} label="Títulos" value={s.titles} to="/biblioteca" />
          <Stat icon={<BookOpen />} label="Mangás" value={s.mangas} to="/biblioteca?tipo=mangas" />
          <Stat icon={<BookMarked />} label="HQs" value={s.comics} to="/biblioteca?tipo=COMIC" />
          <Stat icon={<Sparkles />} label="Lendo" value={s.reading} to="/biblioteca?status=READING" />
          <Stat icon={<CheckCircle2 />} label="Concluídos" value={s.completed} to="/biblioteca?status=COMPLETED" />
          <Stat icon={<Heart />} label="Favoritos" value={s.favorites} to="/biblioteca?favoritos=1" />
          <Stat icon={<Radar />} label="Monitorados" value={s.monitored} to="/biblioteca?monitorados=1" />
          <Stat icon={<Download />} label="Cap. baixados" value={s.chaptersDownloaded} to="/downloads" />
        </div>}
      </div>

      <Row title="Recentemente adicionados" items={data.recentlyAdded} />

      {data.latestChapters.length > 0 && (
        <section>
          <SectionTitle>Últimos capítulos encontrados</SectionTitle>
          <div className="card divide-y divide-ink-700">
            {data.latestChapters.slice(0, 8).map((n) => (
              <Link key={n.id} to={n.chapterId ? `/ler/${n.chapterId}` : `/conteudo/${n.contentId}`} className="flex items-center gap-3 px-4 py-3 hover:bg-ink-800">
                <Cover src={n.coverUrl} alt={n.contentTitle} className="h-12 w-9 shrink-0 rounded" />
                <span className="flex-1 text-sm text-zinc-200">{n.message}</span>
                <span className="shrink-0 text-xs text-zinc-500">{timeAgo(n.createdAt)}</span>
              </Link>
            ))}
          </div>
        </section>
      )}

      {data.activeDownloads.length > 0 && (
        <section>
          <SectionTitle action={<Link to="/downloads" className="text-sm text-accent-400 hover:underline">Ver todos</Link>}>Downloads em andamento</SectionTitle>
          <div className="grid gap-3 md:grid-cols-2">
            {data.activeDownloads.map((d) => (
              <div key={d.id} className="card flex items-center gap-3 p-3">
                <Cover src={d.coverUrl} alt={d.contentTitle} className="h-14 w-10 shrink-0 rounded" />
                <div className="min-w-0 flex-1 space-y-1.5">
                  <div className="flex justify-between gap-2 text-sm"><span className="truncate">{d.contentTitle} — {d.chapterLabel}</span><span className="shrink-0 text-zinc-400">{downloadStatusLabel[d.status]}</span></div>
                  <ProgressBar value={d.progress} />
                </div>
              </div>
            ))}
          </div>
        </section>
      )}

      <Row title="Mangás favoritos" items={data.favoriteMangas} />
      <Row title="HQs favoritas" items={data.favoriteComics} />
    </div>
  )
}

function Stat({ icon, label, value, to }: { icon: ReactNode; label: string; value: number; to: string }) {
  return (
    <Link to={to}>
      <span className="flex items-center gap-2 font-bold tabular-nums text-white">{icon}<CountUp value={value} /></span>
      <span className="text-xs text-zinc-400">{label}</span>
    </Link>
  )
}

/** Os números já contaram nesta sessão? (só a primeira abertura do Início conta) */
const COUNTED = 'mangaverse:stats:counted'
function wasCounted(): boolean {
  try { return sessionStorage.getItem(COUNTED) === '1' } catch { return true }
}

/** Número que conta de zero até o valor. O leitor de tela recebe só o valor final. */
function CountUp({ value }: { value: number }) {
  const ref = useRef<HTMLSpanElement>(null)
  const [count] = useState(() => !wasCounted() && !reducedMotion())
  const done = useRef(!count)
  useLayoutEffect(() => {
    const el = ref.current
    if (done.current || !el || value === 0) return
    el.textContent = '0'
    const finish = () => {
      done.current = true
      el.textContent = String(value)
      try { sessionStorage.setItem(COUNTED, '1') } catch { /* sem armazenamento, conta de novo na próxima */ }
    }
    const stop = tween(0, value, MS.count, (v) => { el.textContent = String(Math.round(v)) }, finish)
    return () => { stop(); el.textContent = String(value) }
  }, [value])
  return <><span ref={ref} aria-hidden="true">{value}</span><span className="sr-only">{value}</span></>
}

function Row({ title, items }: { title: string; items: Dashboard['recentlyAdded'] }) {
  const order = useCascade(`inicio:${title}`, items.length > 0)
  if (!items.length) return null
  return (
    <section>
      <SectionTitle>{title}</SectionTitle>
      <HorizontalRow>
        {items.map((i, n) => (
          <TitleCard key={i.entryId} to={`/conteudo/${i.contentId}`} title={i.title} coverUrl={i.coverUrl} type={i.type}
            progress={i.progressPercent} subtitle={`${i.readChapters}/${i.totalChapters} lidos`} order={order(n)} />
        ))}
      </HorizontalRow>
    </section>
  )
}
