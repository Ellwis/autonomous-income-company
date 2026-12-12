import type { Metadata } from "next";
import "./globals.css";

export const metadata: Metadata = {
  title: "AIC | Autonomous Income Company",
  description: "Owner dashboard for the AIC platform."
};

export default function RootLayout({
  children
}: Readonly<{ children: React.ReactNode }>) {
  return (
    <html lang="en">
      <body>{children}</body>
    </html>
  );
}
