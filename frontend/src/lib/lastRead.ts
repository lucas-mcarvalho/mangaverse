/**
 * Capítulo de onde a pessoa acabou de sair no leitor. A página da obra, aberta logo em seguida, rola até ele em vez de
 * voltar ao topo.
 */
let last: { contentId: string; chapterId: string; at: number } | null = null

export function leftReader(contentId: string, chapterId: string) {
  last = { contentId, chapterId, at: Date.now() }
}

/** Capítulo recém-fechado desta obra, uma vez só; `null` se ela foi aberta de outro lugar. */
export function takeLeftChapter(contentId: string): string | null {
  const l = last
  last = null
  return l && l.contentId === contentId && Date.now() - l.at < 3000 ? l.chapterId : null
}
