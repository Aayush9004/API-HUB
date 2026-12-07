import { useState } from 'react'
import { api, number, type Details, type OwnedListing, type Usage } from './api'
import { EndpointDocs, ErrorMessage, Form, Load, Plans, UsageTable, useAction, useData } from './components'

export function Provider() {
  const [selected, select] = useState<number | 'new'>()
  const [revision, setRevision] = useState(0)
  const state = useData<OwnedListing[]>('/provider/listings', revision)
  const demo = useData<{ enabled: boolean }>('/provider/weather-demo')
  const action = useAction()
  function refresh() { setRevision(value => value + 1) }
  function back() { select(undefined); refresh() }

  if (selected === 'new') return <>
    <button className="subtle" onClick={back}>← My APIs</button>
    <h1>Create a listing</h1>
    <section className="panel"><ListingForm onSave={async fields => {
      const created = await api<{ id: number }>('/provider/listings', 'POST', fields)
      select(created.id)
    }} /></section>
  </>
  if (selected !== undefined) return <ManageListing id={selected} back={back} />
  return <>
    <div className="section-head"><h1>My APIs</h1><button onClick={() => select('new')}>Create listing</button></div>
    <p className="muted">Manage your API listings, plans, and gateway usage.</p>
    <ErrorMessage text={action.error} />
    <Load state={state}>{listings => <>
      {demo.data?.enabled && !listings.some(listing => listing.slug === 'weather') && <div className="demo">
        <div><h3>Weather demo</h3><p>Start with a draft containing the current weather endpoint and three plans.</p></div>
        <button className="secondary" disabled={action.pending} onClick={() => action.run(async () => {
          const listing = await api<{ id: number }>('/provider/weather-demo', 'POST')
          select(listing.id)
        })}>Create Weather draft</button>
      </div>}
      {listings.length === 0 && <p className="empty">You have no listings yet.</p>}
      <div className="cards">{listings.map(listing => <button key={listing.id} className="card listing-card"
        onClick={() => select(listing.id)}>
        <span className="badge">{listing.published ? 'Published' : 'Draft'}</span>
        <strong>{listing.name}</strong><p>{listing.description}</p>
        <span>{number.format(listing.subscribers)} subscribers · {number.format(listing.requests)} requests</span>
      </button>)}</div>
    </>}</Load>
  </>
}

function ListingForm({ listing, onSave }: {
  listing?: Details['listing']; onSave: (fields: Record<string, FormDataEntryValue>) => Promise<void>
}) {
  const action = useAction()
  return <Form submit={fields => action.run(() => onSave(Object.fromEntries(fields)))}>
    <div className="fields">
      <label>Name<input name="name" required maxLength={120} defaultValue={listing?.name} /></label>
      <label>Slug<input name="slug" required pattern="[a-z0-9]+(?:-[a-z0-9]+)*" maxLength={80}
        defaultValue={listing?.slug} placeholder="my-api" /></label>
    </div>
    <label>Upstream origin<input name="origin" type="url" required maxLength={512} defaultValue={listing?.origin}
      placeholder="https://api.example.com" /></label>
    <label>Description<textarea name="description" required maxLength={2000} defaultValue={listing?.description} /></label>
    <label>Documentation<textarea name="documentation" maxLength={12000} defaultValue={listing?.documentation} /></label>
    <ErrorMessage text={action.error} /><button disabled={action.pending}>{listing ? 'Save listing' : 'Create draft'}</button>
  </Form>
}

function ManageListing({ id, back }: { id: number; back: () => void }) {
  const [revision, setRevision] = useState(0)
  const [section, setSection] = useState<'overview' | 'edit' | 'endpoint' | 'plan'>('overview')
  const path = '/provider/listings/' + id
  const details = useData<Details>(path, revision)
  const usage = useData<Usage[]>(path + '/usage', revision)
  const action = useAction()

  function refresh() { setRevision(value => value + 1) }
  async function submit(suffix: string, method: string, body: unknown) {
    await api(path + suffix, method, body)
    setSection('overview')
    refresh()
  }

  return <>
    <button className="subtle" onClick={back}>← My APIs</button>
    <Load state={details}>{data => <>
      <div className="section-head"><h1>{data.listing.name}</h1><span className="badge">{data.listing.published ? 'Published' : 'Draft'}</span></div>
      <p>{data.listing.description}</p>
      <div className="actions">
        <button disabled={action.pending} onClick={() => action.run(() => submit('/publication', 'PATCH',
          { published: !data.listing.published }))}>{data.listing.published ? 'Unpublish' : 'Publish API'}</button>
        <button className="secondary" onClick={() => setSection('edit')}>Edit listing</button>
        <button className="secondary" onClick={() => setSection('endpoint')}>Add endpoint</button>
        <button className="secondary" onClick={() => setSection('plan')}>Add plan</button>
      </div>
      <ErrorMessage text={action.error} />
      {section !== 'overview' && <section className="panel">
        <div className="section-head"><h2>{section === 'edit' ? 'Edit listing' : section === 'endpoint' ? 'Register endpoint' : 'Create plan'}</h2>
          <button className="subtle" onClick={() => setSection('overview')}>Close</button></div>
        {section === 'edit' && <ListingForm listing={data.listing} onSave={fields => submit('', 'PUT', fields)} />}
        {section === 'endpoint' && <Form submit={fields => action.run(() => submit('/endpoints', 'POST', Object.fromEntries(fields)))}>
          <div className="fields"><label>Method<select name="method">{['GET', 'HEAD', 'POST', 'PUT', 'PATCH', 'DELETE', 'OPTIONS']
            .map(method => <option key={method}>{method}</option>)}</select></label>
            <label>Literal path<input name="path" required placeholder="/current" maxLength={255} /></label></div>
          <label>Parameters<textarea name="parameters" maxLength={12000} /></label>
          <label>Sample request<textarea name="sampleRequest" maxLength={12000} /></label>
          <label>Sample response<textarea name="sampleResponse" maxLength={12000} /></label>
          <button disabled={action.pending}>Register endpoint</button>
        </Form>}
        {section === 'plan' && <Form submit={fields => action.run(() => submit('/plans', 'POST', {
          name: fields.get('name'), monthlyQuota: Number(fields.get('monthlyQuota')),
          perMinute: Number(fields.get('perMinute')), pricePaise: Number(fields.get('pricePaise'))
        }))}>
          <label>Plan name<input name="name" required maxLength={80} /></label>
          <div className="fields">
            <label>Monthly quota<input name="monthlyQuota" type="number" required min={1} max={2147483647} /></label>
            <label>Requests per minute<input name="perMinute" type="number" required min={1} max={2147483647} /></label>
            <label>Monthly price in paise<input name="pricePaise" type="number" min={0} max={2147483647} defaultValue={0} /></label>
          </div><button disabled={action.pending}>Create plan</button>
        </Form>}
      </section>}
      <section className="panel"><h2>Documentation</h2><EndpointDocs details={data} /></section>
      <h2>Plans</h2><Plans plans={data.plans} />
      <section className="panel"><div className="section-head"><h2>Recent gateway usage</h2>
        <button className="secondary" onClick={refresh}>Refresh</button></div>
        <Load state={usage}>{events => <UsageTable events={events} />}</Load>
      </section>
    </>}</Load>
  </>
}
