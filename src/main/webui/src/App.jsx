import { useEffect, useState } from 'react'
import { api } from './api.js'
import Install from './Install.jsx'
import Login from './Login.jsx'

export default function App() {
  const [status, setStatus] = useState(null)
  // undefined : pas encore vérifié ; null : pas de session.
  const [user, setUser] = useState(undefined)

  // Relit l'état toutes les 3 s tant que l'installation n'est pas finie.
  useEffect(() => {
    let timer
    const poll = () =>
      api('/status')
        .then((s) => {
          setStatus(s)
          if (!s.ready) timer = setTimeout(poll, 3000)
        })
        .catch(() => {
          setStatus({ error: true })
          timer = setTimeout(poll, 3000)
        })
    poll()
    return () => clearTimeout(timer)
  }, [])

  // Une fois installé : reprend la session en cours (cookie), s'il y en a une.
  useEffect(() => {
    if (status?.ready) api('/auth/me').then(setUser).catch(() => setUser(null))
  }, [status?.ready])

  async function logout() {
    await api('/auth/logout', { method: 'POST' })
    setUser(null)
  }

  let content
  if (!status) content = null
  else if (status.error) content = <p className="error">API injoignable, nouvel essai…</p>
  else if (!status.ready) content = <Install steps={status.steps} />
  else if (user === undefined) content = null
  else if (!user) content = <Login onLogin={setUser} />
  else content = <p>Connecté en tant que {user.username} ({user.role === 'admin' ? 'administrateur' : 'utilisateur'}).</p>

  return (
    <>
      <header>
        <h1>PolyCloud</h1>
        {status?.version && <span className="muted">v{status.version}</span>}
        {user && (
          <span className="user">
            {user.username}
            <button className="link" onClick={logout}>Se déconnecter</button>
          </span>
        )}
      </header>
      <main>{content}</main>
    </>
  )
}
