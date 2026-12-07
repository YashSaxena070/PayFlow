import { defineConfig, loadEnv } from 'vite';
import react from '@vitejs/plugin-react';
import path from 'path';

// The repository-level .env is shared with the backend; only VITE_* variables ever reach the browser bundle.
export default defineConfig(({ mode }) => {
  const envDir = path.resolve(__dirname, '..');
  const env = loadEnv(mode, envDir, '');
  const proxyTarget = env.FLUXPAY_DEV_API_PROXY || 'http://localhost:8080';
  // The API, its OpenAPI document and the interactive reference are all served by the backend.
  const proxy = Object.fromEntries(
    ['/api', '/docs', '/v3/api-docs', '/swagger-ui'].map((prefix) => [prefix, { target: proxyTarget, changeOrigin: true }]),
  );

  return {
    plugins: [react()],
    envDir,
    server: {
      port: 5173,
      proxy,
    },
    preview: {
      port: 4173,
      proxy,
    },
    build: {
      target: 'es2020',
      sourcemap: false,
      rollupOptions: {
        output: {
          manualChunks: {
            react: ['react', 'react-dom', 'react-router-dom'],
            motion: ['framer-motion'],
            query: ['@tanstack/react-query'],
          },
        },
      },
    },
  };
});
