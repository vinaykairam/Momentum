import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import tailwindcss from '@tailwindcss/vite'
import path from 'path'

export default defineConfig({
  plugins: [react(), tailwindcss()],
  resolve: {
    alias: {
      '@': path.resolve(__dirname, './src'),
    },
  },
  server: {
    proxy: {
      '/api': {
        target: 'http://localhost:8000',
        changeOrigin: true,
      },
      '/health': {
        target: 'http://localhost:8000',
        changeOrigin: true,
      },
      // Keep the browser's Host so Google redirects back to the dev server.
      '/auth': {
        target: 'http://localhost:8000',
      },
      '/nojs': {
        target: 'http://localhost:8000',
        changeOrigin: true,
      },
    },
  },
})
