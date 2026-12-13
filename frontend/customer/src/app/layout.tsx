import type { Metadata } from "next";
import { Old_Standard_TT, Roboto } from "next/font/google";
import "./globals.css";
import { BagDrawer } from "@/components/layout/BagDrawer";
import { ShellProvider } from "@/components/layout/ShellProvider";
import { SiteFooter } from "@/components/layout/SiteFooter";
import { SiteHeader } from "@/components/layout/SiteHeader";

// 시안 jw-anderson의 세리프·산세리프 이중 체계 (구현 IM-336 A, IM-341 A). tokens.css의 --font-serif·--font-sans가 이 변수를 읽는다.
const serif = Old_Standard_TT({ variable: "--font-serif-face", weight: ["400", "700"], subsets: ["latin"] });
const sans = Roboto({ variable: "--font-sans-face", subsets: ["latin"] });

export const metadata: Metadata = {
  title: { default: "MONOWAVE", template: "%s | MONOWAVE" },
  description: "MONOWAVE online store",
};

export default function RootLayout({ children }: LayoutProps<"/">) {
  return (
    <html lang="en" className={`${serif.variable} ${sans.variable}`}>
      <body>
        <ShellProvider>
          <a href="#content" className="skip-link">
            Skip to content
          </a>
          <SiteHeader />
          <BagDrawer />
          <main id="content">{children}</main>
          <SiteFooter />
        </ShellProvider>
      </body>
    </html>
  );
}
