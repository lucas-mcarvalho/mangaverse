import { useState, type FormEvent } from 'react'
import { LogIn } from 'lucide-react'
import { errorMessage } from '../api/client'
import { Nori, Wordmark } from '../components/Nori'
import { Spinner } from '../components/ui'
import { useAuth } from '../hooks/useAuth'

export default function LoginPage() {
  const { login } = useAuth()
  const [username, setUsername] = useState('admin')
  const [password, setPassword] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)

  const submit = async (e: FormEvent) => {
    e.preventDefault()
    setBusy(true)
    setError(null)
    try {
      await login(username, password)
    } catch (err) {
      setError(errorMessage(err))
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="login-stage">
      <div className="login-spread">
        <div className="login-art">
          <h1><Wordmark /></h1>
          <div className="sunburst" />
          <Nori pose="read" />
        </div>
        <form onSubmit={submit} className="login-form space-y-5">
          <div className="mb-7">
            <img src="/favicon.svg" alt="" className="mb-4 h-11 w-11" />
            <h2 className="text-3xl font-black text-white">Acesse sua biblioteca</h2>
            <p className="mt-2 text-sm text-zinc-400">Entre para continuar suas leituras.</p>
          </div>
          <label className="block space-y-1.5">
            <span className="text-sm text-zinc-300">Usuário</span>
            <input className="input" value={username} onChange={(e) => setUsername(e.target.value)} autoComplete="username" required />
          </label>
          <label className="block space-y-1.5">
            <span className="text-sm text-zinc-300">Senha</span>
            <input className="input" type="password" value={password} onChange={(e) => setPassword(e.target.value)} autoComplete="current-password" required autoFocus />
          </label>
          {error && <p className="rounded-lg bg-red-500/10 px-3 py-2 text-sm text-red-300">{error}</p>}
          <button className="btn-primary w-full py-3" disabled={busy}>{busy ? <Spinner className="h-4 w-4 text-ink-950" /> : <LogIn className="h-4 w-4" />} Entrar</button>
        </form>
      </div>
    </div>
  )
}
