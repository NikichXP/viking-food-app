import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

export default defineConfig({
  plugins: [react()],
  server: {
    host: true, // reachable from the phone on the LAN; /api is proxied, so the phone never talks to :8090 itself
    proxy: { '/api': 'http://localhost:8090' },
  },
})
