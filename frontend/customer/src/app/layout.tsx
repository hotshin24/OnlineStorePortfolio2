import type { Metadata } from "next";
import "./globals.css";
import { Suspense } from "react";
import { AuthPopup } from "@/components/auth/AuthPopup";
import { AttributionCapture } from "@/components/layout/AttributionCapture";
import { BagDrawer } from "@/components/layout/BagDrawer";
import { ShellProvider } from "@/components/layout/ShellProvider";
import { SiteFooter } from "@/components/layout/SiteFooter";
import { SiteHeader } from "@/components/layout/SiteHeader";

export const metadata: Metadata = {
  title: { default: "MONOWAVE", template: "%s | MONOWAVE" },
  description: "MONOWAVE online store",
};

export default function RootLayout({ children }: LayoutProps<"/">) {
  return (
    <html lang="en">
      <body>
        <ShellProvider>
          <a href="#content" className="skip-link">
            Skip to content
          </a>
          <SiteHeader />
          <BagDrawer />
          <Suspense fallback={null}>
            <AuthPopup />
            <AttributionCapture />
          </Suspense>
          <main id="content">{children}</main>
          <SiteFooter />
        </ShellProvider>
      </body>
    </html>
  );
}
