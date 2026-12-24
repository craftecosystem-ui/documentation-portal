import { defineConfig, devices } from "@playwright/test";

const OUT = process.env.GATE_OUT ?? "../release-gate-out";

export default defineConfig({
  testDir: "./release-gate",
  timeout: 300_000,
  expect: { timeout: 30_000 },
  fullyParallel: true,
  workers: Number(process.env.GATE_WORKERS || 4),
  retries: 0,
  outputDir: `${OUT}/web-test-results`,
  reporter: [["list"], ["json", { outputFile: `${OUT}/web-report.json` }]],
  use: {
    baseURL: process.env.GATE_WEB,
    screenshot: "only-on-failure",
    trace: "retain-on-failure",
    acceptDownloads: true
  },
  projects: [
    { name: "signed-in", testMatch: /signed-in\.spec\.ts$/, use: { ...devices["Desktop Chrome"] } },
    { name: "chromium", testIgnore: /signed-in\.spec\.ts$/, dependencies: ["signed-in"], use: { ...devices["Desktop Chrome"] } }
  ]
});
