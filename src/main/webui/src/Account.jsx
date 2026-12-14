import { useEffect, useState } from 'react'
import { api } from './api.js'
import { QUOTA_FIELDS, usage } from './quota.js'

// Espace de l'utilisateur : son quota et son fichier de connexion kubectl.
export default function Account({ user }) {
  const [quota, setQuota] = useState(null)
  const [error, setError] = useState(null)

  useEffect(() => {
    api('/me/quota').then(setQuota).catch((e) => setError(e.message))
  }, [])

  return (
    <div className="stack">
      <section className="card">
        <h2>Mon quota</h2>
        {error && <p className="error">{error}</p>}
        {quota && (
          <>
            <p className="muted">Espace : {quota.namespace}</p>
            <table>
              <tbody>
                {QUOTA_FIELDS.map((f) => (
                  <tr key={f.field}>
                    <th>{f.label}</th>
                    <td>{usage(quota.quota, quota.used, f)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </>
        )}
      </section>
      <section className="card">
        <h2>Accès kubectl</h2>
        <p>
          Ce fichier vous connecte au cluster en tant que <code>polycloud:{user.username}</code>, avec exactement les
          mêmes droits que dans la console. Il est valable 30 jours ; téléchargez-en un nouveau ensuite.
        </p>
        <a className="button" href="/api/me/kubeconfig" download>
          Télécharger mon kubeconfig
        </a>
        <pre>KUBECONFIG=polycloud-{user.username}.kubeconfig kubectl get vm</pre>
      </section>
    </div>
  )
}
