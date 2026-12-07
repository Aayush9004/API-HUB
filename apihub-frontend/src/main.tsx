import React, { useEffect, useState } from 'react'
import { createRoot } from 'react-dom/client'
import { api, ApiError, type Profile } from './api'
import { Catalog } from './catalog'
import { Provider } from './provider'
import { Consumer } from './consumer'
import { Admin } from './admin'
import { ErrorMessage, Form, useAction } from './components'
import './style.css'

type View = 'catalog' | 'dashboard' | 'login' | 'signup'

function App() {
  const [view, setView] = useState<View>('catalog')
  const [profile, setProfile] = useState<Profile>()
  const [startupError, setStartupError] = useState('')
  const action = useAction()

  useEffect(() => {
    let current = true
    api<Profile>('/auth/me').then(user => { if (current) setProfile(user) })
      .catch(error => {
        if (current && (!(error instanceof ApiError) || error.status !== 401)) setStartupError(error.message)
      })
    return () => { current = false }
  }, [])

  const dashboard = profile?.role === 'PROVIDER' ? 'My APIs'
    : profile?.role === 'CONSUMER' ? 'Subscriptions' : 'Administration'

  return <>
    <header className="top"><div className="top-content">
      <button className="brand" onClick={() => setView('catalog')}><span aria-hidden="true">↗</span> APIHub</button>
      <nav aria-label="Main navigation">
        <button className="nav" aria-current={view === 'catalog' ? 'page' : undefined} onClick={() => setView('catalog')}>Catalog</button>
        {profile ? <>
          <button className="nav" aria-current={view === 'dashboard' ? 'page' : undefined} onClick={() => setView('dashboard')}>{dashboard}</button>
          <button className="nav" disabled={action.pending} onClick={() => action.run(async () => {
            await api('/auth/logout', 'POST'); setProfile(undefined); setView('catalog')
          })}>Sign out</button>
        </> : <>
          <button className="nav" onClick={() => setView('login')}>Sign in</button>
          <button onClick={() => setView('signup')}>Create account</button>
        </>}
      </nav>
    </div></header>
    <main>
      <ErrorMessage text={startupError || action.error} />
      {view === 'catalog' && <Catalog profile={profile} signIn={() => setView('login')} subscriptions={() => setView('dashboard')} />}
      {view === 'dashboard' && (profile?.role === 'PROVIDER' ? <Provider />
        : profile?.role === 'CONSUMER' ? <Consumer catalog={() => setView('catalog')} /> : profile && <Admin />)}
      {(view === 'signup' || view === 'login') && <Auth key={view} signup={view === 'signup'}
        toggle={() => setView(view === 'signup' ? 'login' : 'signup')}
        signedIn={user => { setProfile(user); setStartupError(''); setView(user.role === 'CONSUMER' ? 'catalog' : 'dashboard') }} />}
    </main>
  </>
}

function Auth({ signup, toggle, signedIn }: { signup: boolean; toggle: () => void; signedIn: (profile: Profile) => void }) {
  const action = useAction()
  return <section className="panel auth">
    <h1>{signup ? 'Create an account' : 'Sign in'}</h1>
    <Form submit={fields => action.run(async () => {
      const email = fields.get('email')
      const password = fields.get('password')
      if (signup) await api('/auth/signup', 'POST', { email, password, role: fields.get('role') })
      signedIn(await api<Profile>('/auth/login', 'POST', { email, password }))
    })}>
      <label>Email<input name="email" type="email" autoComplete="username" maxLength={254} required /></label>
      <label>Password<input name="password" type="password" autoComplete={signup ? 'new-password' : 'current-password'}
        minLength={signup ? 12 : undefined} maxLength={72} required /></label>
      {signup && <label>Account type<select name="role">
        <option value="CONSUMER">Consumer · Discover and use APIs</option>
        <option value="PROVIDER">Provider · Publish and manage APIs</option>
      </select></label>}
      <ErrorMessage text={action.error} />
      <button disabled={action.pending}>{signup ? 'Create account' : 'Sign in'}</button>
    </Form>
    <button className="subtle" onClick={toggle}>{signup ? 'Already have an account? Sign in' : 'New to APIHub? Create an account'}</button>
  </section>
}

createRoot(document.getElementById('root')!).render(<React.StrictMode><App /></React.StrictMode>)
