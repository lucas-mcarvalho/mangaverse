import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  ArrowDownUp, ArrowLeft, ArrowRight, ChevronRight, Eye, EyeOff, Focus, List, Maximize, Minimize, Rows3, SkipBack, SkipForward,
  SlidersHorizontal, X, ZoomIn, ZoomOut, type LucideIcon,
} from 'lucide-react'
import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState, type ReactNode } from 'react'
import { createPortal } from 'react-dom'
import { Link, useNavigate, useParams, useSearchParams } from 'react-router'
import { api, errorMessage } from '../api/client'
import { saveSourcePreference } from '../lib/sourcePreference'
import { leftReader } from '../lib/lastRead'
import type { ChapterView, ContentView, ReaderChapter } from '../api/types'
import { ErrorState, PageLoader, Spinner } from '../components/ui'
import { cx } from '../lib/format'
import { TranslationControls, useTranslation } from '../components/TranslationControls'
import { PagePager, type PagerHandle } from '../components/PagePager'
import { NEXT_PULL, NextRing, PageThumb, type RingHandle } from '../components/ReaderExtras'
import { closeCurtain, curtainReady } from '../lib/curtain'
import { flushRemovals } from '../lib/historyRemovals'
import { MS, play, reducedMotion, springTiming } from '../lib/motion'
import { findPanels, type Panel } from '../lib/panels'

/* ------------------------------------------------------------------ preferências ------------------------------------------------------------------ */

type Mode = 'vertical' | 'ltr' | 'rtl' | 'paged-vertical'
type Bg = 'black' | 'gray' | 'white'
type Fit = 'screen' | 'width'
type Width = 'narrow' | 'normal' | 'wide' | 'full'

const MODES: { id: Mode; label: string; hint: string; icon: LucideIcon }[] = [
  { id: 'vertical', label: 'Rolagem contínua', hint: 'Webtoon/manhwa: rola para baixo sem parar', icon: Rows3 },
  { id: 'ltr', label: 'Esq. → Dir.', hint: 'Páginas para os lados, como HQ ocidental', icon: ArrowRight },
  { id: 'rtl', label: 'Dir. → Esq.', hint: 'Páginas para os lados, como mangá japonês', icon: ArrowLeft },
  { id: 'paged-vertical', label: 'Páginas na vertical', hint: 'Uma página por vez, passando para cima', icon: ArrowDownUp },
]
const modeInfo = (m: Mode) => MODES.find((x) => x.id === m)!

const BG: Record<Bg, { label: string; className: string; fg: string }> = {
  black: { label: 'Preto', className: 'bg-black', fg: 'text-zinc-400' },
  gray: { label: 'Cinza', className: 'bg-[#26262e]', fg: 'text-zinc-400' },
  white: { label: 'Branco', className: 'bg-white', fg: 'text-zinc-600' },
}
const WIDTHS: Record<Width, { label: string; px: number | null }> = {
  narrow: { label: 'Estreita', px: 720 },
  normal: { label: 'Normal', px: 900 },
  wide: { label: 'Larga', px: 1200 },
  full: { label: 'Tela toda', px: null },
}

/** Ajustes que valem para todos os títulos (como no app). O modo de leitura fica salvo por título. */
interface Prefs {
  bg: Bg; gap: boolean; tapZones: boolean; keepOn: boolean; pageNumber: boolean
  /** false = barras de cima e de baixo sempre visíveis; true = somem sozinhas e voltam ao mexer o mouse/tocar no centro. */
  autoHide: boolean
  double: boolean; fit: Fit; width: Width; defaultMode: Mode | null
  /** Como a página vira nos modos Esq. → Dir. e Dir. → Esq.: dobrando como papel, deslizando ou trocando na hora, sem efeito. */
  turn: 'fold' | 'slide' | 'none'
  /** Quadro a quadro: a câmera passa pelos quadros antes de virar a página. */
  guided: boolean
}
const DEFAULT_PREFS: Prefs = {
  bg: 'black', gap: false, tapZones: true, keepOn: true, pageNumber: true, autoHide: false, double: false, fit: 'screen', width: 'normal', defaultMode: null,
  turn: 'fold', guided: false,
}
const PREFS_KEY = 'reader:prefs'
const MAX_ZOOM = 4
const DOUBLE_TAP_ZOOM = 2.5
/** Altura/largura a partir da qual a página é uma tira longa (webtoon). */
const TALL_RATIO = 3

function readJson<T>(key: string): T | null {
  try {
    const raw = localStorage.getItem(key)
    return raw ? JSON.parse(raw) as T : null
  } catch {
    return null
  }
}
function writeJson(key: string, value: unknown) {
  try {
    if (value == null) localStorage.removeItem(key); else localStorage.setItem(key, JSON.stringify(value))
  } catch {
    // modo privado: as preferências só valem nesta sessão
  }
}

function loadPrefs(): Prefs {
  const saved = readJson<Partial<Prefs>>(PREFS_KEY)
  return saved ? { ...DEFAULT_PREFS, ...saved } : DEFAULT_PREFS
}

/** Modo do título: escolhido nele, o padrão para títulos novos ou o automático (pelo tipo do conteúdo). */
function initialMode(contentId: string, chapter: ReaderChapter, prefs: Prefs): { mode: Mode; explicit: boolean } {
  const stored = readJson<Mode>(`reader:mode:${contentId}`)
  if (stored && MODES.some((m) => m.id === stored)) return { mode: stored, explicit: true }
  // formato antigo: { mode: 'vertical' | 'single' | 'double', direction: 'ltr' | 'rtl' }
  const legacy = readJson<{ mode?: string; direction?: string }>(`reader:${contentId}`)
  if (legacy?.mode) {
    const mode: Mode = legacy.mode === 'vertical' ? 'vertical' : legacy.direction === 'rtl' ? 'rtl' : 'ltr'
    writeJson(`reader:mode:${contentId}`, mode)
    return { mode, explicit: true }
  }
  if (prefs.defaultMode) return { mode: prefs.defaultMode, explicit: true }
  return { mode: chapter.defaultMode, explicit: false }
}

/* ------------------------------------------------------------------ página ------------------------------------------------------------------ */

export default function ReaderPage() {
  const { chapterId = '' } = useParams()
  const { data, isLoading, error, refetch } = useQuery({
    queryKey: ['reader', chapterId],
    queryFn: async () => (await api.get<ReaderChapter>(`/reader/chapters/${chapterId}`)).data,
    staleTime: Infinity,
  })
  if (isLoading) return <div className="fixed inset-0 flex items-center justify-center bg-black"><PageLoader label="Abrindo capítulo…" /></div>
  if (error || !data) {
    return (
      <div className="fixed inset-0 flex flex-col items-center justify-center gap-4 bg-black p-4">
        <ErrorState message={errorMessage(error)} onRetry={refetch} />
        <Link to="/" className="btn-ghost"><ArrowLeft className="h-4 w-4" /> Voltar</Link>
      </div>
    )
  }
  return <Reader key={data.chapterId} chapter={data} />
}

/** `move`: como chegar lá — mola do toque duplo, câmera do quadro a quadro ou direto (pinça, roda, arrastar). */
interface Zoom { s: number; x: number; y: number; move?: 'spring' | 'camera' }
const NO_ZOOM: Zoom = { s: 1, x: 0, y: 0 }
const ZOOM_MOVE = { spring: 'transform var(--spring-zoom)', camera: 'transform var(--t-panel) var(--snap)' }
/** Quadro em pixels da tela, com a página sem zoom. */
interface Frame { x: number; y: number; w: number; h: number }

function Reader({ chapter }: { chapter: ReaderChapter }) {
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  const [params, setParams] = useSearchParams()
  const translation = useTranslation(chapter.chapterId)
  const translated = params.get('traducao') === 'pt-br'
  const translationReady = translation.data?.status === 'READY'
  const pages = useMemo(() => translated && translationReady
    ? chapter.pages.map((_, index) => `/api/translations/chapters/${chapter.chapterId}/pages/${index}`)
    : chapter.pages, [chapter.chapterId, chapter.pages, translated, translationReady])
  useEffect(() => {
    if (!chapter.local && chapter.providerCode) saveSourcePreference(chapter.contentId, chapter.providerCode)
  }, [chapter.contentId, chapter.providerCode, chapter.local])

  // abrir um capítulo cria histórico novo: uma remoção à espera do "Desfazer" vai antes
  useEffect(() => { flushRemovals(); curtainReady() }, [])

  // ao sair, a página da obra volta para este capítulo
  useEffect(() => () => leftReader(chapter.contentId, chapter.chapterId), [chapter.contentId, chapter.chapterId])

  // ---------- preferências e modo ----------
  const [prefs, setPrefsState] = useState<Prefs>(loadPrefs)
  const setPrefs = (patch: Partial<Prefs>) => setPrefsState((p) => {
    const next = { ...p, ...patch }
    writeJson(PREFS_KEY, next)
    return next
  })
  const [{ mode, explicit }, setModeState] = useState(() => initialMode(chapter.contentId, chapter, prefs))
  const pickMode = (m: Mode) => {
    setModeState({ mode: m, explicit: true })
    writeJson(`reader:mode:${chapter.contentId}`, m)
  }
  const vertical = mode === 'vertical'
  const rtl = mode === 'rtl'
  const sideways = mode === 'ltr' || mode === 'rtl'
  const double = prefs.double && sideways
  const fold = prefs.turn === 'fold' && sideways
  const still = prefs.turn === 'none' && sideways
  const guided = prefs.guided && !vertical
  // um quadro só cabe na câmera com a página inteira na tela
  const fit: Fit = guided ? 'screen' : prefs.fit

  // ---------- estado de leitura ----------
  const total = chapter.pageCount
  const [page, setPage] = useState(() => Math.min(Math.max(0, chapter.startPage), Math.max(0, total - 1)))
  const [ended, setEnded] = useState(false)
  const [ui, setUi] = useState(true)
  const [sheet, setSheet] = useState<'settings' | 'chapters' | null>(null)
  const [modeMenu, setModeMenu] = useState(false)
  const [notice, setNotice] = useState<string | null>(null)
  const [fullscreen, setFullscreen] = useState(!!document.fullscreenElement)
  const [zoom, setZoom] = useState<Zoom>(NO_ZOOM)
  const [verticalZoom, setVerticalZoom] = useState(1)
  const viewportRef = useRef<HTMLDivElement>(null)
  const verticalRef = useRef<HTMLDivElement>(null)
  const pagerRef = useRef<PagerHandle>(null)
  const ringRef = useRef<RingHandle>(null)

  /** Grupos de páginas mostrados juntos: uma por vez ou duas lado a lado. A última posição é o fim do capítulo. */
  const units = useMemo(() => {
    const out: number[][] = []
    for (let i = 0; i < total; i += double ? 2 : 1) out.push(double && i + 1 < total ? [i, i + 1] : [i])
    return out
  }, [total, double])
  const unitOfPage = useCallback((p: number) => Math.max(0, units.findIndex((u) => u.includes(p))), [units])
  const unit = ended ? units.length : unitOfPage(page)

  // ---------- progresso ----------
  const save = useMutation({
    mutationFn: (p: { page: number; completed?: boolean }) =>
      api.put(`/reader/chapters/${chapter.chapterId}/progress`, { page: p.page, totalPages: total, completed: p.completed }),
  })
  const saveRef = useRef(save.mutate)
  saveRef.current = save.mutate
  useEffect(() => {
    if (ended) {
      saveRef.current({ page: total - 1, completed: true })
      return
    }
    const id = setTimeout(() => saveRef.current({ page }), 700)
    return () => clearTimeout(id)
  }, [page, ended, total])

  // com "esconder os controles" ligado, começa a ler sem a interface na frente
  useEffect(() => {
    if (!prefs.autoHide) return
    const id = setTimeout(() => setUi(false), 2500)
    return () => clearTimeout(id)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  useEffect(() => {
    if (!notice) return
    const id = setTimeout(() => setNotice(null), 4000)
    return () => clearTimeout(id)
  }, [notice])

  // ---------- tela ligada ----------
  useEffect(() => {
    if (!prefs.keepOn || !('wakeLock' in navigator)) return
    let lock: WakeLockSentinel | null = null
    let alive = true
    const acquire = () => {
      if (document.visibilityState !== 'visible') return
      navigator.wakeLock.request('screen').then((l) => { if (alive) lock = l; else l.release() }).catch(() => undefined)
    }
    acquire()
    document.addEventListener('visibilitychange', acquire)
    return () => {
      alive = false
      document.removeEventListener('visibilitychange', acquire)
      lock?.release().catch(() => undefined)
    }
  }, [prefs.keepOn])

  // ---------- pré-carregamento: próximas páginas e começo do próximo capítulo ----------
  useEffect(() => {
    for (let i = page + 1; i <= Math.min(total - 1, page + 4); i++) new Image().src = pages[i]
  }, [page, total, pages])
  useEffect(() => {
    const next = chapter.nextChapterId
    if (!next || page < total - 3) return
    queryClient.fetchQuery({
      queryKey: ['reader', next],
      queryFn: async () => (await api.get<ReaderChapter>(`/reader/chapters/${next}`)).data,
      staleTime: Infinity,
    }).then((c) => c.pages.slice(0, 4).forEach((src) => { new Image().src = src }))
      .catch(() => undefined)
  }, [page, total, chapter.nextChapterId, queryClient])

  // tiras longas: sem modo escolhido, passa sozinho para a rolagem contínua
  const tallPages = useRef(0)
  const onRatio = useCallback((ratio: number) => {
    if (ratio < TALL_RATIO) return
    tallPages.current++
    if (tallPages.current >= 2 && !explicit && mode !== 'vertical') {
      setModeState({ mode: 'vertical', explicit: false })
      setNotice('Formato webtoon detectado: rolagem contínua. Troque no botão de modo, em cima.')
    }
  }, [explicit, mode])

  // ---------- navegação ----------
  const openChapter = useCallback((id: string | null) => { if (id) navigate(`/ler/${id}`) }, [navigate])

  // ---------- quadro a quadro ----------
  const [frames, setFrames] = useState<Frame[] | null>(null)
  const [frame, setFrame] = useState(-1)
  const enterAtEnd = useRef(false) // voltando de página, começa pelo último quadro
  const [pageLoads, setPageLoads] = useState(0)
  const panelsRtl = rtl || (mode === 'paged-vertical' && chapter.defaultMode === 'rtl')
  const showFrame = useCallback((list: Frame[], i: number) => {
    const el = viewportRef.current
    if (!el) return
    setFrame(i)
    setZoom({ ...frameZoom(list[i], el.clientWidth, el.clientHeight), move: 'camera' })
  }, [])
  useEffect(() => {
    setFrames(null)
    setFrame(-1)
  }, [unit, guided, double, mode])
  const [resized, setResized] = useState(0)
  useEffect(() => {
    if (!guided) return
    const onResize = () => { setFrames(null); setFrame(-1); setZoom(NO_ZOOM); setResized((n) => n + 1) }
    window.addEventListener('resize', onResize)
    return () => window.removeEventListener('resize', onResize)
  }, [guided])
  useEffect(() => {
    if (!guided || frames || unit >= units.length) return
    // espera a página terminar de virar; a câmera parte dela inteira
    const id = window.setTimeout(() => {
      const list = pageFrames(viewportRef.current, unit, panelsRtl)
      if (!list) return // página ainda carregando (pageLoads tenta de novo) ou sem quadros
      setFrames(list)
      showFrame(list, enterAtEnd.current ? list.length - 1 : 0)
      enterAtEnd.current = false
    }, still || reducedMotion() ? 0 : fold ? MS.turn : MS.screen)
    return () => window.clearTimeout(id)
  }, [guided, frames, unit, units.length, panelsRtl, fold, still, pageLoads, resized, showFrame])

  const goToUnit = useCallback((u: number) => {
    setZoom((z) => (z.move === 'camera' ? { ...NO_ZOOM, move: 'camera' } : NO_ZOOM))
    if (u >= units.length) setEnded(true)
    else { setEnded(false); setPage(units[Math.max(0, u)][0]) }
  }, [units])

  const scrollScreen = useCallback((dir: 1 | -1) => {
    const el = verticalRef.current
    if (el) el.scrollBy({ top: dir * el.clientHeight * 0.8, behavior: 'smooth' })
  }, [])

  const forward = useCallback(() => {
    if (vertical) scrollScreen(1)
    else if (guided && frames && frame < frames.length - 1) showFrame(frames, frame + 1)
    else if (unit < units.length) { enterAtEnd.current = false; goToUnit(unit + 1) }
    else openChapter(chapter.nextChapterId)
  }, [vertical, guided, frames, frame, showFrame, unit, units.length, goToUnit, scrollScreen, openChapter, chapter.nextChapterId])

  const backward = useCallback(() => {
    if (vertical) scrollScreen(-1)
    else if (guided && frames && frame > 0) showFrame(frames, frame - 1)
    else if (unit > 0) { enterAtEnd.current = true; goToUnit(unit - 1) }
    else openChapter(chapter.prevChapterId)
  }, [vertical, guided, frames, frame, showFrame, unit, goToUnit, scrollScreen, openChapter, chapter.prevChapterId])

  const jump = useCallback((p: number) => {
    setZoom(NO_ZOOM)
    setEnded(false)
    setPage(p)
    if (vertical) verticalRef.current?.querySelector(`[data-page="${p}"]`)?.scrollIntoView({ block: 'start' })
  }, [vertical])

  const toggleFullscreen = useCallback(() => {
    if (document.fullscreenElement) document.exitFullscreen().catch(() => undefined)
    else document.documentElement.requestFullscreen().catch(() => undefined)
  }, [])
  useEffect(() => {
    const onFs = () => setFullscreen(!!document.fullscreenElement)
    document.addEventListener('fullscreenchange', onFs)
    return () => document.removeEventListener('fullscreenchange', onFs)
  }, [])

  // ---------- zoom ----------
  const springVertical = useRef(false)
  const zoomAt = useCallback((next: number, cx0?: number, cy0?: number, spring = false) => {
    if (vertical) {
      springVertical.current = spring
      setVerticalZoom(Math.min(3, Math.max(1, next)))
      return
    }
    const el = viewportRef.current
    if (!el) return
    const w = el.clientWidth
    const h = el.clientHeight
    setZoom((z) => {
      const s = Math.min(MAX_ZOOM, Math.max(1, next))
      const move = spring ? 'spring' as const : undefined
      if (s === 1) return spring ? { ...NO_ZOOM, move } : NO_ZOOM
      // mantém parado o ponto sob o cursor/dedos (coordenadas relativas ao centro)
      const px = (cx0 ?? w / 2) - w / 2
      const py = (cy0 ?? h / 2) - h / 2
      return { ...clampZoom({ s, x: px - (px - z.x) * (s / z.s), y: py - (py - z.y) * (s / z.s) }, w, h), move }
    })
  }, [vertical])
  /** Toque duplo: aproxima o quadro tocado; sem quadro ali, o ponto. De novo, volta. */
  const doubleTap = (x: number, y: number) => {
    const el = viewportRef.current
    if (!vertical && el && zoom.s === 1) {
      const target = pageFrames(el, unit, panelsRtl)?.find((f) => x >= f.x && x <= f.x + f.w && y >= f.y && y <= f.y + f.h)
      const z = target && frameZoom(target, el.clientWidth, el.clientHeight)
      if (z && z.s >= 1.25) { setZoom({ ...clampZoom(z, el.clientWidth, el.clientHeight), move: 'spring' }); return }
    }
    zoomAt(currentZoom > 1 ? 1 : (vertical ? 1.6 : DOUBLE_TAP_ZOOM), x, y, true)
  }
  const currentZoom = vertical ? verticalZoom : zoom.s

  // rolagem contínua: ao mudar o zoom, continua no mesmo ponto da leitura e centraliza na horizontal
  const prevVerticalZoom = useRef(verticalZoom)
  useLayoutEffect(() => {
    const el = verticalRef.current
    const before = prevVerticalZoom.current
    prevVerticalZoom.current = verticalZoom
    if (!el || before === verticalZoom) return
    const center = el.scrollTop + el.clientHeight / 2
    el.scrollTop = center * (verticalZoom / before) - el.clientHeight / 2
    el.scrollLeft = (el.scrollWidth - el.clientWidth) / 2
    if (!springVertical.current) return
    springVertical.current = false
    const strip = el.firstElementChild as HTMLElement
    const origin = `50% ${el.scrollTop + el.clientHeight / 2 - strip.offsetTop}px`
    play(strip, [{ transform: `scale(${before / verticalZoom})`, transformOrigin: origin }, { transform: 'none', transformOrigin: origin }], springTiming('zoom'))
  }, [verticalZoom])

  // teclado
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      // o controle de página (range) não engole as setas: elas viram a página como no resto do leitor
      if ((e.target instanceof HTMLInputElement && e.target.type !== 'range') || e.target instanceof HTMLSelectElement || e.target instanceof HTMLTextAreaElement) return
      if (e.ctrlKey || e.metaKey || e.altKey) return
      switch (e.key) {
        case 'ArrowRight': e.preventDefault(); if (vertical) scrollScreen(1); else if (rtl) backward(); else forward(); break
        case 'ArrowLeft': e.preventDefault(); if (vertical) scrollScreen(-1); else if (rtl) forward(); else backward(); break
        case 'ArrowDown': if (!vertical) { e.preventDefault(); forward() } break
        case 'ArrowUp': if (!vertical) { e.preventDefault(); backward() } break
        case ' ': case 'PageDown': e.preventDefault(); if (e.shiftKey) backward(); else forward(); break
        case 'PageUp': e.preventDefault(); backward(); break
        case 'f': case 'F': toggleFullscreen(); break
        case '+': case '=': zoomAt(currentZoom + 0.5); break
        case '-': zoomAt(currentZoom - 0.5); break
        case '0': zoomAt(1); break
        case 'q': case 'Q': if (!vertical) toggleGuidedRef.current(); break
        case 'c': case 'C': setSheet((s) => s === 'chapters' ? null : 'chapters'); break
        case 'n': case 'N': openChapter(chapter.nextChapterId); break
        case 'p': case 'P': openChapter(chapter.prevChapterId); break
        case 'Escape':
          if (sheet || modeMenu) { setSheet(null); setModeMenu(false) }
          else if (!document.fullscreenElement) navigate(`/conteudo/${chapter.contentId}`)
          break
      }
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [vertical, rtl, forward, backward, scrollScreen, toggleFullscreen, zoomAt, currentZoom, openChapter, chapter, sheet, modeMenu, navigate])

  // ---------- rolagem contínua: posição inicial, página visível e fim ----------
  useEffect(() => {
    if (!vertical || !verticalRef.current) return
    const container = verticalRef.current
    container.querySelector<HTMLElement>(`[data-page="${page}"]`)?.scrollIntoView({ block: 'start' })
    const observer = new IntersectionObserver((entries) => {
      const visible = entries.filter((e) => e.isIntersecting).sort((a, b) => a.boundingClientRect.top - b.boundingClientRect.top)
      if (!visible.length) return
      const el = visible[0].target as HTMLElement
      if (el.dataset.end) setEnded(true)
      else { setEnded(false); setPage(Number(el.dataset.page)) }
    }, { root: container, rootMargin: '-45% 0px -45% 0px' })
    container.querySelectorAll('[data-page],[data-end]').forEach((el) => observer.observe(el))
    return () => observer.disconnect()
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [vertical, pages])

  // ---------- gestos: toques nas bordas, toque duplo, pinça, arrastar ----------
  const tap = useCallback((x: number, y: number, w: number, h: number) => {
    if (modeMenu) { setModeMenu(false); return }
    if (!prefs.tapZones || w === 0) { setUi((v) => !v); return }
    const axis = vertical || mode === 'paged-vertical' ? y / h : x / w
    const edge = showUiRef.current ? 0.3 : 0.2 // sem os controles, quase a tela toda serve para trazê-los de volta
    if (axis < edge) { if (rtl) forward(); else backward() }
    else if (axis > 1 - edge) { if (rtl) backward(); else forward() }
    else setUi((v) => !v)
  }, [modeMenu, prefs.tapZones, vertical, mode, rtl, forward, backward])

  const showUiRef = useRef(true)
  const drag = useRef(0) // deslocamento do paginador enquanto arrasta (px)
  const pull = useRef(0) // quanto se arrastou depois do fim do capítulo (px)
  const setPull = (px: number) => { pull.current = Math.max(0, px); ringRef.current?.set(pull.current) }
  /** Soltou no fim do capítulo: com o anel cheio, abre o próximo atrás da cortina. */
  const releasePull = () => {
    const full = pull.current >= NEXT_PULL
    if (pull.current > 0) setPull(0)
    if (full && chapter.nextChapterId) closeCurtain(nextNumber, () => openChapter(chapter.nextChapterId))
    return full
  }
  const atBottom = () => {
    const el = verticalRef.current
    return !!el && !!chapter.nextChapterId && el.scrollTop + el.clientHeight >= el.scrollHeight - 2
  }
  const gesture = useRef<{
    pointers: Map<number, { x: number; y: number }>
    start: { x: number; y: number; t: number; zoom: Zoom } | null
    moved: boolean
    noTap: boolean
    pinch: { dist: number; zoom: Zoom } | null
    lastTap: { x: number; y: number; t: number } | null
    tapTimer: number | null
  }>({ pointers: new Map(), start: null, moved: false, noTap: false, pinch: null, lastTap: null, tapTimer: null })

  const onPointerDown = (e: React.PointerEvent) => {
    if ((e.target as Element).closest('button,a,input,select,[data-no-gesture]')) return
    if (e.pointerType === 'mouse' && e.button !== 0) return
    const g = gesture.current
    g.pointers.set(e.pointerId, { x: e.clientX, y: e.clientY })
    if (g.pointers.size === 1) {
      g.start = { x: e.clientX, y: e.clientY, t: Date.now(), zoom }
      g.moved = false
      g.noTap = !!(e.target as Element).closest('[data-no-tap]')
    } else if (g.pointers.size === 2 && !vertical) {
      const [a, b] = [...g.pointers.values()]
      g.pinch = { dist: Math.hypot(a.x - b.x, a.y - b.y), zoom }
      g.moved = true
      dropDrag()
    }
  }
  const dropDrag = () => { drag.current = 0; if (pull.current) setPull(0); pagerRef.current?.release() }

  const onPointerMove = (e: React.PointerEvent) => {
    const g = gesture.current
    if (!g.pointers.has(e.pointerId)) return
    g.pointers.set(e.pointerId, { x: e.clientX, y: e.clientY })
    const el = viewportRef.current
    if (!el || vertical) {
      if (g.start && Math.hypot(e.clientX - g.start.x, e.clientY - g.start.y) > 10) g.moved = true
      // com o dedo quem conta são os eventos de toque (abaixo): o navegador cancela estes quando começa a rolar
      if (g.start && g.moved && e.pointerType === 'mouse' && atBottom()) setPull(g.start.y - e.clientY)
      return
    }
    const rect = el.getBoundingClientRect()
    if (g.pinch && g.pointers.size >= 2) {
      const [a, b] = [...g.pointers.values()]
      const dist = Math.hypot(a.x - b.x, a.y - b.y)
      const s = Math.min(MAX_ZOOM, Math.max(1, g.pinch.zoom.s * dist / Math.max(1, g.pinch.dist)))
      const px = (a.x + b.x) / 2 - rect.left - rect.width / 2
      const py = (a.y + b.y) / 2 - rect.top - rect.height / 2
      const z0 = g.pinch.zoom
      setZoom(s === 1 ? NO_ZOOM : clampZoom({ s, x: px - (px - z0.x) * (s / z0.s), y: py - (py - z0.y) * (s / z0.s) }, rect.width, rect.height))
      return
    }
    if (!g.start) return
    const dx = e.clientX - g.start.x
    const dy = e.clientY - g.start.y
    if (!g.moved && Math.hypot(dx, dy) < 10) return
    if (!g.moved) {
      g.moved = true
      ;(e.currentTarget as Element).setPointerCapture?.(e.pointerId)
      // pegou a página no meio do zoom animado: continua de onde ela está
      const zoomed = el.querySelector(`[data-unit="${unit}"] > [data-zoom]`)
      if (zoom.move && zoomed) {
        const m = new DOMMatrixReadOnly(getComputedStyle(zoomed).transform)
        g.start.zoom = { s: m.a, x: m.e, y: m.f }
      }
    }
    if (g.start.zoom.s > 1) {
      setZoom(clampZoom({ ...g.start.zoom, x: g.start.zoom.x + dx, y: g.start.zoom.y + dy }, rect.width, rect.height))
    } else if (mode === 'paged-vertical' || !(fit === 'width' && Math.abs(dy) > Math.abs(dx) && drag.current === 0)) {
      drag.current = mode === 'paged-vertical' ? dy : dx
      if (ended && chapter.nextChapterId) setPull(rtl ? drag.current : -drag.current)
      pagerRef.current?.drag(drag.current, (g.start.y - rect.top) / rect.height)
    }
  }

  const onPointerUp = (e: React.PointerEvent) => {
    const g = gesture.current
    if (!g.pointers.has(e.pointerId)) return
    g.pointers.delete(e.pointerId)
    if (g.pinch) {
      if (g.pointers.size === 0) g.pinch = null
      return
    }
    const start = g.start
    g.start = null
    const el = viewportRef.current
    if (!start || !el) return
    const rect = el.getBoundingClientRect()
    if (g.moved) {
      const d = drag.current
      drag.current = 0
      if (d !== 0) {
        const size = mode === 'paged-vertical' ? rect.height : rect.width
        const fast = Date.now() - start.t < 300 && Math.abs(d) > 40
        // arrastar para a esquerda/para cima avança (no Dir. → Esq., arrastar para a direita)
        const toNext = d < 0 ? !rtl : rtl
        const turned = pagerRef.current?.release() ?? 0
        // no fim do capítulo quem decide é o anel
        if (ended && toNext) releasePull()
        else if (Math.abs(d) > size * 0.2 || turned > 0.2 || fast) { if (toNext) forward(); else backward() }
      } else if (vertical && e.pointerType === 'mouse') releasePull()
      return
    }
    if (g.noTap) return
    // toque/clique: espera um instante para saber se é um toque duplo
    const x = e.clientX - rect.left
    const y = e.clientY - rect.top
    const now = Date.now()
    const last = g.lastTap
    if (last && now - last.t < 300 && Math.hypot(x - last.x, y - last.y) < 40) {
      if (g.tapTimer) window.clearTimeout(g.tapTimer)
      g.tapTimer = null
      g.lastTap = null
      doubleTap(x, y)
      return
    }
    g.lastTap = { x, y, t: now }
    if (g.tapTimer) window.clearTimeout(g.tapTimer)
    g.tapTimer = window.setTimeout(() => { g.tapTimer = null; tap(x, y, rect.width, rect.height) }, 250)
  }

  const onPointerCancel = (e: React.PointerEvent) => {
    const g = gesture.current
    g.pointers.delete(e.pointerId)
    if (g.pointers.size === 0) { g.pinch = null; g.start = null; if (drag.current || (!vertical && pull.current)) dropDrag() }
  }

  // rolagem contínua no toque: depois do fim, o que o dedo ainda anda enche o anel
  const pullRef = useRef({ atBottom, setPull, releasePull })
  pullRef.current = { atBottom, setPull, releasePull }
  useEffect(() => {
    const el = verticalRef.current
    if (!vertical || !el) return
    let base: number | null = null
    const onMove = (e: TouchEvent) => {
      const p = pullRef.current
      if (e.touches.length !== 1 || !p.atBottom()) { if (base != null) p.setPull(0); base = null; return }
      base ??= e.touches[0].clientY
      p.setPull(base - e.touches[0].clientY)
    }
    const onEnd = () => { if (base != null) pullRef.current.releasePull(); base = null }
    const onCancel = () => { if (base != null) pullRef.current.setPull(0); base = null }
    el.addEventListener('touchmove', onMove, { passive: true })
    el.addEventListener('touchend', onEnd)
    el.addEventListener('touchcancel', onCancel)
    return () => {
      el.removeEventListener('touchmove', onMove)
      el.removeEventListener('touchend', onEnd)
      el.removeEventListener('touchcancel', onCancel)
    }
  }, [vertical])

  // Roda do mouse: nos modos paginados (página cabendo na tela) aproxima direto; onde a roda rola a página
  // (rolagem contínua ou página ocupando a largura), aproxima com Ctrl. Pinça no touchpad chega como Ctrl + roda.
  const wheelZooms = !vertical && fit === 'screen'
  useEffect(() => {
    const el = viewportRef.current
    if (!el) return
    const onWheel = (e: WheelEvent) => {
      if (!e.ctrlKey && !wheelZooms) return
      e.preventDefault()
      const rect = el.getBoundingClientRect()
      zoomAt(currentZoom * wheelFactor(e), e.clientX - rect.left, e.clientY - rect.top)
    }
    el.addEventListener('wheel', onWheel, { passive: false })
    return () => el.removeEventListener('wheel', onWheel)
  }, [zoomAt, currentZoom, wheelZooms])

  // ---------- mouse: mexer mostra os controles; parado, eles somem de novo ----------
  const overBars = useRef(false)
  const keepUi = useRef(false)
  keepUi.current = sheet != null || modeMenu || !prefs.autoHide
  // controles fixos: sempre visíveis, independentemente de mouse e toques
  const showUi = ui || !prefs.autoHide
  showUiRef.current = showUi
  const hideTimer = useRef<number | null>(null)
  const lastMouse = useRef<{ x: number; y: number } | null>(null)
  const scheduleHide = useCallback(() => {
    if (hideTimer.current) window.clearTimeout(hideTimer.current)
    hideTimer.current = window.setTimeout(() => {
      if (!overBars.current && !keepUi.current) setUi(false)
    }, 2500)
  }, [])
  useEffect(() => () => { if (hideTimer.current) window.clearTimeout(hideTimer.current) }, [])
  const onMouseMove = (e: React.MouseEvent) => {
    const last = lastMouse.current
    lastMouse.current = { x: e.clientX, y: e.clientY }
    // ignora tremidas e o evento que o navegador gera sozinho depois de um clique
    if (!last || Math.hypot(e.clientX - last.x, e.clientY - last.y) < 6) return
    if (gesture.current.pointers.size > 0) return // arrastando a página
    setUi(true)
    scheduleHide()
  }
  const toggleAutoHide = () => {
    const on = !prefs.autoHide
    setPrefs({ autoHide: on })
    setUi(true)
    if (on) scheduleHide()
    setNotice(on
      ? 'Os controles agora somem sozinhos. Para trazê-los de volta, toque no olho ou no meio da tela, ou mexa o mouse.'
      : 'Controles fixos: ficam sempre visíveis.')
  }
  const toggleGuided = () => {
    setPrefs({ guided: !prefs.guided })
    setZoom(NO_ZOOM)
    setNotice(prefs.guided ? 'Quadro a quadro desligado.' : 'Quadro a quadro ligado: avançar passa pelos quadros antes de virar a página.')
  }
  const toggleGuidedRef = useRef(toggleGuided)
  toggleGuidedRef.current = toggleGuided
  const barHover = {
    onMouseEnter: () => { overBars.current = true },
    onMouseLeave: () => { overBars.current = false; scheduleHide() },
  }

  // ---------- lista de capítulos (mesma fonte do capítulo aberto) ----------
  const content = useQuery({
    queryKey: ['content', chapter.contentId],
    queryFn: async () => (await api.get<ContentView>(`/contents/${chapter.contentId}`)).data,
    enabled: sheet === 'chapters' || ended || (vertical && page >= total - 1),
    staleTime: 30_000,
  })
  const siblings = useMemo(() => {
    const all = content.data?.chapters ?? []
    const current = all.find((c) => c.id === chapter.chapterId)
    // mesma fonte e mesmo idioma do capítulo aberto (como o anterior/próximo do servidor)
    const same = all.filter((c) => (c.readable || c.downloaded)
      && (!current || (c.providerCode === current.providerCode && (!current.language || c.language === current.language))))
    return same.map((c, i) => ({ c, i })).sort((a, b) => (a.c.number ?? Infinity) - (b.c.number ?? Infinity) || a.i - b.i).map((x) => x.c)
  }, [content.data, chapter.chapterId])
  // o próximo pode vir de outra fonte (quando esta não tem o capítulo seguinte): procura em todos
  const nextChapter = content.data?.chapters.find((c) => c.id === chapter.nextChapterId)
  const nextLabel = nextChapter?.label
  const nextNumber = nextChapter?.numberLabel ?? nextChapter?.number?.toString() ?? '→'

  const [sliderDrag, setSliderDrag] = useState<number | null>(null)
  const commitSlider = () => {
    if (sliderDrag != null) jump(sliderDrag)
    setSliderDrag(null)
  }

  const bg = BG[prefs.bg]
  const shownPage = sliderDrag ?? page
  const widthPx = WIDTHS[prefs.width].px
  const overlayOpen = sheet != null

  return (
    <div className={cx('fixed inset-0 select-none overflow-hidden text-zinc-100', bg.className, !showUi && !overlayOpen && 'cursor-none')} onMouseMove={onMouseMove}>
      <div
        ref={viewportRef}
        className="absolute inset-0"
        style={{ touchAction: vertical ? 'pan-x pan-y' : fit === 'width' && mode !== 'paged-vertical' ? 'pan-y' : 'none' }}
        onPointerDown={onPointerDown} onPointerMove={onPointerMove} onPointerUp={onPointerUp} onPointerCancel={onPointerCancel}
      >
        {vertical ? (
          <div ref={verticalRef} className="h-full overflow-auto overscroll-contain">
            <div className={cx('mx-auto flex flex-col items-center', prefs.gap && 'gap-2')}
              style={{ width: widthPx ? `min(${100 * verticalZoom}%, ${Math.round(widthPx * verticalZoom)}px)` : `${100 * verticalZoom}%` }}>
              {pages.map((src, i) => (
                <div key={i} data-page={i} className="w-full">
                  <PageImage src={src} index={i} bg={prefs.bg} imgClassName="block w-full h-auto" loadingHeight="70vh"
                    eager={Math.abs(i - chapter.startPage) < 3} onRatio={onRatio} />
                </div>
              ))}
              <div data-end="1" className="flex min-h-[60vh] w-full items-center justify-center">
                <EndPanel chapter={chapter} nextLabel={nextLabel} bg={prefs.bg} onNext={() => openChapter(chapter.nextChapterId)} />
              </div>
            </div>
          </div>
        ) : (
          <PagePager
            ref={pagerRef} count={units.length + 1} unit={unit} fold={fold} still={still} double={double} rtl={rtl} verticalAxis={mode === 'paged-vertical'} className={bg.className}
            inner={(content, current) => (
              <div data-zoom className="relative h-full w-full" style={{
                transform: current && (zoom.s > 1 || zoom.move) ? `translate(${zoom.x}px, ${zoom.y}px) scale(${zoom.s})` : undefined,
                transition: zoom.move && ZOOM_MOVE[zoom.move],
              }}>
                {content}
                {current && guided && <span className="panel-frame" aria-hidden="true" style={frames && frame >= 0 && zoom.move === 'camera'
                  ? { opacity: 1, transform: `translate(${frames[frame].x}px, ${frames[frame].y}px) scale(${frames[frame].w / 100}, ${frames[frame].h / 100})` } : undefined} />}
              </div>
            )}
            render={(u, copy) => u >= units.length ? (
              <div className="flex h-full w-full items-center justify-center">
                <EndPanel chapter={chapter} nextLabel={nextLabel} bg={prefs.bg} onNext={() => openChapter(chapter.nextChapterId)} />
              </div>
            ) : (
              <UnitView pages={units[u].map((i) => ({ src: pages[i], index: i }))} rtl={rtl} fit={fit} double={double}
                bg={prefs.bg} copy={copy} onRatio={onRatio} onReady={u === unit && !copy && guided ? () => setPageLoads((n) => n + 1) : undefined} />
            )}
          />
        )}
      </div>

      {(ended || vertical) && chapter.nextChapterId && <NextRing ref={ringRef} label={nextNumber} vertical={vertical} />}

      {notice && (
        <div className="pointer-events-none absolute inset-x-0 top-1/2 z-20 flex -translate-y-1/2 justify-center px-6">
          <p className="rounded-xl bg-black/80 px-4 py-2.5 text-center text-sm text-white animate-fade-in">{notice}</p>
        </div>
      )}

      {/* número da página discreto com a interface escondida */}
      {prefs.pageNumber && !showUi && (
        <span className="pointer-events-none absolute inset-x-0 bottom-2 z-10 mx-auto w-fit animate-fade-in rounded-full bg-black/55 px-2.5 py-0.5 text-[11px] tabular-nums text-white/85">
          {ended ? 'Fim' : `${page + 1} / ${total}`}
        </span>
      )}

      {/* sem os controles, este botão fica sempre à vista (toque) para fixá-los de novo */}
      {!showUi && !overlayOpen && (
        <button className="absolute bottom-4 right-3 z-20 flex h-13 w-13 items-center justify-center rounded-full border border-white/35 bg-black/60 text-white"
          onClick={toggleAutoHide} aria-label="Mostrar os controles" title="Mostrar os controles">
          <Eye className="h-6 w-6" />
        </button>
      )}

      {/* barra superior */}
      <div className={cx('absolute inset-x-0 top-0 z-20 flex items-center gap-1 bg-gradient-to-b from-black/90 to-transparent px-1 pb-5 pt-1 transition-[opacity,translate,visibility] duration-(--t-controls) ease-(--snap) sm:gap-2 sm:px-2',
        showUi ? 'visible opacity-100' : 'pointer-events-none invisible opacity-0 -translate-y-4')} {...barHover}>
        <Link to={`/conteudo/${chapter.contentId}`} className="rounded-full p-2.5 text-white hover:bg-white/10" title="Voltar (Esc)"><ArrowLeft className="h-5 w-5" /></Link>
        <div className="min-w-0 flex-1">
          <p className="truncate font-semibold text-white">{chapter.contentTitle}</p>
          <p className="truncate text-xs text-zinc-400">
            {chapter.label}{chapter.title && chapter.title !== chapter.label ? ` · ${chapter.title}` : ''}{chapter.local ? ' · baixado' : ''}
          </p>
        </div>
        {save.isPending && <Spinner className="h-4 w-4" />}
        {translationReady ? (
          <button className="rounded-lg px-2 py-1.5 text-xs text-white hover:bg-white/10" onClick={() => {
            const next = new URLSearchParams(params)
            if (translated) next.delete('traducao'); else next.set('traducao', 'pt-br')
            setParams(next, { replace: true })
          }}>{translated ? 'Ver original' : 'Ver português'}</button>
        ) : <TranslationControls chapterId={chapter.chapterId} label={chapter.label} />}
        <div className="relative">
          <button className="flex items-center gap-1.5 rounded-lg px-2 py-2 text-xs text-white hover:bg-white/10" onClick={() => setModeMenu((v) => !v)} title="Modo de leitura">
            {(() => { const Icon = modeInfo(mode).icon; return <Icon className="h-5 w-5" /> })()}
            <span className="hidden sm:inline">{modeInfo(mode).label}</span>
          </button>
          {modeMenu && (
            <div className="absolute right-0 top-11 w-72 overflow-hidden rounded-xl border border-ink-700 bg-ink-850 py-1 shadow-2xl animate-fade-in">
              {MODES.map((m) => (
                <button key={m.id} className="flex w-full items-center gap-3 px-4 py-2.5 text-left hover:bg-ink-700"
                  onClick={() => { setModeMenu(false); pickMode(m.id) }}>
                  <m.icon className={cx('h-5 w-5 shrink-0', m.id === mode ? 'text-accent-400' : 'text-zinc-400')} />
                  <span>
                    <span className={cx('block text-sm', m.id === mode ? 'font-semibold text-accent-400' : 'text-zinc-100')}>{m.label}</span>
                    <span className="block text-[11px] text-zinc-500">{m.hint}</span>
                  </span>
                </button>
              ))}
            </div>
          )}
        </div>
        {/* roda do mouse em cima da lupa também aproxima/afasta (a partir do centro da tela) */}
        <div className="hidden items-center sm:flex" onWheel={(e) => zoomAt(currentZoom * wheelFactor(e.nativeEvent))}
          title="Use a roda do mouse aqui para aproximar ou afastar">
          <button className="rounded-full p-2.5 text-white hover:bg-white/10 disabled:text-zinc-600" onClick={() => zoomAt(currentZoom / 1.25)} disabled={currentZoom <= 1} title="Afastar (−)">
            <ZoomOut className="h-5 w-5" />
          </button>
          <button className="w-12 rounded-lg py-1 text-center text-xs tabular-nums text-zinc-300 hover:bg-white/10" onClick={() => zoomAt(1)} title="Tamanho normal (0)">
            {Math.round(currentZoom * 100)}%
          </button>
          <button className="rounded-full p-2.5 text-white hover:bg-white/10 disabled:text-zinc-600" onClick={() => zoomAt(currentZoom * 1.25)} disabled={currentZoom >= (vertical ? 3 : MAX_ZOOM)} title="Aproximar (+)">
            <ZoomIn className="h-5 w-5" />
          </button>
        </div>
        {!vertical && (
          <button className={cx('hidden rounded-full p-2.5 hover:bg-white/10 sm:block', guided ? 'text-accent-400' : 'text-white')} onClick={toggleGuided} aria-pressed={guided}
            aria-label="Quadro a quadro" title={guided ? 'Quadro a quadro ligado (Q)' : 'Ler quadro a quadro (Q)'}>
            <Focus className="h-5 w-5" />
          </button>
        )}
        <button className="hidden rounded-full p-2.5 text-white hover:bg-white/10 sm:block" onClick={toggleFullscreen} title="Tela cheia (F)">
          {fullscreen ? <Minimize className="h-5 w-5" /> : <Maximize className="h-5 w-5" />}
        </button>
        <button className="rounded-full p-2.5 text-white hover:bg-white/10" onClick={toggleAutoHide} aria-pressed={!prefs.autoHide}
          title={prefs.autoHide ? 'Os controles somem sozinhos — clique para deixá-los sempre visíveis' : 'Controles sempre visíveis — clique para que sumam sozinhos'}>
          {prefs.autoHide ? <EyeOff className="h-5 w-5" /> : <Eye className="h-5 w-5" />}
        </button>
        <button className="rounded-full p-2.5 text-white hover:bg-white/10" onClick={() => { setModeMenu(false); setSheet('settings') }} title="Ajustes do leitor">
          <SlidersHorizontal className="h-5 w-5" />
        </button>
      </div>

      {translated && !translationReady && (
        <div className="absolute inset-x-3 top-20 z-10 rounded-lg bg-amber-950/95 p-3 text-sm text-amber-200" role="status">
          {translation.error ? 'Não foi possível consultar a tradução.' : 'A tradução ainda não está pronta.'} Exibindo o original.
        </div>
      )}

      {/* barra inferior */}
      <div className={cx('absolute inset-x-0 bottom-0 z-20 bg-gradient-to-t from-black/90 to-transparent px-2 pb-2 pt-6 transition-[opacity,translate,visibility] duration-(--t-controls) ease-(--snap)',
        showUi ? 'visible opacity-100' : 'pointer-events-none invisible opacity-0 translate-y-4')} {...barHover}>
        <p className="text-center text-xs tabular-nums text-white [text-shadow:0_1px_3px_rgb(0_0_0/0.9)]">
          {sliderDrag != null ? `Página ${sliderDrag + 1} de ${total}` : ended ? 'Fim do capítulo' : `Página ${page + 1} de ${total}`}
        </p>
        <div className="mx-auto flex max-w-3xl items-center gap-1">
          <IconButton disabled={!chapter.prevChapterId} onClick={() => openChapter(chapter.prevChapterId)} title="Capítulo anterior (P)"><SkipBack className="h-5 w-5" /></IconButton>
          <div className="relative mx-1 flex flex-1 items-center">
            <PageThumb page={sliderDrag} total={total} src={sliderDrag != null ? pages[sliderDrag] : undefined} ready={sliderDrag != null && loadedPages.has(pages[sliderDrag])} rtl={rtl} />
            <input type="range" min={0} max={Math.max(0, total - 1)} value={shownPage} dir={rtl ? 'rtl' : 'ltr'} aria-label="Página"
              onChange={(e) => setSliderDrag(Number(e.target.value))} onPointerUp={commitSlider} onPointerCancel={commitSlider} onKeyUp={commitSlider} onBlur={commitSlider}
              className="h-1.5 w-full cursor-pointer accent-accent-500" />
          </div>
          <IconButton disabled={!chapter.nextChapterId} onClick={() => openChapter(chapter.nextChapterId)} title="Próximo capítulo (N)"><SkipForward className="h-5 w-5" /></IconButton>
          <IconButton onClick={() => setSheet('chapters')} title="Todos os capítulos (C)"><List className="h-5 w-5" /></IconButton>
        </div>
      </div>

      {sheet === 'chapters' && (
        <Sheet onClose={() => setSheet(null)}>
          <ChapterList chapter={chapter} chapters={siblings} loading={content.isLoading} error={content.error ? errorMessage(content.error) : null}
            onPick={(id) => { setSheet(null); if (id !== chapter.chapterId) openChapter(id) }} />
        </Sheet>
      )}

      {sheet === 'settings' && (
        <Sheet onClose={() => setSheet(null)}>
          <div className="space-y-4 px-5 pb-6">
            <Option label="Modo de leitura (vale para este título)">
              {MODES.map((m) => <Pill key={m.id} active={mode === m.id} onClick={() => pickMode(m.id)}>{m.label}</Pill>)}
            </Option>
            <Option label="Modo para títulos novos">
              <Pill active={prefs.defaultMode == null} onClick={() => setPrefs({ defaultMode: null })}>Automático</Pill>
              {MODES.map((m) => <Pill key={m.id} active={prefs.defaultMode === m.id} onClick={() => setPrefs({ defaultMode: m.id })}>{m.label}</Pill>)}
            </Option>
            <p className="text-xs text-zinc-500">
              Automático: webtoon/manhwa em rolagem contínua, HQ da esquerda para a direita e mangá da direita para a esquerda.
              Tiras longas são detectadas sozinhas.
            </p>
            <Option label="Fundo">
              {(Object.keys(BG) as Bg[]).map((b) => <Pill key={b} active={prefs.bg === b} onClick={() => setPrefs({ bg: b })}>{BG[b].label}</Pill>)}
            </Option>
            {vertical ? (
              <Option label="Largura da rolagem contínua">
                {(Object.keys(WIDTHS) as Width[]).map((w) => <Pill key={w} active={prefs.width === w} onClick={() => setPrefs({ width: w })}>{WIDTHS[w].label}</Pill>)}
              </Option>
            ) : (
              <Option label="Tamanho da página">
                <Pill active={prefs.fit === 'screen'} onClick={() => setPrefs({ fit: 'screen' })}>Caber na tela</Pill>
                <Pill active={prefs.fit === 'width'} onClick={() => setPrefs({ fit: 'width' })}>Ocupar a largura</Pill>
              </Option>
            )}
            {sideways && (
              <Option label="Efeito ao virar a página">
                <Pill active={prefs.turn === 'fold'} onClick={() => setPrefs({ turn: 'fold' })}>Dobrar como papel</Pill>
                <Pill active={prefs.turn === 'slide'} onClick={() => setPrefs({ turn: 'slide' })}>Deslizar</Pill>
                <Pill active={prefs.turn === 'none'} onClick={() => setPrefs({ turn: 'none' })}>Sem efeito</Pill>
              </Option>
            )}
            <div className="space-y-1">
              {!vertical && <Toggle label="Quadro a quadro: avançar passa pelos quadros antes de virar a página" value={prefs.guided} onChange={toggleGuided} />}
              {(mode === 'ltr' || mode === 'rtl') && <Toggle label="Duas páginas lado a lado (telas largas)" value={prefs.double} onChange={(v) => setPrefs({ double: v })} />}
              <Toggle label="Espaço entre páginas (vertical)" value={prefs.gap} onChange={(v) => setPrefs({ gap: v })} />
              <Toggle label="Tocar nas bordas para virar a página" value={prefs.tapZones} onChange={(v) => setPrefs({ tapZones: v })} />
              {'wakeLock' in navigator && <Toggle label="Manter a tela ligada" value={prefs.keepOn} onChange={(v) => setPrefs({ keepOn: v })} />}
              <Toggle label="Esconder os controles sozinho (mexer o mouse ou tocar no centro mostra)" value={prefs.autoHide} onChange={(v) => { if (v !== prefs.autoHide) toggleAutoHide() }} />
              {prefs.autoHide && <Toggle label="Mostrar número da página com os controles escondidos" value={prefs.pageNumber} onChange={(v) => setPrefs({ pageNumber: v })} />}
            </div>
            <p className="text-xs leading-relaxed text-zinc-500">
              Zoom: {wheelZooms ? 'roda do mouse' : 'Ctrl + roda do mouse'}, pinça, toque/clique duplo ou os botões da barra de cima; com zoom, arraste para mover.
              <br />
              {prefs.autoHide ? 'Mexer o mouse ou tocar no centro mostra os controles · ' : 'Controles fixos (o olho na barra de cima muda isso) · '}
              {vertical ? 'toque em cima/embaixo rola a tela' : mode === 'paged-vertical' ? 'toque em cima/embaixo troca de página' : 'toque nas laterais ou arraste para virar a página'}.
              <br />
              Teclado: ← → / Espaço navegar · F tela cheia · + − 0 zoom{vertical ? '' : ' · Q quadro a quadro'} · C capítulos · N/P próximo/anterior · Esc sair.
            </p>
          </div>
        </Sheet>
      )}

      {/* clique fora fecha o menu de modo */}
      {modeMenu && !overlayOpen && <div className="absolute inset-0 z-10" onClick={() => setModeMenu(false)} />}
    </div>
  )
}

/** Quanto multiplicar o zoom para um giro da roda: ~25% por clique; a pinça do touchpad manda passos pequenos. */
function wheelFactor(e: WheelEvent) {
  // Firefox informa linhas (deltaMode 1) ou páginas (2); converte para pixels
  const dy = e.deltaMode === 1 ? e.deltaY * 33 : e.deltaMode === 2 ? e.deltaY * 400 : e.deltaY
  const speed = e.ctrlKey && Math.abs(dy) < 50 ? 0.01 : 0.0025
  return Math.exp(-dy * speed)
}

function clampZoom(z: Zoom, w: number, h: number): Zoom {
  const mx = (z.s - 1) * w / 2
  const my = (z.s - 1) * h / 2
  return { s: z.s, x: Math.min(mx, Math.max(-mx, z.x)), y: Math.min(my, Math.max(-my, z.y)) }
}

/* ------------------------------------------------------------------ quadros ------------------------------------------------------------------ */

const FRAME_MARGIN = 1.06

/** Zoom que enche a tela com o quadro, centralizado (mesmo encostado na borda da página: o resto escurece). */
function frameZoom(f: Frame, w: number, h: number): Zoom {
  const s = Math.min(MAX_ZOOM, Math.max(1, Math.min(w / (f.w * FRAME_MARGIN), h / (f.h * FRAME_MARGIN))))
  return { s, x: -s * (f.x + f.w / 2 - w / 2), y: -s * (f.y + f.h / 2 - h / 2) }
}

const panelCache = new WeakMap<HTMLImageElement, { rtl: boolean; panels: Panel[] | null }>()

/** Quadros da posição atual em pixels da tela, na ordem de leitura. `null` se a página não carregou ou não tem quadros. */
function pageFrames(viewport: HTMLElement | null, unit: number, rtl: boolean): Frame[] | null {
  const sheet = viewport?.querySelector<HTMLElement>(`[data-unit="${unit}"]`)
  const images = [...sheet?.querySelectorAll<HTMLImageElement>('img[data-page-img]') ?? []]
    .sort((a, b) => Number(a.dataset.pageImg) - Number(b.dataset.pageImg))
  if (!sheet || !images.length || images.some((i) => !i.complete || !i.naturalWidth || i.offsetWidth === 0)) return null
  let any = false
  const frames = images.flatMap((img) => {
    let found = panelCache.get(img)
    if (!found || found.rtl !== rtl) panelCache.set(img, found = { rtl, panels: findPanels(img, rtl) })
    if (found.panels) any = true
    // offset* ignora o zoom: mede a página como ela é sem ele
    let x = 0
    let y = 0
    for (let n: HTMLElement | null = img; n && n !== sheet; n = n.offsetParent as HTMLElement | null) { x += n.offsetLeft; y += n.offsetTop }
    // ao lado de uma página com quadros, a que não tem entra inteira
    return (found.panels ?? [{ x: 0, y: 0, w: 1, h: 1 }])
      .map((p) => ({ x: x + p.x * img.offsetWidth, y: y + p.y * img.offsetHeight, w: p.w * img.offsetWidth, h: p.h * img.offsetHeight }))
  })
  return any ? frames : null
}

/* ------------------------------------------------------------------ páginas ------------------------------------------------------------------ */

function UnitView({ pages, rtl, fit, double, bg, copy, onRatio, onReady }: {
  pages: { src: string; index: number }[]; rtl: boolean; fit: Fit; double: boolean; bg: Bg; onRatio: (r: number) => void
  /** Segunda cópia da folha, usada no verso da dobra. */
  copy?: boolean
  onReady?: () => void
}) {
  const ordered = rtl ? [...pages].reverse() : pages
  const width = fit === 'width'
  const ref = useRef<HTMLDivElement>(null)
  useEffect(() => { if (!copy) ref.current?.scrollTo({ top: 0 }) }, [pages[0]?.index, copy])
  return (
    <div ref={ref} data-scroller className={cx('flex h-full w-full justify-center', width ? 'items-start overflow-y-auto' : 'items-center')}>
      {ordered.map((p) => (
        <PageImage key={p.src} src={p.src} index={p.index} bg={bg} eager onRatio={copy ? undefined : onRatio} onReady={onReady}
          boxClassName={cx('flex justify-center', double ? 'w-1/2' : 'w-full', !width && 'h-full items-center', double && (p === ordered[0] ? 'justify-end' : 'justify-start'))}
          imgClassName={width ? 'block w-full h-auto' : 'block max-h-full max-w-full object-contain'}
          loadingHeight="100%" />
      ))}
    </div>
  )
}

/* ------------------------------------------------------------------ peças ------------------------------------------------------------------ */

/** Páginas que já apareceram nesta sessão: abrem sem passar pelo "carregando". */
const loadedPages = new Set<string>()

function PageImage({ src, index, bg, imgClassName, boxClassName, loadingHeight, eager, onRatio, onReady }: {
  src: string; index: number; bg: Bg; imgClassName: string; boxClassName?: string; loadingHeight: string; eager?: boolean
  onRatio?: (ratio: number) => void; onReady?: () => void
}) {
  const [state, setState] = useState<'loading' | 'ok' | 'error'>(() => loadedPages.has(src) ? 'ok' : 'loading')
  const [attempt, setAttempt] = useState(0)
  const fg = BG[bg].fg
  if (state === 'error') {
    return (
      <div className={cx('relative', boxClassName)}>
        <div className={cx('flex w-full flex-col items-center justify-center gap-2 text-sm', fg)} style={{ height: loadingHeight }} data-no-gesture>
          Falha ao carregar a página {index + 1}
          <button className="btn-secondary" onClick={() => { setState('loading'); setAttempt((a) => a + 1) }}>Tentar de novo</button>
        </div>
      </div>
    )
  }
  return (
    <div className={cx('relative', boxClassName)}>
      {/* enquanto carrega, a imagem ocupa o espaço do marcador (assim o carregamento sob demanda funciona) */}
      <img
        src={attempt ? `${src}${src.includes('?') ? '&' : '?'}r=${attempt}` : src} alt={`Página ${index + 1}`} draggable={false} data-page-img={index}
        loading={eager ? 'eager' : 'lazy'} decoding={state === 'ok' ? 'sync' : 'async'}
        onLoad={(e) => {
          setState('ok')
          loadedPages.add(src)
          onReady?.()
          const img = e.currentTarget
          if (onRatio && img.naturalWidth > 0) onRatio(img.naturalHeight / img.naturalWidth)
        }}
        onError={() => setState('error')}
        className={cx(imgClassName, state === 'loading' && 'opacity-0')}
        style={state === 'loading' ? { width: '100%', height: loadingHeight } : undefined}
      />
      {state === 'loading' && (
        <div className="pointer-events-none absolute inset-0 flex flex-col items-center justify-center gap-1.5">
          <Spinner className="h-7 w-7" />
          <span className={cx('text-xs tabular-nums', fg)}>{index + 1}</span>
        </div>
      )}
    </div>
  )
}

function EndPanel({ chapter, nextLabel, bg, onNext }: { chapter: ReaderChapter; nextLabel?: string; bg: Bg; onNext: () => void }) {
  return (
    <div className="flex max-w-md flex-col items-center gap-3 p-6 text-center" data-no-tap>
      <p className={cx('text-lg font-bold', bg === 'white' ? 'text-black' : 'text-white')}>Fim de {chapter.label}</p>
      <p className="text-sm text-zinc-500">Marcado como lido.</p>
      {chapter.nextChapterId ? (
        <button className="btn-primary h-11 max-w-full px-5" onClick={onNext}>
          <span className="truncate">{nextLabel ? `Próximo: ${nextLabel}` : 'Próximo capítulo'}</span> <ChevronRight className="h-4 w-4 shrink-0" />
        </button>
      ) : <p className="text-sm text-zinc-500">Este é o último capítulo disponível.</p>}
      <Link to={`/conteudo/${chapter.contentId}`} className="text-sm text-zinc-400 underline-offset-4 hover:text-white hover:underline">Voltar ao título</Link>
    </div>
  )
}

function ChapterList({ chapter, chapters, loading, error, onPick }: {
  chapter: ReaderChapter; chapters: ChapterView[]; loading: boolean; error: string | null; onPick: (id: string) => void
}) {
  const [newestFirst, setNewestFirst] = useState(true)
  const shown = newestFirst ? [...chapters].reverse() : chapters
  const currentRef = useRef<HTMLButtonElement>(null)
  useEffect(() => { currentRef.current?.scrollIntoView({ block: 'center' }) }, [chapters.length, newestFirst])
  return (
    <div className="flex max-h-[75vh] flex-col">
      <div className="flex items-center gap-2 pb-2 pl-5 pr-2">
        <div className="min-w-0 flex-1">
          <p className="text-[17px] font-bold">Capítulos</p>
          {!loading && !error && (
            <p className="truncate text-xs text-zinc-500">{chapters.filter((c) => c.read).length} de {chapters.length} lidos · {chapter.contentTitle}</p>
          )}
        </div>
        <button className="rounded-lg px-3 py-1.5 text-xs text-accent-400 hover:bg-white/5" onClick={() => setNewestFirst((v) => !v)}>
          {newestFirst ? 'Mais novos primeiro' : 'Mais antigos primeiro'}
        </button>
      </div>
      {loading ? (
        <div className="flex h-48 items-center justify-center"><Spinner className="h-7 w-7" /></div>
      ) : error ? (
        <p className="px-5 py-10 text-center text-sm text-zinc-400">{error}</p>
      ) : (
        <div className="overflow-y-auto overscroll-contain">
          {shown.map((c) => {
            const current = c.id === chapter.chapterId
            const info = current ? 'Lendo agora' : c.read ? 'Lido'
              : c.progressPage != null && c.progressPage > 0 && c.pageCount ? `Página ${c.progressPage + 1} de ${c.pageCount}` : null
            return (
              <button key={c.id} ref={current ? currentRef : undefined} onClick={() => onPick(c.id)}
                className={cx('block w-full px-5 py-3 text-left hover:bg-white/5', current && 'bg-accent-600/20')}>
                <span className={cx('line-clamp-2 text-sm', current ? 'font-bold text-accent-400' : c.read ? 'text-zinc-500' : 'text-white')}>
                  {c.label}{c.title && c.title !== c.label ? ` · ${c.title}` : ''}
                </span>
                {info && <span className="block text-[11px] text-zinc-500">{info}{c.downloaded && !current ? ' · baixado' : ''}</span>}
              </button>
            )
          })}
        </div>
      )}
    </div>
  )
}

/** Painel que sobe de baixo, como o bottom sheet do app. */
function Sheet({ onClose, children }: { onClose: () => void; children: ReactNode }) {
  return createPortal(
    <div className="fixed inset-0 z-50 flex items-end justify-center bg-black/50 animate-fade-in" onClick={onClose}>
      <div className="relative reader-sheet max-h-[85vh] w-full max-w-xl overflow-y-auto rounded-t-3xl border-t border-ink-700 bg-ink-850 pt-3 text-zinc-100 shadow-2xl"
        onClick={(e) => e.stopPropagation()}>
        <div className="mx-auto mb-3 h-1 w-9 rounded-full bg-zinc-600" />
        <button className="absolute right-3 top-2 rounded-full p-1.5 text-zinc-400 hover:bg-white/10 hover:text-white" onClick={onClose} aria-label="Fechar">
          <X className="h-4 w-4" />
        </button>
        {children}
      </div>
    </div>,
    document.body,
  )
}

function IconButton({ children, onClick, disabled, title }: { children: ReactNode; onClick: () => void; disabled?: boolean; title: string }) {
  return (
    <button className="rounded-full p-2.5 text-white hover:bg-white/10 disabled:text-zinc-600 disabled:hover:bg-transparent" onClick={onClick} disabled={disabled} title={title} aria-label={title}>
      {children}
    </button>
  )
}

function Option({ label, children }: { label: string; children: ReactNode }) {
  return (
    <div>
      <p className="mb-1.5 text-xs text-zinc-500">{label}</p>
      <div className="flex flex-wrap gap-2">{children}</div>
    </div>
  )
}

function Pill({ active, onClick, children }: { active: boolean; onClick: () => void; children: ReactNode }) {
  return <button onClick={onClick} className={cx('chip', active && 'chip-active')}>{children}</button>
}

function Toggle({ label, value, onChange }: { label: string; value: boolean; onChange: (v: boolean) => void }) {
  return (
    <button className="flex w-full items-center gap-3 py-2 text-left text-sm" role="switch" aria-checked={value} onClick={() => onChange(!value)}>
      <span className="flex-1">{label}</span>
      <span className={cx('relative h-6 w-11 shrink-0 rounded-full transition-colors', value ? 'bg-accent-600' : 'bg-ink-600')}>
        <span className={cx('absolute top-0.5 h-5 w-5 rounded-full bg-white shadow transition-transform', value ? 'translate-x-5.5' : 'translate-x-0.5')} />
      </span>
    </button>
  )
}
