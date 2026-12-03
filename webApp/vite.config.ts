import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

export default defineConfig({
  root: '.',
  plugins: [react()],
  build: {
    outDir: 'dist',
    emptyOutDir: true,
  },
  // 8080 is the Ktor server (SERVER_PORT in sharedLogic), so the web dev server uses 5173.
  // Calls to /api/... go to the server, so the browser sees one origin and no CORS is needed.
  server: {
    port: 5173,
    strictPort: true,
    // IPv4 loopback, not "localhost": on Windows that resolves to ::1 only, and `adb reverse`
    // (how emulators and USB phones reach this machine) connects to 127.0.0.1. Desktop browsers
    // fall back to 127.0.0.1 for "localhost", so http://localhost:5173 still works here.
    host: '127.0.0.1',
    proxy: {
      '/api': {
        target: 'http://localhost:8080',
        rewrite: (path) => path.replace(/^\/api/, ''),
      },
    },
  },
});
