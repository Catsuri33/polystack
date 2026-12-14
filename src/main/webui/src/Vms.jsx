import { useEffect, useState } from 'react'
import { api } from './api.js'

const STATUS_CLASS = {
  Running: 'ok',
  Stopped: 'off',
  Provisioning: 'busy',
  Starting: 'busy',
  Stopping: 'busy',
  Terminating: 'busy',
  WaitingForVolumeBinding: 'busy',
}

// Machines virtuelles de l'utilisateur, mises à jour en temps réel (SSE).
export default function Vms({ user }) {
  const [vms, setVms] = useState(null)
  const [live, setLive] = useState(false)
  const [images, setImages] = useState([])
  const [flavors, setFlavors] = useState([])
  const [error, setError] = useState(null)
  const [form, setForm] = useState({ name: '', image: '', flavor: '', sshKey: '' })
  const [busy, setBusy] = useState(false)

  // Flux d'état : le serveur renvoie la liste complète à chaque changement dans Kubernetes.
  useEffect(() => {
    const source = new EventSource('/api/vms/events')
    source.onmessage = (e) => {
      setVms(JSON.parse(e.data))
      setLive(true)
    }
    source.onerror = () => setLive(false) // EventSource se reconnecte tout seul
    return () => source.close()
  }, [])

  useEffect(() => {
    api('/images').then(setImages).catch((e) => setError(e.message))
    api('/flavors').then(setFlavors).catch((e) => setError(e.message))
  }, [])

  const readyImages = images.filter((i) => i.ready)
  const selected = {
    image: form.image || readyImages[0]?.name || '',
    flavor: form.flavor || flavors[0]?.name || '',
  }

  async function create(e) {
    e.preventDefault()
    setBusy(true)
    setError(null)
    try {
      await api('/vms', { method: 'POST', body: { ...form, ...selected } })
      setForm({ ...form, name: '' })
    } catch (err) {
      setError(err.message)
    } finally {
      setBusy(false)
    }
  }

  async function action(vm, verb) {
    if (verb === 'delete' && !confirm(`Supprimer ${vm.name} et son disque ?`)) return
    setError(null)
    try {
      if (verb === 'delete') await api(`/vms/${vm.name}`, { method: 'DELETE' })
      else await api(`/vms/${vm.name}/${verb}`, { method: 'POST' })
    } catch (err) {
      setError(err.message)
    }
  }

  const sshUser = (vm) => images.find((i) => i.name === vm.image)?.sshUser ?? 'user'

  return (
    <div className="stack">
      <section className="card">
        <h2>
          Machines virtuelles <span className={live ? 'live on' : 'live'}>{live ? '● en direct' : '○ reconnexion…'}</span>
        </h2>
        {error && <p className="error">{error}</p>}
        {vms === null ? (
          <p className="muted">Chargement…</p>
        ) : vms.length === 0 ? (
          <p className="muted">Aucune VM. Créez-en une ci-dessous.</p>
        ) : (
          <table>
            <thead>
              <tr>
                <th>Nom</th>
                <th>Image</th>
                <th>Gabarit</th>
                <th>État</th>
                <th>Adresse</th>
                <th>Nœud</th>
                <th></th>
              </tr>
            </thead>
            <tbody>
              {vms.map((vm) => (
                <tr key={vm.name}>
                  <td>{vm.name}</td>
                  <td>{images.find((i) => i.name === vm.image)?.displayName ?? vm.image}</td>
                  <td>{vm.flavor}</td>
                  <td>
                    <span className={`badge ${STATUS_CLASS[vm.status] ?? 'err'}`}>{vm.status}</span>
                    {vm.message && <div className="error small">{vm.message}</div>}
                  </td>
                  <td>{vm.ip ?? '—'}</td>
                  <td>{vm.node ?? '—'}</td>
                  <td className="actions">
                    {vm.status === 'Stopped' ? (
                      <button className="secondary" onClick={() => action(vm, 'start')}>Démarrer</button>
                    ) : (
                      <>
                        <button className="secondary" onClick={() => action(vm, 'stop')}>Arrêter</button>
                        <button className="secondary" onClick={() => action(vm, 'restart')} disabled={!vm.running}>
                          Redémarrer
                        </button>
                      </>
                    )}
                    <button className="danger" onClick={() => action(vm, 'delete')}>Supprimer</button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
        {vms?.some((vm) => vm.running) && (
          <p className="muted small">
            Connexion SSH avec votre kubeconfig (onglet « Mon compte ») :{' '}
            <code>
              virtctl ssh {sshUser(vms.find((vm) => vm.running))}@vm/{vms.find((vm) => vm.running).name} -n pc-
              {user.username}
            </code>
          </p>
        )}
      </section>

      <form className="card form" onSubmit={create}>
        <h2>Nouvelle VM</h2>
        <div className="row">
          <label>
            Nom
            <input
              value={form.name}
              onChange={(e) => setForm({ ...form, name: e.target.value })}
              pattern="[a-z]([a-z0-9-]{0,38}[a-z0-9])?"
              title="Lettres minuscules, chiffres et tirets"
              required
            />
          </label>
          <label>
            Image
            <select value={selected.image} onChange={(e) => setForm({ ...form, image: e.target.value })} required>
              {images.map((i) => (
                <option key={i.name} value={i.name} disabled={!i.ready}>
                  {i.displayName}
                  {i.ready ? '' : ' (import en cours…)'}
                </option>
              ))}
            </select>
          </label>
          <label>
            Gabarit
            <select value={selected.flavor} onChange={(e) => setForm({ ...form, flavor: e.target.value })} required>
              {flavors.map((f) => (
                <option key={f.name} value={f.name}>
                  {f.name} — {f.cpu} vCPU, {f.memory}
                </option>
              ))}
            </select>
          </label>
        </div>
        <label>
          Clé SSH publique
          <textarea
            rows={3}
            value={form.sshKey}
            onChange={(e) => setForm({ ...form, sshKey: e.target.value })}
            placeholder="ssh-ed25519 AAAA… vous@machine"
            required
          />
        </label>
        <div className="row">
          <button disabled={busy || !selected.image}>{busy ? 'Création…' : 'Créer la VM'}</button>
        </div>
      </form>
    </div>
  )
}
