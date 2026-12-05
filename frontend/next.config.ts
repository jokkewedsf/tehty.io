import type { NextConfig } from "next";

const nextConfig: NextConfig = {
  reactStrictMode: true,
  output: "export",
  trailingSlash: true,
  images: { unoptimized: true },
  basePath: process.env.GITHUB_PAGES === "true" ? "/tehty.io" : "",
  assetPrefix: process.env.GITHUB_PAGES === "true" ? "/tehty.io" : undefined,
};

export default nextConfig;
