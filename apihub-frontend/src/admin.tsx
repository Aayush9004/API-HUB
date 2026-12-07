import { useState } from 'react'
import { api, number } from './api'
import { ErrorMessage, Load, useAction, useData } from './components'

type User = { id: number; email: string; role: string; active: boolean }
type Listing = { id: number; slug: string; name: string; provider: string; published: boolean }
type Overview = { health: string; requests: number; by_status: { status: number; requests: number }[] }

export function Admin() {
  const [revision, setRevision] = useState(0)
  const [userAfter, setUserAfter] = useState(0)
  const [listingAfter, setListingAfter] = useState(0)
  const overview = useData<Overview>('/admin/overview', revision)
  const users = useData<User[]>('/admin/users?after=' + userAfter, revision)
  const listings = useData<Listing[]>('/admin/listings?after=' + listingAfter, revision)
  const action = useAction()
  function refresh() { setRevision(value => value + 1) }

  return <>
    <div className="section-head"><h1>Administration</h1><button className="secondary" onClick={refresh}>Refresh</button></div>
    <Load state={overview}>{data => <>
      <div className="cards">
        <div className="card metric"><span>Platform health</span><strong>{data.health}</strong></div>
        <div className="card metric"><span>Recorded requests</span><strong>{number.format(data.requests)}</strong></div>
      </div>
      {data.by_status.length > 0 && <p>{data.by_status.map(item => item.status + ' · ' + number.format(item.requests)).join('   |   ')}</p>}
    </>}</Load>
    <ErrorMessage text={action.error} />
    <section className="panel"><h2>Users</h2>
      <Load state={users}>{rows => <>
        <div className="table-wrap"><table><thead><tr><th>Email</th><th>Role</th><th>Status</th><th>Action</th></tr></thead>
          <tbody>{rows.map(user => <tr key={user.id}><td>{user.email}</td><td>{user.role}</td>
            <td>{user.active ? 'Active' : 'Suspended'}</td><td><button className="secondary" disabled={action.pending}
              onClick={() => action.run(async () => {
                await api('/admin/users/' + user.id, 'PATCH', { active: !user.active }); refresh()
              })}>{user.active ? 'Suspend' : 'Restore'}</button></td></tr>)}</tbody></table></div>
        <Pagination after={userAfter} rows={rows} navigate={setUserAfter} />
      </>}</Load>
    </section>
    <section className="panel"><h2>Listings</h2>
      <Load state={listings}>{rows => <>
        <div className="table-wrap"><table><thead><tr><th>API</th><th>Provider</th><th>Status</th><th>Action</th></tr></thead>
          <tbody>{rows.map(listing => <tr key={listing.id}><td>{listing.name}</td><td>{listing.provider}</td>
            <td>{listing.published ? 'Published' : 'Draft'}</td><td>{listing.published &&
              <button className="secondary" disabled={action.pending} onClick={() => action.run(async () => {
                await api('/admin/listings/' + listing.id + '/publication', 'DELETE'); refresh()
              })}>Unpublish</button>}</td></tr>)}</tbody></table></div>
        <Pagination after={listingAfter} rows={rows} navigate={setListingAfter} />
      </>}</Load>
    </section>
  </>
}

function Pagination({ after, rows, navigate }: { after: number; rows: { id: number }[]; navigate: (cursor: number) => void }) {
  return <div className="actions">
    {after > 0 && <button className="secondary" onClick={() => navigate(0)}>First page</button>}
    {rows.length === 100 && <button className="secondary" onClick={() => navigate(rows[99].id)}>Next page</button>}
  </div>
}
