/**
 * Aparência: cor de destaque e tom de fundo (as mesmas opções do app Android). Fica salvo neste navegador e é
 * aplicado trocando as variáveis de cor do Tailwind (--color-accent-*, --color-ink-*) na raiz da página.
 */

import { EASE, MS, reducedMotion } from './motion'

export interface AccentColor { id: string; label: string; c400: string; c500: string; c600: string }
export interface BackgroundTone { id: string; label: string; ink: Record<'950' | '900' | '850' | '800' | '700' | '600' | '500', string> }

export const ACCENTS: AccentColor[] = [
  { id: 'coral', label: 'Coral', c400: '#ff806b', c500: '#f56350', c600: '#c33b30' },
  { id: 'purple', label: 'Roxo', c400: '#a78bfa', c500: '#8b5cf6', c600: '#7c3aed' },
  { id: 'blue', label: 'Azul', c400: '#60a5fa', c500: '#3b82f6', c600: '#2563eb' },
  { id: 'cyan', label: 'Ciano', c400: '#22d3ee', c500: '#06b6d4', c600: '#0891b2' },
  { id: 'green', label: 'Verde', c400: '#34d399', c500: '#10b981', c600: '#059669' },
  { id: 'amber', label: 'Âmbar', c400: '#fbbf24', c500: '#f59e0b', c600: '#d97706' },
  { id: 'orange', label: 'Laranja', c400: '#fb923c', c500: '#f97316', c600: '#ea580c' },
  { id: 'red', label: 'Vermelho', c400: '#f87171', c500: '#ef4444', c600: '#dc2626' },
  { id: 'pink', label: 'Rosa', c400: '#f472b6', c500: '#ec4899', c600: '#db2777' },
]

export const BACKGROUNDS: BackgroundTone[] = [
  { id: 'dark', label: 'Escuro', ink: { 950: '#090d15', 900: '#0c1019', 850: '#121824', 800: '#171f2d', 700: '#222e40', 600: '#344154', 500: '#4a5b72' } },
  { id: 'amoled', label: 'Preto (AMOLED)', ink: { 950: '#000000', 900: '#000000', 850: '#0a0a0a', 800: '#111111', 700: '#1a1a1a', 600: '#262626', 500: '#3a3a3a' } },
  { id: 'navy', label: 'Azul-noite', ink: { 950: '#070b16', 900: '#0b1120', 850: '#0f172a', 800: '#131c31', 700: '#1e293b', 600: '#334155', 500: '#475569' } },
]

export interface Theme { accent: string; background: string }

const KEY = 'mangaverse:theme'

export function loadTheme(): Theme {
  try {
    const t = JSON.parse(localStorage.getItem(KEY) ?? '{}') as Partial<Theme>
    return { accent: t.accent ?? 'coral', background: t.background ?? 'dark' }
  } catch {
    return { accent: 'coral', background: 'dark' }
  }
}

export function saveTheme(t: Theme) {
  try {
    localStorage.setItem(KEY, JSON.stringify(t))
  } catch {
    // só nesta sessão
  }
  applyTheme(t)
}

/** Troca a cor num círculo que se espalha do ponto tocado. Sem suporte do navegador (ou com movimento reduzido), troca na hora. */
export function spreadTheme(x: number, y: number, apply: () => void) {
  if (!document.startViewTransition || reducedMotion()) { apply(); return }
  const r = Math.hypot(Math.max(x, window.innerWidth - x), Math.max(y, window.innerHeight - y))
  // uma troca nova encerra a anterior sozinha; as promessas canceladas não são erro
  const change = document.startViewTransition(apply)
  change.ready.then(() => document.documentElement.animate(
    { clipPath: [`circle(0 at ${x}px ${y}px)`, `circle(${r}px at ${x}px ${y}px)`] },
    { duration: MS.theme, easing: EASE, pseudoElement: '::view-transition-new(root)' },
  )).catch(() => undefined)
  change.finished.catch(() => undefined)
}

export function applyTheme(t: Theme) {
  const accent = ACCENTS.find((a) => a.id === t.accent) ?? ACCENTS[0]
  const bg = BACKGROUNDS.find((b) => b.id === t.background) ?? BACKGROUNDS[0]
  const root = document.documentElement.style
  root.setProperty('--color-accent-400', accent.c400)
  root.setProperty('--color-accent-500', accent.c500)
  root.setProperty('--color-accent-600', accent.c600)
  for (const [shade, value] of Object.entries(bg.ink)) root.setProperty(`--color-ink-${shade}`, value)
  document.querySelector('meta[name="theme-color"]')?.setAttribute('content', bg.ink[900])
}
