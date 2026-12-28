import { createRouter, createWebHistory } from 'vue-router'
import { useAuth } from './auth'
import CallbackView from './views/CallbackView.vue'
import InvoiceView from './views/InvoiceView.vue'
import SearchView from './views/SearchView.vue'
import UploadView from './views/UploadView.vue'

export const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', name: 'search', component: SearchView },
    { path: '/upload', name: 'upload', component: UploadView },
    { path: '/invoices/:id', name: 'invoice', component: InvoiceView, props: true },
    { path: '/callback', name: 'callback', component: CallbackView, meta: { public: true } },
    { path: '/:rest(.*)', redirect: '/' },
  ],
})

router.beforeEach(async (to) => {
  const auth = useAuth()
  if (to.meta.public || auth.loggedIn) return true
  try {
    await auth.logIn(to.fullPath)
    return false // the browser is leaving for Keycloak
  } catch {
    return { name: 'callback', query: { error: 'unreachable' } }
  }
})
