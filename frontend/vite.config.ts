import { defineConfig } from 'vitest/config';
import react from '@vitejs/plugin-react';

export default defineConfig({
  plugins: [react()],
  test: {
    // Két projekt, a fájlkiterjesztés dönti el, melyikbe tartozik egy teszt:
    //  - unit: tiszta logika (store-ok, geometria, simítás), Node környezetben, DOM nélkül;
    //  - components: React-komponensek, jsdom-ban, a közös setup-fájllal (src/testing/setup.ts).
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
          // Az @mui/icons-material gyűjtőmodulja (barrel) ~21 500 fájlt tölt be egyenként, az App-teszt importja emiatt
          // ~22 másodperc; az előcsomagolás ezt egy fájlba vonja össze.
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
