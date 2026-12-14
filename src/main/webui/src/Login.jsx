import { useState } from 'react'
import { api } from './api.js'

// Formulaire de connexion. L'endpoint /api/auth/login arrive à l'étape 4.
export default function Login({ onLogin }) {
  const [username, setUsername] = useState('')
  const [password, setPassword] = useState('')
  const [error, setError] = useState(null)
  const [busy, setBusy] = useState(false)

  async function submit(e) {
    e.preventDefault()
    setBusy(true)
    setError(null)
    try {
      onLogin(await api('/auth/login', { method: 'POST', body: { username, password } }))
    } catch (err) {
      setError(err.status === 401 ? 'Identifiant ou mot de passe incorrect.' : err.message)
    } finally {
      setBusy(false)
    }
  }

  return (
    <form className="card login" onSubmit={submit}>
      <h2>Connexion</h2>
      <label>
        Identifiant
        <input value={username} onChange={(e) => setUsername(e.target.value)} autoComplete="username" required autoFocus />
      </label>
      <label>
        Mot de passe
        <input type="password" value={password} onChange={(e) => setPassword(e.target.value)} autoComplete="current-password" required />
      </label>
      {error && <p className="error">{error}</p>}
      <button disabled={busy}>{busy ? 'Connexion…' : 'Se connecter'}</button>
    </form>
  )
}
