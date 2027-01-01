import { copyFileSync, existsSync, mkdirSync, readFileSync, statSync } from "node:fs";
import { join } from "node:path";
import type { NextConfig } from "next";
import { PHASE_DEVELOPMENT_SERVER, PHASE_PRODUCTION_BUILD } from "next/constants";

const ORT_RUNTIME_FILES = [
  "ort.wasm.min.mjs",
  "ort.webgpu.min.mjs",
  "ort-wasm-simd-threaded.mjs",
  "ort-wasm-simd-threaded.asyncify.mjs"
];

const ARCHIVE_RUNTIME_FILES = ["worker-bundle.js", "libarchive.wasm"];

const pinnedVersion = (library: string): string => JSON.parse(readFileSync(join(__dirname, "package.json"), "utf8")).dependencies[library];

function copyRuntime(library: string, folder: string, files: readonly string[]): void {
  const packageDir = join(__dirname, "node_modules", library);
  const pinned = pinnedVersion(library);
  const installed = JSON.parse(readFileSync(join(packageDir, "package.json"), "utf8")).version;
  if (installed !== pinned) throw new Error(`${library} ${installed} is installed, package.json pins ${pinned}`);
  const target = join(__dirname, "public", folder, installed);
  mkdirSync(target, { recursive: true });
  for (const name of files) {
    const from = join(packageDir, "dist", name);
    const to = join(target, name);
    if (existsSync(to) && statSync(to).size === statSync(from).size) continue;
    copyFileSync(from, to);
  }
}

const isProduction = process.env.NODE_ENV === "production";

const remotePatterns: NonNullable<NextConfig["images"]>["remotePatterns"] = [
  { protocol: "https", hostname: "**.cloudfront.net", pathname: "/**" },
  {
    protocol: "https",
    hostname: "fieldrepo-media-626159998512.s3.dualstack.ap-south-1.amazonaws.com",
    pathname: "/**"
  },
  {
    protocol: "https",
    hostname: "fieldrepo-media-626159998512.s3.ap-south-1.amazonaws.com",
    pathname: "/**"
  },
  { protocol: "http", hostname: "localhost", port: "9000", pathname: "/**" },
  { protocol: "http", hostname: "127.0.0.1", port: "9000", pathname: "/**" }
];

const securityHeaders = [
  { key: "X-Content-Type-Options", value: "nosniff" },
  { key: "X-Frame-Options", value: "DENY" },
  { key: "Content-Security-Policy", value: "frame-ancestors 'none'" },
  { key: "Referrer-Policy", value: "strict-origin-when-cross-origin" },
  {
    key: "Permissions-Policy",
    value: [
      "geolocation=(self)",
      "microphone=(self)",
      "camera=(self)",
      "clipboard-write=(self)",
      "autoplay=(self)",
      "accelerometer=()",
      "gyroscope=()",
      "magnetometer=()",
      "payment=()",
      "usb=()",
      "xr-spatial-tracking=()"
    ].join(", ")
  }
];

const nextConfig: NextConfig = {
  reactStrictMode: true,
  env: {
    NEXT_PUBLIC_BUILD_NUMBER: process.env.NEXT_PUBLIC_BUILD_NUMBER || process.env.GITHUB_RUN_NUMBER || "",
    NEXT_PUBLIC_ARCHIVE_WORKER: `/libarchive/${pinnedVersion("libarchive.js")}/worker-bundle.js`
  },
  experimental: {
    proxyClientMaxBodySize: "64mb",
    proxyTimeout: 300_000
  },
  turbopack: {
    root: __dirname
  },
  images: {
    remotePatterns
  },
  async redirects() {
    return [{ source: "/settings/workshop-access", destination: "/workshop-access", permanent: false }];
  },
  async rewrites() {
    return [{ source: "/.well-known/assetlinks.json", destination: "/asset-links" }];
  },
  async headers() {
    return [
      {
        source: "/.well-known/assetlinks.json",
        headers: [{ key: "Content-Type", value: "application/json" }]
      },
      {
        source: "/ort/:path*",
        headers: [{ key: "Cache-Control", value: "public, max-age=31536000, immutable" }]
      },
      {
        source: "/libarchive/:path*",
        headers: [{ key: "Cache-Control", value: "public, max-age=31536000, immutable" }]
      },
      {
        source: "/:path*",
        headers: [
          ...securityHeaders,
          ...(isProduction
            ? [
                {
                  key: "Strict-Transport-Security",
                  value: "max-age=63072000; includeSubDomains; preload"
                }
              ]
            : [])
        ]
      }
    ];
  }
};

function copyOrtRuntime(): void {
  copyRuntime("onnxruntime-web", "ort", ORT_RUNTIME_FILES);
}

export default function config(phase: string): NextConfig {
  if (phase === PHASE_PRODUCTION_BUILD || phase === PHASE_DEVELOPMENT_SERVER) copyOrtRuntime();
  if (phase === PHASE_PRODUCTION_BUILD || phase === PHASE_DEVELOPMENT_SERVER) copyRuntime("libarchive.js", "libarchive", ARCHIVE_RUNTIME_FILES);
  return nextConfig;
}
