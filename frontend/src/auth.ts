import { InMemoryWebStorage, UserManager, WebStorageStateStore, type User } from 'oidc-client-ts'
import { defineStore } from 'pinia'
import { computed, shallowRef } from 'vue'

let manager: UserManager

/** Tokens stay in memory, so a script cannot find them in storage. A reload goes through Keycloak's own session. */
export async function setUpAuth(): Promise<void> {
  const response = await fetch('/config.json')
  if (!response.ok) throw new Error('config.json is missing')
  const config: { authority: string } = await response.json()
  manager = new UserManager({
    authority: config.authority,
    client_id: 'invoice-web',
    redirect_uri: `${location.origin}/callback`,
    post_logout_redirect_uri: `${location.origin}/`,
    scope: 'openid profile',
    automaticSilentRenew: true, // with the refresh token, no hidden iframe
    userStore: new WebStorageStateStore({ store: new InMemoryWebStorage() }),
    // Only the PKCE verifier and state; they must survive the redirect.
    stateStore: new WebStorageStateStore({ store: sessionStorage }),
  })
  const auth = useAuth()
  manager.events.addUserLoaded((user) => {
    auth.user = user
  })
  manager.events.addUserUnloaded(() => {
    auth.user = null
  })
}

export const useAuth = defineStore('auth', () => {
  const user = shallowRef<User | null>(null)
  const loggedIn = computed(() => user.value !== null && !user.value.expired)
  const name = computed(() => user.value?.profile.preferred_username ?? '')
  const roles = computed(() => (user.value ? rolesOf(user.value.access_token) : []))
  /** Only hides buttons. The backend decides. */
  const canUpload = computed(() => roles.value.some((r) => r === 'finance-clerk' || r === 'finance-reviewer'))

  let redirecting = false
  async function logIn(returnTo: string) {
    if (redirecting) return
    redirecting = true
    try {
      await manager.signinRedirect({ state: returnTo })
    } catch (error) {
      redirecting = false
      throw error
    }
  }

  /** Returns the page the user wanted before the login. */
  async function finishLogIn(): Promise<string> {
    user.value = await manager.signinRedirectCallback()
    const target = user.value.state
    return typeof target === 'string' && /^\/(?!\/)/.test(target) ? target : '/'
  }

  const logOut = () => manager.signoutRedirect()

  return { user, loggedIn, name, canUpload, logIn, finishLogIn, logOut }
})

export function rolesOf(accessToken: string): string[] {
  try {
    const payload = accessToken.split('.')[1]!.replace(/-/g, '+').replace(/_/g, '/')
    const roles = JSON.parse(atob(payload)).realm_access?.roles
    return Array.isArray(roles) ? roles : []
  } catch {
    return []
  }
}
