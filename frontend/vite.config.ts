import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

export default defineConfig({
  plugins: [react()],
  server: {
    host: true, // reachable from the phone on the LAN; /api is proxied, so the phone never talks to :8090 itself
    // the browser's Host is kept: with the default rewrite the backend sees another origin and answers 403 to POST/PUT
    proxy: { '/api': { target: 'http://localhost:8090', changeOrigin: false } },
  },
})
