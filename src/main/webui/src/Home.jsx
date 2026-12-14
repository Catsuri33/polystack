import { useState } from 'react'
import Account from './Account.jsx'
import AdminUsers from './AdminUsers.jsx'
import Vms from './Vms.jsx'

// Pages disponibles selon le rôle.
const PAGES = {
  admin: [{ id: 'users', label: 'Utilisateurs', render: () => <AdminUsers /> }],
  user: [
    { id: 'vms', label: 'Machines virtuelles', render: (user) => <Vms user={user} /> },
    { id: 'account', label: 'Mon compte', render: (user) => <Account user={user} /> },
  ],
}

export default function Home({ user }) {
  const pages = PAGES[user.role] ?? []
  const [current, setCurrent] = useState(pages[0]?.id)
  const page = pages.find((p) => p.id === current)

  return (
    <>
      <nav>
        {pages.map((p) => (
          <button key={p.id} className={p.id === current ? 'tab active' : 'tab'} onClick={() => setCurrent(p.id)}>
            {p.label}
          </button>
        ))}
      </nav>
      {page?.render(user)}
    </>
  )
}
