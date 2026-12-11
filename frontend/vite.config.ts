import { defineConfig } from 'vitest/config';
import react from '@vitejs/plugin-react';

export default defineConfig({
  plugins: [react()],
  test: {
    // Two projects, the file extension decides which one a test belongs to:
    //  - unit: pure logic (stores, geometry, smoothing), in a Node environment, without a DOM;
    //  - components: React components, in jsdom, with the shared setup file (src/testing/setup.ts).
    projects: [
      {
        extends: true,
        test: {
          name: 'unit',
          environment: 'node',
          include: ['src/**/*.test.ts'],
        },
      },
      {
        extends: true,
        test: {
          name: 'components',
          environment: 'jsdom',
          include: ['src/**/*.test.tsx'],
          setupFiles: ['src/testing/setup.ts'],
          // The barrel module of @mui/icons-material loads ~21,500 files one by one, so the import of the App test takes
          // ~22 seconds; pre-bundling merges this into one file.
          deps: { optimizer: { client: { enabled: true, include: ['@mui/icons-material'] } } },
        },
      },
    ],
  },
  optimizeDeps: {
    include: [
      '@mui/material',
      '@mui/icons-material',
      '@emotion/react',
      '@emotion/styled'
    ],
  },
});
