import { Heart } from 'lucide-react'
import { useEffect, useRef } from 'react'
import { cx } from '../lib/format'
import { MS, play, springTiming } from '../lib/motion'

const DOTS = 14

/** Favoritar estoura pontos de retícula em volta do coração. Só no toque que favorita: abrir a página ou desfavoritar não. */
export function FavoriteButton({ favorite, onChange }: { favorite: boolean; onChange: (v: boolean) => void }) {
  const box = useRef<HTMLSpanElement>(null)
  const asked = useRef(false)
  useEffect(() => {
    const el = box.current
    if (!favorite || !asked.current || !el) { if (favorite) asked.current = false; return }
    asked.current = false
    play(el.querySelector('svg')!, [{ transform: 'scale(.45)' }, { transform: 'none' }], springTiming('favorite'))
    for (let i = 0; i < DOTS; i++) {
      const dot = document.createElement('i')
      dot.className = 'halftone-dot'
      el.append(dot)
      // duas voltas de pontos, a de fora menor, como numa retícula
      const outer = i % 2 === 1
      const angle = i / DOTS * 2 * Math.PI
      const far = outer ? 27 : 19
      const at = (r: number, s: number) => ({ transform: `translate(${Math.cos(angle) * r}px, ${Math.sin(angle) * r}px) scale(${s})` })
      const a = play(dot, [{ ...at(5, .3), opacity: 1 }, { ...at(far * .8, outer ? .7 : 1.1), opacity: 1, offset: .45 }, { ...at(far, 0), opacity: 0 }], { duration: MS.turn, fill: 'both' })
      if (a) a.onfinish = a.oncancel = () => dot.remove(); else dot.remove()
    }
  }, [favorite])
  return (
    <button aria-pressed={favorite} className={cx('btn-secondary favorite-btn', favorite && 'text-pink-accent')}
      onClick={() => { asked.current = !favorite; onChange(!favorite) }}>
      <span ref={box} className="relative inline-flex"><Heart className={cx('h-4 w-4', favorite && 'fill-current')} /></span> {favorite ? 'Favorito' : 'Favoritar'}
    </button>
  )
}
