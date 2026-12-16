import { defineConfig } from '@playwright/test';

export default defineConfig({
  testDir: './specs',
  use: {
    baseURL: 'http://127.0.0.1:8090',
    browserName: 'chromium',
    trace: 'retain-on-failure',
  },
});
