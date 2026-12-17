import type { ReactNode } from "react";
import { useQuery } from "@tanstack/react-query";
import { LinkTabs } from "../../components/ui/LinkTabs";
import { fetchList } from "../../lib/productMasters";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import m from "./Masters.module.css";

// 관리자 10 쪽 틀 (IM-640 A): 제목 · 탭 4개(컬러 탭에 승인 대기 건수) · 알림 · 왼쪽 목록 + 오른쪽 상세
export function MasterShell({ notice, list, detail }: { notice: string; list: ReactNode; detail: ReactNode }) {
  const colors = useQuery({ queryKey: ["masterList", "colors", ""], queryFn: () => fetchList("colors", new URLSearchParams()) });
  const drafts = colors.data?.filter((c) => !c.colorApprovedAt && c.colorStopReasonCd === "PREPARING").length ?? 0;
  return (
    <>
      <div className={styles.pageHead}>
        <h1 className={styles.title}>브랜드·시즌·컬러·관리 분류</h1>
      </div>
      <LinkTabs
        label="상품 마스터"
        tabs={[
          { to: "/products/masters/brands", text: "브랜드" },
          { to: "/products/masters/seasons", text: "시즌" },
          { to: "/products/masters/categories", text: "관리 분류" },
          { to: "/products/masters/colors", text: "컬러", count: drafts },
        ]}
      />
      {notice && (
        <p className={form.notice} role="status">
          {notice}
        </p>
      )}
      <div className={m.masterGrid}>
        <section aria-label="목록">{list}</section>
        <section aria-label="상세" className={m.detail} aria-live="polite">
          {detail}
        </section>
      </div>
    </>
  );
}

/** 구역 카드: 제목 줄 오른쪽에 [편집] 등 단추 */
export function Card({ title, tools, children }: { title: string; tools?: ReactNode; children: ReactNode }) {
  return (
    <section className={styles.card}>
      <div className={m.cardHead}>
        <h2>{title}</h2>
        {tools && <div className={styles.rowTools}>{tools}</div>}
      </div>
      <div className={styles.gapTop}>{children}</div>
    </section>
  );
}

export function EmptyDetail({ text }: { text: string }) {
  return <p className={styles.muted}>{text}</p>;
}
