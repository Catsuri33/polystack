// Installation progress, until the Bootstrap has finished.
const ICONS = { PENDING: '○', RUNNING: '◌', DONE: '✓', FAILED: '✗' }

export default function Install({ steps }) {
  return (
    <div className="card install">
      <h2>Installing…</h2>
      <p className="muted">PolyStack is installing its components. This page updates by itself.</p>
      <ul>
        {steps.map((s) => (
          <li key={s.id} className={`step ${s.phase.toLowerCase()}`}>
            <span className="icon">{ICONS[s.phase]}</span>
            {s.label}
            {s.phase === 'FAILED' && <div className="error">{s.message} (retrying automatically)</div>}
          </li>
        ))}
      </ul>
    </div>
  )
}
