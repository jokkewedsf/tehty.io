import type { Metadata } from "next";
import "./globals.css";

export const metadata: Metadata = {
  title: "Kenttä - Kenttäpalvelut",
  description: "Suomalainen työnohjaus kenttäpalveluyrityksille",
};

export default function RootLayout({ children }: Readonly<{ children: React.ReactNode }>) {
  return <html lang="fi"><body>{children}</body></html>;
}
