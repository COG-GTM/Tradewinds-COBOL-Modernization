// Starts kestrel-core-service on H2 (fresh canonical seed) unless KESTREL_UI_URL points at a running app.
const { defineConfig } = require('@playwright/test');
const path = require('path');

const port = process.env.KESTREL_UI_PORT || '8099';
const baseURL = process.env.KESTREL_UI_URL || `http://127.0.0.1:${port}`;
const javaHome = process.env.KESTREL_JAVA_HOME || '/usr/lib/jvm/java-21-openjdk-amd64';
const jar = path.join(__dirname, '..', 'target', 'kestrel-core-service.jar');

module.exports = defineConfig({
  testDir: './tests',
  timeout: 60_000,
  retries: 0,
  reporter: [['list']],
  use: {
    baseURL,
    screenshot: 'only-on-failure',
    launchOptions: process.env.KESTREL_CHROME ? { executablePath: process.env.KESTREL_CHROME } : {},
  },
  webServer: process.env.KESTREL_UI_URL ? undefined : {
    command: `env -u KESTREL_DB_URL -u KESTREL_DB_USER -u KESTREL_DB_PASSWORD "${javaHome}/bin/java" -jar "${jar}" --spring.profiles.active=h2 --server.port=${port} --server.address=127.0.0.1`,
    url: `${baseURL}/sortCode`,
    timeout: 120_000,
    reuseExistingServer: false,
  },
});
