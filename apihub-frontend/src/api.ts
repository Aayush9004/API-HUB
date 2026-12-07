export type Role = 'PROVIDER' | 'CONSUMER' | 'ADMIN'
export type Profile = { email: string; role: Role }
export type Listing = { id: number; slug: string; name: string; description: string }
export type OwnedListing = Listing & { published: boolean; subscribers: number; requests: number }
export type Endpoint = {
  id: number; method: string; path: string; parameters: string;
  sample_request: string; sample_response: string
}
export type Plan = { id: number; name: string; monthly_quota: number; per_minute: number; price_paise: number }
export type Details = {
  listing: Listing & { documentation: string; origin?: string; published?: boolean };
  endpoints: Endpoint[]; plans: Plan[]
}
export type Usage = { status: number; occurred_at: string; upstream_ms: number; method: string; path: string }
export type Subscription = {
  id: number; name: string; slug: string; plan: string; monthly_quota: number; per_minute: number;
  payment: string; requests: number
}
export type SubscriptionDetails = Subscription & {
  remaining_quota: number | null; gateway_path: string; endpoints: Pick<Endpoint, 'method' | 'path'>[]
}
export type KeyInfo = { id: number; display_prefix: string; created_at: string; revoked_at: string | null }

export class ApiError extends Error {
  constructor(public status: number, message: string) { super(message) }
}

export async function api<T = void>(path: string, method = 'GET', body?: unknown): Promise<T> {
  const headers = new Headers()
  if (method !== 'GET') {
    const csrf = await api<{ token: string }>('/auth/csrf')
    headers.set('X-CSRF-TOKEN', csrf.token)
  }
  if (body !== undefined) headers.set('Content-Type', 'application/json')
  const response = await fetch('/api' + path, {
    method, headers, credentials: 'same-origin', cache: 'no-store',
    body: body === undefined ? undefined : JSON.stringify(body)
  })
  const content = response.headers.get('content-type')?.includes('application/json')
    ? await response.json() : undefined
  if (!response.ok) {
    const reason = content?.error
    throw new ApiError(response.status, Array.isArray(reason) ? reason.join('. ')
      : reason || 'Request failed (' + response.status + ')')
  }
  return content as T
}

export const number = new Intl.NumberFormat('en-IN')
export const money = new Intl.NumberFormat('en-IN', {
  style: 'currency', currency: 'INR', maximumFractionDigits: 2, minimumFractionDigits: 0
})

