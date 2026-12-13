import type { Metadata, Viewport } from "next";
import localFont from "next/font/local";
import "./globals.css";

// Inter 4.1 (latin + latin-ext, weights 400–700) is bundled so the build does not fetch Google Fonts.
const inter = localFont({
  src: "./fonts/InterVariable-latin-latin-ext.woff2",
  weight: "400 700",
  style: "normal",
  display: "swap",
});

const base = process.env.NEXT_PUBLIC_BASE_PATH ?? "";

export const metadata: Metadata = {
  title: "Kenttä - Kenttäpalvelut",
  description: "Suomalainen työnohjaus kenttäpalveluyrityksille",
  applicationName: "Kenttä",
  manifest: `${base}/manifest.webmanifest`,
  icons: { icon: `${base}/icons/icon-192.png`, apple: `${base}/icons/apple-touch-icon.png` },
  // Installed on an iPhone home screen, the app opens full screen like a native app.
  appleWebApp: { capable: true, title: "Kenttä", statusBarStyle: "default" },
};

export const viewport: Viewport = {
  themeColor: "#127a52",
  width: "device-width",
  initialScale: 1,
};

export default function RootLayout({ children }: Readonly<{ children: React.ReactNode }>) {
  return <html lang="fi"><body className={inter.className}>{children}</body></html>;
}
