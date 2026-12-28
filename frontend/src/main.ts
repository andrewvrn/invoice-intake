import Aura from '@primeuix/themes/aura'
import { createPinia } from 'pinia'
import 'primeicons/primeicons.css'
import PrimeVue from 'primevue/config'
import ToastService from 'primevue/toastservice'
import { createApp } from 'vue'
import App from './App.vue'
import { setUpAuth } from './auth'
import { router } from './router'
import './style.css'

const nonce = document.querySelector<HTMLMetaElement>('meta[name="csp-nonce"]')?.content
const app = createApp(App)
  .use(createPinia())
  .use(PrimeVue, { theme: { preset: Aura }, csp: { nonce } })
  .use(ToastService)

await setUpAuth()
app.use(router).mount('#app')
