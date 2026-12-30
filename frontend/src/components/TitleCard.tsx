import { Play } from 'lucide-react'
import { useState, type MouseEvent, type ReactNode } from 'react'
import { Link } from 'react-router'
import type { ContentType } from '../api/types'
import { launchCover } from '../lib/coverFlight'
import { cx, typeLabel } from '../lib/format'
import { useTilt } from '../lib/useTilt'
import type { GridLayout } from './FlipGrid'
import { Cover, ProgressBar } from './ui'

/** Clique comum (não o que abre em outra aba): a capa sai voando para a página do título. */
export function flyFrom(e: MouseEvent<HTMLElement>) {
  if (e.defaultPrevented || e.button !== 0 || e.metaKey || e.ctrlKey || e.shiftKey || e.altKey) return
  launchCover(e.currentTarget.querySelector<HTMLElement>('[data-cover]'))
}

export function TitleCard({ to, title, coverUrl, type, subtitle, progress, badges, overlay, layout = 'grid', order, onContinue }: {
  to: string; title: string; coverUrl: string | null; type?: ContentType | null; subtitle?: ReactNode
  progress?: number; badges?: ReactNode; overlay?: ReactNode; layout?: GridLayout
  /** Posição na cascata de entrada; `null` = a lista já apareceu antes, entra sem animação. */
  order?: number | null
  /** Com ele, um atalho "Continuar" sobe na base da capa quando o mouse para nela. */
  onContinue?: () => void
}) {
  const tilt = useTilt()
  const list = layout === 'list'
  return (
    <div className={cx('title-card group relative', list && 'flex w-full items-center', order !== null && 'animate-fade-in')}
      style={order ? { animationDelay: `calc(var(--t-stagger) * ${Math.min(order, 12)})` } : undefined}>
      <Link to={to} onClick={flyFrom} className={cx('min-w-0', list ? 'flex w-full items-center gap-4' : 'block')}>
        <div className={cx('relative', list && 'w-16 shrink-0')} {...tilt.handlers}>
          <div ref={tilt.ref} data-cover className="tilt relative overflow-hidden rounded-md ring-1 ring-ink-700 group-hover:shadow-2xl group-hover:shadow-accent-900/30 group-hover:ring-accent-500/50">
            <Cover src={coverUrl} alt={title} className="aspect-[2/3] w-full" />
            <div className="pointer-events-none absolute inset-0 bg-gradient-to-t from-black/80 via-black/0 to-black/0 opacity-80" />
            <span className="tilt-shine" aria-hidden="true" />
            {!list && <div className="absolute left-2 top-2 flex flex-wrap gap-1"><TypeBadge type={type} />{badges}</div>}
            {!list && overlay && <div className="tilt-overlay absolute bottom-2 right-2">{overlay}</div>}
            {progress != null && progress > 0 && <ProgressBar value={progress} className="absolute inset-x-0 bottom-0 h-1 rounded-none" />}
          </div>
        </div>
        <div data-text className={cx('min-w-0 px-0.5', list ? 'flex-1' : 'mt-2')}>
          <h3 className={cx('text-sm font-medium leading-snug text-zinc-100 group-hover:text-white', list ? 'truncate' : 'line-clamp-2')}>{title}</h3>
          {subtitle && <div className="mt-0.5 text-xs text-zinc-400">{subtitle}</div>}
          {list && <div className="mt-1.5 flex flex-wrap items-center gap-1"><TypeBadge type={type} />{badges}{overlay}</div>}
        </div>
      </Link>
      {onContinue && !list && (
        <div className="continue-slot">
          <button type="button" className="continue-shortcut" onClick={onContinue} aria-label={`Continuar ${title}`}>
            <Play className="h-3.5 w-3.5 fill-current" /> Continuar
          </button>
        </div>
      )}
      {onContinue && list && (
        <button type="button" data-text className="btn-secondary shrink-0 px-2.5 py-1.5 text-xs" onClick={onContinue} aria-label={`Continuar ${title}`}>
          <Play className="h-3.5 w-3.5 fill-current" /> <span className="hidden sm:inline">Continuar</span>
        </button>
      )}
    </div>
  )
}

function TypeBadge({ type }: { type?: ContentType | null }) {
  if (!type) return null
  return <span className={`rounded-md px-1.5 py-0.5 text-[11px] font-semibold text-white shadow ${type === 'COMIC' ? 'bg-sky-600/90' : 'bg-accent-600/90'}`}>{typeLabel[type]}</span>
}

/** Fileiras que já entraram em cascata nesta sessão: não repetem ao recarregar os dados nem ao voltar para a página. */
const shown = new Set<string>()
export function useCascade(id: string, ready: boolean): (i: number) => number | null {
  const [first] = useState(() => !shown.has(id))
  if (ready) shown.add(id)
  return (i) => (first ? i : null)
}

export const GRID = 'grid grid-cols-2 gap-4 sm:grid-cols-3 md:grid-cols-4 lg:grid-cols-5 xl:grid-cols-6 2xl:grid-cols-7'

export function CardGrid({ children }: { children: ReactNode }) {
  return <div className={GRID}>{children}</div>
}

export function CardGridSkeleton({ count = 12 }: { count?: number }) {
  return (
    <CardGrid>
      {Array.from({ length: count }).map((_, i) => (
        <div key={i}>
          <div className="skeleton aspect-[2/3] rounded-xl" />
          <div className="skeleton mt-2 h-3 w-3/4 rounded" />
        </div>
      ))}
    </CardGrid>
  )
}

export function HorizontalRow({ children }: { children: ReactNode }) {
  return <div className="-mx-1 flex snap-x pt-2 gap-4 overflow-x-auto px-1 pb-2 [&>*]:w-36 [&>*]:shrink-0 [&>*]:snap-start sm:[&>*]:w-40">{children}</div>
}
