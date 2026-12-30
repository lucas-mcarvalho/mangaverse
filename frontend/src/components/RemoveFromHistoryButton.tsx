import { useQueryClient } from '@tanstack/react-query'
import { X } from 'lucide-react'
import { errorMessage } from '../api/client'
import { removeLater, showAgain, undoRemoval } from '../lib/historyRemovals'
import { useToast } from './Toast'

/** Tira o título de "Continuar lendo". Ele segue na biblioteca, com os capítulos lidos marcados. Dá para desfazer por 5 s. */
export function RemoveFromHistoryButton({ entryId, title }: { entryId: string; title: string }) {
  const qc = useQueryClient()
  const toast = useToast()
  const remove = () => {
    removeLater(entryId,
      // só deixa de esconder quando a lista nova já veio sem o título
      () => { qc.invalidateQueries({ queryKey: ['dashboard'] }).finally(() => showAgain(entryId)) },
      (error) => toast.error(errorMessage(error)))
    toast.undo(`${title} removido do histórico. Continua na biblioteca.`, () => undoRemoval(entryId))
  }
  return (
    <button className="btn-ghost shrink-0 px-2 py-1.5 text-xs" onClick={remove}
      aria-label={`Remover ${title} do histórico`} title="Tirar de Continuar lendo e manter na biblioteca">
      <X className="h-4 w-4" /> Remover do histórico
    </button>
  )
}
