// Avancement de l'installation, tant que le Bootstrap n'a pas fini.
const ICONS = { PENDING: '○', RUNNING: '◌', DONE: '✓', FAILED: '✗' }

export default function Install({ steps }) {
  return (
    <div className="card install">
      <h2>Installation en cours…</h2>
      <p className="muted">PolyCloud installe ses composants. Cette page se met à jour toute seule.</p>
      <ul>
        {steps.map((s) => (
          <li key={s.id} className={`step ${s.phase.toLowerCase()}`}>
            <span className="icon">{ICONS[s.phase]}</span>
            {s.label}
            {s.phase === 'FAILED' && <div className="error">{s.message} — nouvel essai automatique.</div>}
          </li>
        ))}
      </ul>
    </div>
  )
}
