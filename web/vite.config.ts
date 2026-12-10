import { defineConfig, loadEnv } from 'vite';
import preact from '@preact/preset-vite';
import { fileURLToPath } from 'node:url';

const here = (path: string) => fileURLToPath(new URL(path, import.meta.url));

// `pnpm dev` passes /v1 and /web on to a relay: RELAY_URL in web/.env, or a relay on this machine
// (cd relay && WEB_PASSWORD=… uvicorn geenregen_relay.main:app --port 8080).
export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, here('.'), '');
  const relay = env.RELAY_URL || 'http://localhost:8080';
  return {
    plugins: [preact()],
    worker: { format: 'es' },
    resolve: {
      alias: {
        // The shared Kotlin (android/core/domain through web/bridge), built by `pnpm bridge`.
        bridge: here('./bridge/build/dist/js/productionLibrary/bridge.mjs'),
      },
    },
    server: {
      proxy: {
        '/v1': { target: relay, changeOrigin: true },
        '/web': { target: relay, changeOrigin: true },
      },
    },
    // MapLibre alone is about 1 MB.
    build: { target: 'es2023', chunkSizeWarningLimit: 1500 },
  };
});
