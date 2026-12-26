import { useMemo } from 'react'
import { cadenceLabel, forecastNextRelease, forecastWhen } from '../lib/releaseForecast'

/** Linha "Próximo capítulo" da ficha do título (dentro de um <dl>): some quando não há previsão confiável. */
export function NextReleaseRow({ chapters, status, comic }: {
  chapters: { number: number | null; publishedAt: string | null }[]
  status: string | null | undefined
  comic?: boolean
}) {
  const f = useMemo(() => forecastNextRelease(chapters, status), [chapters, status])
  if (!f) return null
  const hint = `Estimativa pelas datas dos últimos ${f.basedOn} lançamentos. As fontes não informam a data oficial: `
    + 'pode errar se a obra mudar de ritmo ou entrar em hiato.'
  return (
    <>
      <dt className="text-zinc-500">{comic ? 'Próxima edição' : 'Próximo capítulo'}</dt>
      <dd title={hint}>
        {f.late
          ? <span className="text-amber-300">Atrasado: a previsão era {forecastWhen(f)}</span>
          : <span className="text-emerald-300">Previsto para {forecastWhen(f)}</span>}
        <span className="text-zinc-500"> · {cadenceLabel(f.intervalDays)}</span>
      </dd>
    </>
  )
}
