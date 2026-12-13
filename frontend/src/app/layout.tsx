import type { Metadata } from "next";
import localFont from "next/font/local";
import "./globals.css";

// Inter 4.1 (latin + latin-ext, weights 400–700) is bundled so the build does not fetch Google Fonts.
const inter = localFont({
  src: "./fonts/InterVariable-latin-latin-ext.woff2",
  weight: "400 700",
  style: "normal",
  display: "swap",
});

export const metadata: Metadata = {
  title: "Kenttä - Kenttäpalvelut",
  description: "Suomalainen työnohjaus kenttäpalveluyrityksille",
};

export default function RootLayout({ children }: Readonly<{ children: React.ReactNode }>) {
  return <html lang="fi"><body className={inter.className}>{children}</body></html>;
}
