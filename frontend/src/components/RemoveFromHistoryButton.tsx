import { useMutation, useQueryClient } from '@tanstack/react-query'
import { X } from 'lucide-react'
import { api, errorMessage } from '../api/client'
import { useToast } from './Toast'
import { Spinner } from './ui'

/** Tira o título de "Continuar lendo". Ele segue na biblioteca, com os capítulos lidos marcados. */
export function RemoveFromHistoryButton({ entryId, title }: { entryId: string; title: string }) {
  const qc = useQueryClient()
  const toast = useToast()
  const remove = useMutation({
    mutationFn: () => api.delete(`/library/${entryId}/history`),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['dashboard'] })
      toast.success(`${title} removido do histórico. Continua na biblioteca.`)
    },
    onError: (error) => toast.error(errorMessage(error)),
  })
  return (
    <button className="btn-ghost shrink-0 px-2 py-1.5 text-xs" disabled={remove.isPending} onClick={() => remove.mutate()}
      aria-label={`Remover ${title} do histórico`} title="Tirar de Continuar lendo e manter na biblioteca">
      {remove.isPending ? <Spinner className="h-4 w-4" /> : <X className="h-4 w-4" />} Remover do histórico
    </button>
  )
}
