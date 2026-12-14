import { useEffect, useState } from 'react'
import { api } from './api.js'
import Login from './Login.jsx'

export default function App() {
  const [status, setStatus] = useState(null)
  const [user, setUser] = useState(null)

  useEffect(() => {
    api('/status').then(setStatus).catch(() => setStatus({ error: true }))
  }, [])

  return (
    <>
      <header>
        <h1>PolyCloud</h1>
        <span className="muted">
          {status?.error ? 'API injoignable' : status ? `v${status.version}` : '…'}
        </span>
      </header>
      <main>
        {user ? <p>Connecté en tant que {user.username}.</p> : <Login onLogin={setUser} />}
      </main>
    </>
  )
}
