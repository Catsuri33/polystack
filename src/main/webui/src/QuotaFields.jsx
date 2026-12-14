import { QUOTA_FIELDS } from './quota.js'

// Champs de saisie d'un quota.
export default function QuotaFields({ quota, onChange }) {
  return (
    <div className="quota-fields">
      {QUOTA_FIELDS.map((f) => (
        <label key={f.field}>
          {f.label}
          <input
            type={f.type}
            min={f.type === 'number' ? 0 : undefined}
            placeholder={f.hint}
            value={quota[f.field]}
            onChange={(e) =>
              onChange({ ...quota, [f.field]: f.type === 'number' ? Number(e.target.value) : e.target.value })
            }
            required
          />
        </label>
      ))}
    </div>
  )
}
