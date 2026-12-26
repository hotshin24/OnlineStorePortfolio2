"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import { Suspense } from "react";
import { AI_STUDIO_ON } from "@/config/aiStudio";
import styles from "./AiStudioLink.module.css";

type Props = { className?: string; onClick?: () => void };

/** AI STUDIO (사용자 2026-12-25). PC는 분류 줄의 끝(MegaMenu), 1024px 미만은 오른쪽 위(SiteHeader). 열린 서비스가 없으면 그리지 않는다 */
export function AiStudioLink(props: Props) {
  if (!AI_STUDIO_ON) return null;
  return (
    <Suspense fallback={<Anchor {...props} />}>
      <Current {...props} />
    </Suspense>
  );
}

function Current(props: Props) {
  return <Anchor {...props} current={usePathname() === "/ai-studio"} />;
}

function Anchor({ current, ...props }: Props & { current?: boolean }) {
  return (
    <Link href="/ai-studio" aria-current={current ? "page" : undefined} {...props}>
      {/* Sparkles (Lucide, ISC). 색은 글자 색을 따른다 */}
      <svg className={styles.icon} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.75" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
        <path d="M9.937 15.5A2 2 0 0 0 8.5 14.063l-6.135-1.582a.5.5 0 0 1 0-.962L8.5 9.936A2 2 0 0 0 9.937 8.5l1.582-6.135a.5.5 0 0 1 .963 0L14.063 8.5A2 2 0 0 0 15.5 9.937l6.135 1.581a.5.5 0 0 1 0 .964L15.5 14.063a2 2 0 0 0-1.437 1.437l-1.582 6.135a.5.5 0 0 1-.963 0z" />
        <path d="M20 3v4M22 5h-4M4 17v2M5 18H3" />
      </svg>
      AI STUDIO
    </Link>
  );
}
