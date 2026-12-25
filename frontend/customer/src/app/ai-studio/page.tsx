import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { AiStudio } from "@/components/ai/AiStudio";
import { Breadcrumb } from "@/components/ui/Breadcrumb";
import { AI_STUDIO_ON } from "@/config/aiStudio";
import styles from "@/components/ai/AiStudio.module.css";

// AI Studio: 고객용 AI 서비스 다섯을 한눈에 보고 여는 쪽 (사용자 2026-12-25). 검색에는 내지 않는다
export const metadata: Metadata = { title: "AI Studio", robots: { index: false } };

export default function Page() {
  if (!AI_STUDIO_ON) notFound();
  return (
    <div className={`container ${styles.page}`}>
      <Breadcrumb className={styles.breadcrumb} items={[{ label: "Home", href: "/" }, { label: "AI Studio" }]} />
      <header className={styles.intro}>
        <h1>AI Studio</h1>
        <p>Five AI services to help you find, fit and style. You choose what goes in your bag, and only you can place an order.</p>
      </header>
      <ol className={styles.flow} aria-label="How the services fit together">
        <li><b>Find</b> by words, photo or voice</li>
        <li><b>Check</b> your size</li>
        <li><b>Style</b> the outfit</li>
        <li><b>Buy</b> it yourself at checkout</li>
      </ol>
      <AiStudio />
    </div>
  );
}
