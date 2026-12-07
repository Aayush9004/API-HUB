import { useState } from 'react'
import { api, number, type KeyInfo, type Subscription, type SubscriptionDetails, type Usage } from './api'
import { ErrorMessage, Load, UsageTable, useAction, useData } from './components'

export function Consumer({ catalog }: { catalog: () => void }) {
  const [selected, select] = useState<number>()
  const subscriptions = useData<Subscription[]>('/consumer/subscriptions')
  if (selected !== undefined) return <ManageSubscription key={selected} id={selected} back={() => select(undefined)} />
  return <><div className="section-head"><h1>My subscriptions</h1><button className="secondary" onClick={catalog}>Browse APIs</button></div>
    <Load state={subscriptions}>{items => items.length === 0 ? <p className="empty">Choose a plan in the catalog to get started.</p>
      : <div className="cards">{items.map(item => <button className="card listing-card" key={item.id} onClick={() => select(item.id)}>
        <span className="badge">{item.plan}</span><strong>{item.name}</strong>
        <span>{number.format(item.monthly_quota)} requests / month</span><span className="card-link">Manage subscription →</span>
      </button>)}</div>}</Load>
  </>
}

function ManageSubscription({ id, back }: { id: number; back: () => void }) {
  const [revision, setRevision] = useState(0)
  const [revealedKey, reveal] = useState('')
  const [copyStatus, setCopyStatus] = useState('')
  const path = '/consumer/subscriptions/' + id
  const details = useData<SubscriptionDetails>(path, revision)
  const keys = useData<KeyInfo[]>(path + '/keys', revision)
  const usage = useData<Usage[]>(path + '/usage', revision)
  const action = useAction()
  function refresh() { setRevision(value => value + 1) }

  return <><button className="subtle" onClick={back}>← My subscriptions</button>
    <Load state={details}>{data => {
      const gateway = window.location.origin + data.gateway_path
      return <>
        <div className="section-head"><h1>{data.name}</h1><span className="badge">{data.plan}</span></div>
        <div className="cards">
          <div className="card metric"><span>Remaining this UTC month</span>
            <strong>{data.remaining_quota === null ? 'Unavailable' : number.format(data.remaining_quota)}</strong></div>
          <div className="card metric"><span>Monthly quota</span><strong>{number.format(data.monthly_quota)}</strong></div>
          <div className="card metric"><span>Requests / minute</span><strong>{number.format(data.per_minute)}</strong></div>
        </div>
        <section className="panel"><h2>Gateway</h2><p><code>{gateway}</code></p>
          {data.endpoints.map(endpoint => <pre key={endpoint.method + endpoint.path}>{'curl -X ' + endpoint.method +
            ' "' + gateway + endpoint.path + (data.slug === 'weather' && endpoint.path === '/current' ? '?city=Mumbai' : '') +
            '" -H "X-API-Key: <your-api-key>"'}</pre>)}
        </section>
      </>
    }}</Load>
    <section className="panel"><div className="section-head"><h2>API keys</h2>
      <button disabled={action.pending} onClick={() => action.run(async () => {
        const issued = await api<{ key: string }>(path + '/keys', 'POST')
        reveal(issued.key); setCopyStatus(''); refresh()
      })}>Generate key</button></div>
      <ErrorMessage text={action.error} />
      {revealedKey && <div className="demo key-reveal">
        <div><h3>Copy your new key</h3><p>APIHub shows the full key once. Store it somewhere private.</p>
          <pre>{revealedKey}</pre><span role="status">{copyStatus}</span></div>
        <div className="actions">
          <button className="secondary" onClick={() => navigator.clipboard.writeText(revealedKey)
            .then(() => setCopyStatus('Copied')).catch(() => setCopyStatus('Select and copy the key manually.'))}>Copy key</button>
          <button className="subtle" onClick={() => reveal('')}>Hide key</button></div>
      </div>}
      <Load state={keys}>{items => items.length === 0 ? <p className="empty">Generate a key to call this API.</p>
        : <div className="table-wrap"><table><thead><tr><th>Prefix</th><th>Created</th><th>Status</th><th>Action</th></tr></thead>
          <tbody>{items.map(key => <tr key={key.id}><td><code>{key.display_prefix}…</code></td>
            <td>{new Date(key.created_at).toLocaleString()}</td><td>{key.revoked_at ? 'Revoked' : 'Active'}</td>
            <td>{!key.revoked_at && <button className="secondary" disabled={action.pending} onClick={() => action.run(async () => {
              await api(path + '/keys/' + key.id, 'DELETE')
              if (revealedKey.startsWith(key.display_prefix)) reveal('')
              refresh()
            })}>Revoke</button>}</td></tr>)}</tbody></table></div>}</Load>
    </section>
    <section className="panel"><div className="section-head"><h2>Recent gateway usage</h2>
      <button className="secondary" onClick={refresh}>Refresh</button></div>
      <Load state={usage}>{events => <UsageTable events={events} />}</Load>
    </section>
  </>
}
