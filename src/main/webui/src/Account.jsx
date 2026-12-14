import { useEffect, useState } from 'react'
import { api } from './api.js'
import { QUOTA_FIELDS, usage } from './quota.js'

// The user's space: their quota and their kubectl connection file.
export default function Account({ user }) {
  const [quota, setQuota] = useState(null)
  const [error, setError] = useState(null)

  useEffect(() => {
    api('/me/quota').then(setQuota).catch((e) => setError(e.message))
  }, [])

  return (
    <div className="stack">
      <section className="card">
        <h2>My quota</h2>
        {error && <p className="error">{error}</p>}
        {quota && (
          <>
            <p className="muted">Namespace: {quota.namespace}</p>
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
        <h2>kubectl access</h2>
        <p>
          This file connects you to the cluster as <code>polystack:{user.username}</code>, with exactly the same
          permissions as in the console. It is valid for 30 days; download a new one afterwards.
        </p>
        <a className="button" href="/api/me/kubeconfig" download>
          Download my kubeconfig
        </a>
        <pre>KUBECONFIG=polystack-{user.username}.kubeconfig kubectl get vm</pre>
      </section>
    </div>
  )
}
