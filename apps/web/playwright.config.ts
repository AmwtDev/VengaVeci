import { defineConfig, devices } from '@playwright/test';
import { fileURLToPath } from 'node:url';

const repositoryRoot = fileURLToPath(new URL('../..', import.meta.url));

export default defineConfig({
  testDir: './e2e',
  fullyParallel: true,
  reporter: 'list',
  use: {
    baseURL: 'http://localhost:5173',
    trace: 'retain-on-failure',
  },
  projects: [{
    name: 'chromium',
    use: { ...devices['Desktop Chrome'] },
  }],
  webServer: [
    {
      command: 'node apps/web/server.mjs',
      cwd: repositoryRoot,
      url: 'http://127.0.0.1:5174/auth/session',
      env: {
        BFF_PORT: '5174',
        WEB_ORIGIN: 'http://localhost:5173',
        KEYCLOAK_ISSUER_URI: 'http://127.0.0.1:8080/realms/vengaveci',
      },
      reuseExistingServer: false,
      timeout: 30_000,
    },
    {
      command: 'npm run dev --workspace apps/web',
      cwd: repositoryRoot,
      url: 'http://localhost:5173',
      reuseExistingServer: false,
      timeout: 60_000,
    },
  ],
});
