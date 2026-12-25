"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import { Suspense } from "react";
import { AI_STUDIO_ON } from "@/config/aiStudio";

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
      AI STUDIO
    </Link>
  );
}
