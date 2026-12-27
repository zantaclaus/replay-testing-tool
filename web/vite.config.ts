import react from '@vitejs/plugin-react';
import type { ProxyOptions } from 'vite';
import { defineConfig } from 'vitest/config';
import { mockApi } from './mock/mockApi.ts';

const tool = process.env.TOOL_URL ?? 'http://localhost:8081';
const apiPaths = ['/replays', '/images', '/pull-tests', '/service'];

// Pages and API share paths: a browser navigation asks for text/html and gets the page,
// the API client asks for application/json and reaches the tool.
const toTool: ProxyOptions = {
  target: tool,
  bypass: (request) => (request.headers.accept?.includes('text/html') ? '/index.html' : undefined),
};

export default defineConfig({
  plugins: [react(), ...(process.env.MOCK_API ? [mockApi(apiPaths)] : [])],
  server: {
    proxy: Object.fromEntries(apiPaths.map((path) => [path, toTool])),
    fs: { allow: ['..'] },
  },
  build: {
    rolldownOptions: {
      // The libraries change less often than the pages, so they are cached apart from them.
      output: {
        codeSplitting: {
          groups: [
            { name: 'react', test: /node_modules\/(react|react-dom|react-router|scheduler)\// },
            { name: 'vendor', test: /node_modules/ },
          ],
        },
      },
    },
  },
  test: {
    environment: 'jsdom',
    globals: true,
    // Instants are shown in the reader's zone; one fixed zone gives every machine the same text.
    // It is neither UTC nor the zone of the hours, so a mix-up of the three shows.
    env: { TZ: 'Asia/Kolkata' },
    setupFiles: ['src/test/setup.ts'],
    css: {
      // Vitest gives a test an empty style sheet; the one test of the colours needs the real one.
      include: [/\/tokens\.css/],
      modules: { classNameStrategy: 'non-scoped' },
    },
    restoreMocks: true,
    unstubGlobals: true,
    unstubEnvs: true,
  },
});
