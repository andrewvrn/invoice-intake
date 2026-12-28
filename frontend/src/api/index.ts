import { useAuth } from '../auth'
import { router } from '../router'
import { Configuration, InvoicesApi, ResponseError } from './generated'

export * from './generated'

export const api = new InvoicesApi(
  new Configuration({
    basePath: '/api',
    accessToken: () => useAuth().user?.access_token ?? '',
    middleware: [
      {
        async post({ response }) {
          if (response.status === 401) await useAuth().logIn(router.currentRoute.value.fullPath)
        },
      },
    ],
  }),
)

/** The server explains errors as Problem Details; use its words when there are any. */
export async function explain(error: unknown): Promise<string> {
  if (error instanceof ResponseError) {
    const problem = await error.response.json().catch(() => null)
    return problem?.detail ?? `The server answered ${error.response.status}`
  }
  return 'The server cannot be reached'
}
