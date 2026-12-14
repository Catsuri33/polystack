import { useCallback, useEffect, useState } from 'react'
import { api } from './api.js'
import { DEFAULT_QUOTA, QUOTA_FIELDS, usage } from './quota.js'
import QuotaFields from './QuotaFields.jsx'

// Administration : comptes utilisateurs et quotas.
export default function AdminUsers() {
  const [users, setUsers] = useState([])
  const [error, setError] = useState(null)
  const [editing, setEditing] = useState(null) // null : création ; sinon nom de l'utilisateur
  const [form, setForm] = useState({ username: '', password: '', quota: DEFAULT_QUOTA })
  const [busy, setBusy] = useState(false)

  const load = useCallback(() => api('/admin/users').then(setUsers).catch((e) => setError(e.message)), [])
  useEffect(() => {
    load()
  }, [load])

  function reset() {
    setEditing(null)
    setForm({ username: '', password: '', quota: DEFAULT_QUOTA })
  }

  async function submit(e) {
    e.preventDefault()
    setBusy(true)
    setError(null)
    try {
      if (editing) await api(`/admin/users/${editing}/quota`, { method: 'PUT', body: form.quota })
      else await api('/admin/users', { method: 'POST', body: form })
      reset()
      await load()
    } catch (err) {
      setError(err.message)
    } finally {
      setBusy(false)
    }
  }

  async function remove(username) {
    if (!confirm(`Supprimer ${username} et tout son espace (VM, volumes…) ?`)) return
    setError(null)
    try {
      await api(`/admin/users/${username}`, { method: 'DELETE' })
      if (editing === username) reset()
      await load()
    } catch (err) {
      setError(err.message)
    }
  }

  return (
    <div className="stack">
      <section className="card">
        <h2>Utilisateurs</h2>
        {users.length === 0 ? (
          <p className="muted">Aucun utilisateur pour l'instant.</p>
        ) : (
          <table>
            <thead>
              <tr>
                <th>Utilisateur</th>
                {QUOTA_FIELDS.map((f) => (
                  <th key={f.field}>{f.label}</th>
                ))}
                <th></th>
              </tr>
            </thead>
            <tbody>
              {users.map((u) => (
                <tr key={u.username}>
                  <td>
                    {u.username}
                    <div className="muted">{u.namespace}</div>
                  </td>
                  {QUOTA_FIELDS.map((f) => (
                    <td key={f.field}>{usage(u.quota, u.used, f)}</td>
                  ))}
                  <td className="actions">
                    <button
                      className="secondary"
                      onClick={() => {
                        setEditing(u.username)
                        setForm({ username: u.username, password: '', quota: u.quota ?? DEFAULT_QUOTA })
                      }}
                    >
                      Quota
                    </button>
                    <button className="danger" onClick={() => remove(u.username)}>
                      Supprimer
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </section>

      <form className="card form" onSubmit={submit}>
        <h2>{editing ? `Quota de ${editing}` : 'Nouvel utilisateur'}</h2>
        {!editing && (
          <div className="row">
            <label>
              Identifiant
              <input
                value={form.username}
                onChange={(e) => setForm({ ...form, username: e.target.value })}
                pattern="[a-z]([a-z0-9-]{0,28}[a-z0-9])?"
                title="Lettres minuscules, chiffres et tirets"
                required
              />
            </label>
            <label>
              Mot de passe
              <input
                type="password"
                minLength={8}
                value={form.password}
                onChange={(e) => setForm({ ...form, password: e.target.value })}
                autoComplete="new-password"
                required
              />
            </label>
          </div>
        )}
        <QuotaFields quota={form.quota} onChange={(quota) => setForm({ ...form, quota })} />
        {error && <p className="error">{error}</p>}
        <div className="row">
          <button disabled={busy}>{editing ? 'Enregistrer le quota' : 'Créer'}</button>
          {editing && (
            <button type="button" className="secondary" onClick={reset}>
              Annuler
            </button>
          )}
        </div>
      </form>
    </div>
  )
}
