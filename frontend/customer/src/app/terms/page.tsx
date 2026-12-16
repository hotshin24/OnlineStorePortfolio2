import type { Metadata } from "next";
import { effectiveDates, termsSections } from "@/config/legal";
import { InfoShell } from "@/components/layout/InfoShell";
import { InfoSections } from "@/components/info/InfoSections";
import styles from "@/components/info/Info.module.css";

// 고객 10 이용약관 (시안 generalInformationTermsAndConditions.html, 설계 대조표 이용약관 1차 8항목, 회원 C-300 A).
// 시행일은 가입 동의 행 TERMS_VER와 같은 값 (C-299 A, 구현 결정 고객 10 질문 3 A)
export const metadata: Metadata = { title: "Terms & Conditions" };

export default function Page() {
  return (
    <InfoShell active="/terms" title="Terms & Conditions" effectiveDate={effectiveDates.terms}>
      <p className={styles.intro}>
        These terms apply to your use of the MONOWAVE online store and to purchases made on it. By joining or placing an order you agree
        to them.
      </p>
      <InfoSections sections={termsSections} />
    </InfoShell>
  );
}
