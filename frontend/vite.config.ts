import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// Dev-server proxies mirror nginx.conf (production): /api -> backend, /copilot -> copilot.
export default defineConfig({
  plugins: [react()],
  server: {
    host: '0.0.0.0',
    port: 5173,
    proxy: {
      '/api': { target: 'http://localhost:8080', changeOrigin: true },
      '/copilot': { target: 'http://localhost:8000', changeOrigin: true },
    },
  },
  preview: { host: '0.0.0.0', port: 5173 },
});
