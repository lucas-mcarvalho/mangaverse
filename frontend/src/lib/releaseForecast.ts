/**
 * Previsão do próximo capítulo a partir das datas dos que já saíram.
 *
 * As fontes não informam quando sai o próximo capítulo, então a data é estimada pelo ritmo recente:
 * cada número de capítulo conta uma vez (a data mais antiga entre idiomas e scans), capítulos antigos
 * reenviados são ignorados e capítulos do mesmo dia viram um só lançamento. O ritmo é o intervalo mais
 * comum entre os últimos lançamentos; um intervalo com o dobro dele (semana de pausa, comum em revistas
 * semanais) ainda conta como regular. Sem ritmo regular, com a obra finalizada ou parada há muito tempo,
 * não há previsão.
 *
 * A mesma regra existe no app Android (ReleaseForecast.kt): mudanças aqui devem ir para lá também.
 */

const DAY = 24 * 60 * 60 * 1000
/** Quantos lançamentos recentes entram na conta (dão 8 intervalos). */
const RECENT = 9
/** Mínimo de lançamentos com data para haver previsão (3 intervalos). */
const MIN_RELEASES = 4
/** Fração dos intervalos que precisa bater com o ritmo (ou com o dobro dele, pausa) para contar como regular. */
const MIN_REGULAR = 0.7
/** Fração dos intervalos que precisa estar perto do próprio ritmo, sem contar pausas. */
const MIN_BASE = 0.4
/** Tolerância (fração do ritmo) para um intervalo contar como "no ritmo". */
const TOLERANCE = 0.3
/** Intervalo máximo (dias) para ainda prever algo. */
const MAX_INTERVAL = 60

const NO_FORECAST_STATUS = new Set(['completed', 'cancelled', 'hiatus'])

export interface ReleaseForecast {
  /** Meia-noite (horário local) do dia previsto. */
  date: Date
  /** Dias entre hoje e a data prevista (negativo se já passou). */
  daysUntil: number
  /** Intervalo típico entre lançamentos, em dias. */
  intervalDays: number
  /** A data prevista já passou e o capítulo ainda não saiu. */
  late: boolean
  /** Quantos lançamentos foram usados na estimativa. */
  basedOn: number
}

/** Dia local (número de dias desde 1970 no fuso do aparelho). */
function localDay(t: number): number {
  const d = new Date(t)
  return Math.round(Date.UTC(d.getFullYear(), d.getMonth(), d.getDate()) / DAY)
}

function fromLocalDay(day: number): Date {
  const u = new Date(day * DAY)
  return new Date(u.getUTCFullYear(), u.getUTCMonth(), u.getUTCDate())
}

/**
 * O intervalo mais comum: para cada intervalo, conta quantos ficam a ±25% dele; vence o que reúne mais
 * (no empate, o menor, para uma semana de pausa não virar o ritmo) e o resultado é a mediana do grupo.
 */
function baseInterval(gaps: number[]): number {
  const around = (g: number) => gaps.filter((x) => x >= g * 0.75 && x <= g * 1.25)
  let best = around(gaps[0])
  let bestGap = gaps[0]
  for (const g of gaps) {
    const group = around(g)
    if (group.length > best.length || (group.length === best.length && g < bestGap)) { best = group; bestGap = g }
  }
  return median(best)
}

function median(values: number[]): number {
  const s = [...values].sort((a, b) => a - b)
  const mid = Math.floor(s.length / 2)
  return s.length % 2 ? s[mid] : (s[mid - 1] + s[mid]) / 2
}

export function forecastNextRelease(
  chapters: { number: number | null; publishedAt: string | null }[],
  status: string | null | undefined,
  now: number = Date.now(),
): ReleaseForecast | null {
  if (status && NO_FORECAST_STATUS.has(status.toLowerCase())) return null

  // uma data por número de capítulo: a primeira vez que ele apareceu
  const firstSeen = new Map<string, number>()
  chapters.forEach((c, i) => {
    if (!c.publishedAt) return
    const t = new Date(c.publishedAt).getTime()
    if (!Number.isFinite(t) || t <= 0 || t > now + DAY) return
    const key = c.number != null && c.number >= 0 ? `n${c.number}` : `i${i}`
    const prev = firstSeen.get(key)
    if (prev == null || t < prev) firstSeen.set(key, t)
  })

  // só conta o que avançou a obra: um número menor que o maior já lançado é capítulo antigo reenviado
  let highest = -Infinity
  const releases = Array.from(firstSeen, ([key, t]) => ({ n: key.startsWith('n') ? Number(key.slice(1)) : null, t }))
    .sort((a, b) => a.t - b.t)
    .filter((r) => {
      if (r.n == null) return true
      if (r.n < highest) return false
      highest = r.n
      return true
    })
  const days = Array.from(new Set(releases.map((r) => localDay(r.t)))).sort((a, b) => a - b).slice(-RECENT)
  if (days.length < MIN_RELEASES) return null

  const gaps = days.slice(1).map((d, i) => d - days[i])
  const interval = baseInterval(gaps)
  if (interval > MAX_INTERVAL) return null
  const near = (g: number, target: number) => Math.abs(g - target) <= interval * TOLERANCE
  const onBase = gaps.filter((g) => near(g, interval)).length
  const regular = gaps.filter((g) => near(g, interval) || near(g, 2 * interval)).length
  if (onBase / gaps.length < MIN_BASE || regular / gaps.length < MIN_REGULAR) return null

  const last = days[days.length - 1]
  const today = localDay(now)
  // muito tempo sem nada: provavelmente pausou, e a previsão só confundiria
  if (today - last > Math.max(3 * interval, interval + 14)) return null

  const next = last + Math.max(1, Math.round(interval))
  return {
    date: fromLocalDay(next),
    daysUntil: next - today,
    intervalDays: interval,
    late: next < today,
    basedOn: days.length,
  }
}

/** "ritmo semanal", "um a cada ~10 dias"… */
export function cadenceLabel(intervalDays: number): string {
  const d = Math.round(intervalDays)
  if (d <= 1) return 'ritmo diário'
  if (d === 7) return 'ritmo semanal'
  if (d === 14) return 'ritmo quinzenal'
  if (d >= 28 && d <= 31) return 'ritmo mensal'
  return `um a cada ~${d} dias`
}

/** Texto curto da previsão: "amanhã", "sáb., 27 de dez."… */
export function forecastWhen(f: ReleaseForecast): string {
  if (f.daysUntil === 0) return 'hoje'
  if (f.daysUntil === 1) return 'amanhã'
  return f.date.toLocaleDateString('pt-BR', { weekday: 'short', day: 'numeric', month: 'short' })
}
