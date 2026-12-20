import type { Metadata } from "next";
import { effectiveDates, privacySections } from "@/config/legal";
import { InfoShell } from "@/components/layout/InfoShell";
import { InfoSections } from "@/components/info/InfoSections";

// 고객 10 개인정보 처리방침 (시안 generalInformationPrivacyAndCookiesPolicy.html, 설계 개인정보처리방침_화면.pdf 11절, CL-105·CL-106).
// 홈페이지에 계속 게재 (시행령 31조 2항), 시행일은 config/legal.ts (구현 결정 고객 10 질문 3 A)
export const metadata: Metadata = { title: "Privacy & Cookies Policy" };

export default function Page() {
  return (
    <InfoShell active="/privacy" title="Privacy & Cookies Policy" effectiveDate={effectiveDates.privacy}>
      <InfoSections sections={privacySections} />
    </InfoShell>
  );
}
