import type { NextConfig } from "next";

const basePath = process.env.GITHUB_PAGES === "true" ? "/tehty.io" : "";

const nextConfig: NextConfig = {
  reactStrictMode: true,
  output: "export",
  trailingSlash: true,
  images: { unoptimized: true },
  basePath,
  assetPrefix: basePath || undefined,
  // The service worker and manifest live under the base path (GitHub Pages serves the demo at /tehty.io).
  env: { NEXT_PUBLIC_BASE_PATH: basePath },
};

export default nextConfig;
