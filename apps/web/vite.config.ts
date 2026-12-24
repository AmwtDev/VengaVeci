import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

const bff = 'http://127.0.0.1:5174';

export default defineConfig({
  plugins: [react()],
  server: {
    host: 'localhost',
    port: 5173,
    strictPort: true,
    proxy: {
      '/auth': { target: bff, changeOrigin: false },
      '/api': { target: bff, changeOrigin: false },
    },
  },
});
