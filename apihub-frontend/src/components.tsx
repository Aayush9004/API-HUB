import { useEffect, useState, type FormEvent, type ReactNode } from 'react'
import { api, money, number, type Details, type Plan, type Usage } from './api'

export function useData<T>(path: string, revision = 0): { data?: T; error?: string } {
  const [state, setState] = useState<{ path: string; data?: T; error?: string }>()
  useEffect(() => {
    let current = true
    api<T>(path).then(data => { if (current) setState({ path, data }) })
      .catch(error => { if (current) setState({ path, error: error.message }) })
    return () => { current = false }
  }, [path, revision])
  return state?.path === path ? state : {}
}

export function useAction() {
  const [error, setError] = useState('')
  const [pending, setPending] = useState(false)
  async function run(work: () => Promise<void>) {
    setError('')
    setPending(true)
    try { await work() } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Request failed')
    } finally { setPending(false) }
  }
  return { run, error, pending }
}

export function ErrorMessage({ text }: { text?: string }) {
  return text ? <p className="error" role="alert">{text}</p> : null
}

export function Load<T>({ state, children }: {
  state: { data?: T; error?: string }; children: (data: T) => ReactNode
}) {
  if (state.error) return <ErrorMessage text={state.error} />
  return state.data === undefined ? <p role="status">Loading…</p> : <>{children(state.data)}</>
}

export function Form({ submit, children }: { submit: (fields: FormData) => void; children: ReactNode }) {
  function handle(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    submit(new FormData(event.currentTarget))
  }
  return <form onSubmit={handle}>{children}</form>
}

export function EndpointDocs({ details }: { details: Details }) {
  return <>
    <p className="preserve">{details.listing.documentation}</p>
    <h3>Endpoints</h3>
    {details.endpoints.length === 0 && <p className="muted">No endpoints registered.</p>}
    {details.endpoints.map(endpoint => <details key={endpoint.id}>
      <summary><b className="method">{endpoint.method}</b> <code>{endpoint.path}</code></summary>
      <p className="preserve">{endpoint.parameters || 'No parameters documented.'}</p>
      {endpoint.sample_request && <><h4>Sample request</h4><pre>{endpoint.sample_request}</pre></>}
      {endpoint.sample_response && <><h4>Sample response</h4><pre>{endpoint.sample_response}</pre></>}
    </details>)}
  </>
}

export function Plans({ plans, choose, disabled }: { plans: Plan[]; choose?: (plan: Plan) => void; disabled?: boolean }) {
  return <div className="cards plans">{plans.map(plan => <div className="card" key={plan.id}>
    <h4>{plan.name}</h4><strong className="price">{money.format(plan.price_paise / 100)}</strong> <small>/ month</small>
    <p>{number.format(plan.monthly_quota)} requests / month<br />{number.format(plan.per_minute)} requests / minute</p>
    {choose && <button disabled={disabled} onClick={() => choose(plan)}>Select {plan.name}</button>}
  </div>)}</div>
}

export function UsageTable({ events }: { events: Usage[] }) {
  if (!events.length) return <p className="empty">No gateway requests recorded yet.</p>
  return <div className="table-wrap"><table>
    <thead><tr><th>Endpoint</th><th>Status</th><th>Time</th><th>Upstream</th></tr></thead>
    <tbody>{events.map((event, index) => <tr key={index}>
      <td><code>{event.method} {event.path}</code></td><td>{event.status}</td>
      <td>{new Date(event.occurred_at).toLocaleString()}</td><td>{event.upstream_ms} ms</td>
    </tr>)}</tbody>
  </table></div>
}
