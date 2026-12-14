import { useEffect, useState } from 'react'
import { api } from './api.js'
import Install from './Install.jsx'
import Login from './Login.jsx'

export default function App() {
  const [status, setStatus] = useState(null)
  const [user, setUser] = useState(null)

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

  let content
  if (!status) content = null
  else if (status.error) content = <p className="error">API injoignable, nouvel essai…</p>
  else if (!status.ready) content = <Install steps={status.steps} />
  else if (!user) content = <Login onLogin={setUser} />
  else content = <p>Connecté en tant que {user.username}.</p>

  return (
    <>
      <header>
        <h1>PolyCloud</h1>
        {status?.version && <span className="muted">v{status.version}</span>}
      </header>
      <main>{content}</main>
    </>
  )
}
