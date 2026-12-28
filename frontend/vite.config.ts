import vue from '@vitejs/plugin-vue'
import { defineConfig } from 'vite'

export default defineConfig({
  plugins: [vue()],
  server: {
    port: 5173,
    strictPort: true, // Keycloak only accepts this address
    proxy: { '/api': 'http://localhost:8080' },
  },
})
