import { useEffect, useState } from 'react'
import { api } from './api.js'
import Home from './Home.jsx'
import Install from './Install.jsx'
import Login from './Login.jsx'

export default function App() {
  const [status, setStatus] = useState(null)
  // undefined: not checked yet; null: no session.
  const [user, setUser] = useState(undefined)

  // Polls the status every 3 s until the installation is finished.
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

  // Once installed: resume the current session (cookie), if there is one.
  useEffect(() => {
    if (status?.ready) api('/auth/me').then(setUser).catch(() => setUser(null))
  }, [status?.ready])

  async function logout() {
    await api('/auth/logout', { method: 'POST' })
    setUser(null)
  }

  let content
  if (!status) content = null
  else if (status.error) content = <p className="error">API unreachable, retrying…</p>
  else if (!status.ready) content = <Install steps={status.steps} />
  else if (user === undefined) content = null
  else if (!user) content = <Login onLogin={setUser} />
  else content = <Home user={user} />

  return (
    <>
      <header>
        <h1>PolyStack</h1>
        {status?.version && <span className="muted">v{status.version}</span>}
        {user && (
          <span className="user">
            {user.username}
            <button className="link" onClick={logout}>Sign out</button>
          </span>
        )}
      </header>
      <main>{content}</main>
    </>
  )
}
