import { ArrowLeft, ArrowRight, ArrowUpRight, X } from 'lucide-react'
import { useEffect, useRef, useState } from 'react'
import { Link } from 'react-router'

type Pose = 'wave' | 'point' | 'search' | 'read'

export function Nori({ pose, className = '' }: { pose: Pose; className?: string }) {
  return <span aria-hidden="true" className={`nori nori-${pose} ${className}`} />
}

export function Wordmark() {
  return <span className="wordmark">Manga<span>Verse</span></span>
}

const steps: { title: string; pose: Pose; message: string; link?: [string, string] }[] = [
  {
    title: 'Oi, eu sou o Nori!', pose: 'wave',
    message: 'Vou te mostrar como encontrar uma história e retomar a leitura de onde parou. Se precisar de mim depois, clique no meu rosto ao lado da busca.',
  },
  {
    title: 'Escolha uma fonte', pose: 'point',
    message: 'Cada fonte traz um catálogo diferente. Em Fontes e extensões, ative a MangaDex ou instale uma extensão do Suwayomi no idioma que você lê.',
    link: ['/fontes', 'Ver fontes'],
  },
  {
    title: 'Descubra sua próxima leitura', pose: 'read',
    message: 'Em Explorar, escolha a fonte no topo e passe pelos destaques. Clique em uma capa para ver a sinopse e os capítulos disponíveis.',
    link: ['/explorar', 'Explorar o catálogo'],
  },
  {
    title: 'Já sabe o título?', pose: 'search',
    message: 'Digite o nome na barra de busca e pressione Enter. Se a série não aparecer, use Buscar em extensões para procurar também nas que ainda não instalou.',
    link: ['/pesquisa', 'Abrir pesquisa'],
  },
  {
    title: 'Monte sua biblioteca', pose: 'point',
    message: 'Na página da obra, clique em “Adicionar à biblioteca”. Para acompanhar os próximos capítulos, escolha “Adicionar e monitorar”.',
    link: ['/biblioteca', 'Ver biblioteca'],
  },
  {
    title: 'Uma página de cada vez', pose: 'read',
    message: 'Clique em Ler ao lado de um capítulo. No computador, use as setas para navegar, C para escolher outro capítulo e F para tela cheia. No Início, você pode continuar de onde parou.',
  },
  {
    title: 'Já tem os arquivos?', pose: 'search',
    message: 'Na biblioteca, escolha “Importar arquivos locais” e indique uma pasta do servidor com seus volumes. Os downloads feitos pelo MangaVerse têm uma fila própria no menu Downloads.',
    link: ['/biblioteca?importar=1', 'Importar arquivos'],
  },
  {
    title: 'Qual é a sua cor?', pose: 'wave',
    message: 'Escolhi o coral do meu cachecol. Em Configurações, procure Aparência para mudar a cor e o fundo. Sua escolha fica salva neste navegador. Boa leitura!',
    link: ['/configuracoes', 'Abrir configurações'],
  },
]

const guideKey = 'mangaverse:guide:seen'

export function GuideButton() {
  const [open, setOpen] = useState(() => {
    try { return localStorage.getItem(guideKey) !== '1' } catch { return false }
  })
  function close() {
    setOpen(false)
    try { localStorage.setItem(guideKey, '1') } catch { /* armazenamento desativado */ }
  }
  return (
    <>
      <button type="button" className="guide-button" onClick={() => setOpen(true)} aria-label="Abrir guia com Nori" aria-haspopup="dialog">
        <Nori pose="wave" className="w-10" />
        <span className="hidden sm:inline">Guia do Nori</span>
      </button>
      {open && <Guide onClose={close} />}
    </>
  )
}

function Guide({ onClose }: { onClose: () => void }) {
  const dialog = useRef<HTMLDialogElement>(null)
  const [index, setIndex] = useState(0)
  const step = steps[index]
  const last = index === steps.length - 1
  useEffect(() => {
    const element = dialog.current!
    element.showModal()
    return () => element.close()
  }, [])
  return (
    <dialog ref={dialog} className="guide" aria-label="Guia do MangaVerse" onCancel={onClose}
      onKeyDown={(e) => {
        if (e.key === 'ArrowLeft' && index > 0) setIndex(index - 1)
        if (e.key === 'ArrowRight' && !last) setIndex(index + 1)
      }}>
      <div className="flex items-center justify-between px-5 py-3">
        <span className="kicker">Guia do Nori · {index + 1} de {steps.length}</span>
        <button className="btn-ghost px-2" onClick={onClose}>{last ? 'Fechar' : 'Pular'} <X size={16} /></button>
      </div>
      <div className="h-1 bg-ink-700">
        <div className="h-full bg-accent-400 transition-[width] duration-300" style={{ width: `${100 * (index + 1) / steps.length}%` }} />
      </div>
      <div aria-live="polite" aria-atomic="true">
        <div key={index} className="guide-panel ink-panel">
          <Nori pose={step.pose} />
          <div className="speech">
            <h2>{step.title}</h2>
            <p>{step.message}</p>
            {step.link && <Link to={step.link[0]} onClick={onClose}>{step.link[1]} <ArrowUpRight size={16} /></Link>}
          </div>
        </div>
      </div>
      <div className="flex items-center justify-between gap-2 p-4">
        <button className="btn-ghost" disabled={!index} onClick={() => setIndex(index - 1)}><ArrowLeft size={16} /> Voltar</button>
        <button className="btn-primary" onClick={() => last ? onClose() : setIndex(index + 1)}>{last ? 'Começar' : 'Próximo'} <ArrowRight size={16} /></button>
      </div>
    </dialog>
  )
}
