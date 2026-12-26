import type { Metadata } from "next";
import "./globals.css";
import { siteUrl } from "@/config/crawl";
import { Suspense } from "react";
import { AuthPopup } from "@/components/auth/AuthPopup";
import { AttributionCapture } from "@/components/layout/AttributionCapture";
import { AiDrawer } from "@/components/ai/AiDrawer";
import { VoiceDock } from "@/components/ai/VoiceDock";
import { BagDrawer } from "@/components/layout/BagDrawer";
import { MemberBoundary } from "@/components/layout/MemberBoundary";
import { MemberBagSync } from "@/components/layout/memberBag";
import { ShellProvider } from "@/components/layout/ShellProvider";
import { SiteFooter } from "@/components/layout/SiteFooter";
import { SiteHeader } from "@/components/layout/SiteHeader";

// 공유 미리 보기 사진을 절대 주소로 만드는 기준 주소 (IM-892 B). 운영에서는 환경 변수 SITE_URL로 실제 도메인을 준다.
export const metadata: Metadata = {
  metadataBase: new URL(siteUrl),
  title: { default: "MONOWAVE", template: "%s | MONOWAVE" },
  description: "MONOWAVE online store",
  other: { "build-commit": process.env.NEXT_PUBLIC_BUILD_COMMIT ?? "unknown" },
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
          <MemberBagSync />
          <BagDrawer />
          <Suspense>
            <MemberBoundary>
              <AiDrawer />
              <VoiceDock />
            </MemberBoundary>
          </Suspense>
          <Suspense fallback={null}>
            <AuthPopup />
            <AttributionCapture />
          </Suspense>
          <main id="content">
            <MemberBoundary>{children}</MemberBoundary>
          </main>
          <SiteFooter />
        </ShellProvider>
      </body>
    </html>
  );
}
