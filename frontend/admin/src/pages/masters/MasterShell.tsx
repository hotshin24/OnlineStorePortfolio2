import type { ReactNode } from "react";
import { useQuery } from "@tanstack/react-query";
import { LinkTabs } from "../../components/ui/LinkTabs";
import { fetchList } from "../../lib/productMasters";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import { SectionCard, SplitView } from "../../components/ui/SectionCard";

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
          { to: "/products/fabrics", text: "원단" },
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
      <SplitView list={list} detail={detail} />
    </>
  );
}

/** 구역 카드 (공용 SectionCard) */
export const Card = SectionCard;

export function EmptyDetail({ text }: { text: string }) {
  return <p className={styles.muted}>{text}</p>;
}
