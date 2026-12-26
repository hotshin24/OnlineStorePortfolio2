import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { REVIEWS_ENABLED, reviewPolicySections } from "@/config/reviews";
import { InfoShell } from "@/components/layout/InfoShell";
import { InfoSections } from "@/components/info/InfoSections";

// 리뷰 운영 정책 (R5, PM-420 A): 전자상거래법 21조의4가 요구하는 사용후기 정보. 약관 쪽과 같은 공용 틀
export const metadata: Metadata = { title: "Review Policy" };

export default function Page() {
  if (!REVIEWS_ENABLED) notFound();
  return (
    <InfoShell active="/review-policy" title="Review Policy">
      <InfoSections sections={reviewPolicySections} />
    </InfoShell>
  );
}
