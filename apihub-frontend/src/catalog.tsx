import { useState } from 'react'
import { api, money, type Details, type Listing, type Plan, type Profile } from './api'
import { EndpointDocs, ErrorMessage, Form, Load, Plans, useAction, useData } from './components'

export function Catalog({ profile, signIn, subscriptions }: {
  profile?: Profile; signIn: () => void; subscriptions: () => void
}) {
  const [query, setQuery] = useState('')
  const [slug, setSlug] = useState('')
  const state = useData<Listing[]>('/catalog?q=' + encodeURIComponent(query))
  if (slug) return <CatalogDetail slug={slug} profile={profile} signIn={signIn}
    subscriptions={subscriptions} back={() => setSlug('')} />
  return <>
    <section className="hero">
      <span className="eyebrow">API MARKETPLACE</span>
      <h1>Explore the API catalog</h1>
      <p>Browse published APIs, read the docs, and pick a plan for your integration.</p>
      <Form submit={fields => setQuery(String(fields.get('q') ?? ''))}>
        <div className="search"><input aria-label="Search APIs" name="q" type="search" defaultValue={query}
          placeholder="Search by name or description" maxLength={200} /><button>Search</button></div>
      </Form>
    </section>
    <div className="section-head"><h2>{query ? 'Search results' : 'Published APIs'}</h2></div>
    <Load state={state}>{listings => listings.length ? <div className="cards">
      {listings.map(listing => <button className="card listing-card" key={listing.id} onClick={() => setSlug(listing.slug)}>
        <span className="api-icon" aria-hidden="true">{'{ }'}</span>
        <strong>{listing.name}</strong><p>{listing.description}</p><span className="card-link">View API →</span>
      </button>)}
    </div> : <p className="empty">{query ? 'No APIs match your search.' : 'Published APIs will appear here.'}</p>}</Load>
  </>
}

function CatalogDetail({ slug, profile, signIn, subscriptions, back }: {
  slug: string; profile?: Profile; signIn: () => void; subscriptions: () => void; back: () => void
}) {
  const state = useData<Details>('/catalog/' + encodeURIComponent(slug))
  const [selected, setSelected] = useState<Plan>()
  const action = useAction()
  return <>
    <button className="subtle" onClick={back}>← Catalog</button>
    <Load state={state}>{details => <>
      <h1>{details.listing.name}</h1><p>{details.listing.description}</p>
      <section className="panel"><h2>Documentation</h2><EndpointDocs details={details} /></section>
      <h2>Subscription plans</h2>
      <Plans plans={details.plans} choose={profile?.role === 'CONSUMER' ? setSelected : undefined} disabled={action.pending} />
      {!profile && <p><button onClick={signIn}>Sign in to subscribe</button></p>}
      {selected && <section className="panel">
        <h3>Subscribe to {selected.name}</h3>
        <p>{selected.price_paise ? 'Simulate a monthly payment of ' + money.format(selected.price_paise / 100) + '.' : 'This plan is free.'}</p>
        <ErrorMessage text={action.error} />
        <div className="actions">
          <button disabled={action.pending} onClick={() => action.run(async () => {
            await api('/consumer/subscriptions', 'POST', {
              planId: selected.id, confirmSimulatedPayment: selected.price_paise > 0
            })
            subscriptions()
          })}>{selected.price_paise ? 'Confirm simulated payment' : 'Confirm subscription'}</button>
          <button className="secondary" disabled={action.pending} onClick={() => setSelected(undefined)}>Cancel</button>
        </div>
      </section>}
    </>}</Load>
  </>
}
