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
  server: { port: 5173, strictPort: true },
});
