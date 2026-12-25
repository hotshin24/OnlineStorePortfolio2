import type { ReactNode } from "react";
import { infoMenu } from "@/config/legal";
import { Breadcrumb } from "@/components/ui/Breadcrumb";
import { SideMenu } from "./SideMenu";
import side from "./SideMenu.module.css";
import styles from "@/components/info/Info.module.css";

// 고객 10 정적 쪽 공통 틀 (시안 .serviceContainer·.informationContainer, 구현 결정 고객 10 질문 1 A):
// 경로 표시, 왼쪽 메뉴 하나 "Customer Service"(공용 SideMenu), 쪽 제목과 시행일(약관·처리방침만, 질문 3 A).
export function InfoShell({
  active,
  title,
  effectiveDate,
  parent,
  children,
}: {
  active: string;
  title: string;
  effectiveDate?: string;
  /** 경로 표시의 가운데 칸 (공지 한 건) */
  parent?: { label: string; href: string };
  children: ReactNode;
}) {
  return (
    <div className={`container ${styles.page}`}>
      <Breadcrumb
        className={styles.breadcrumb}
        items={[{ label: "Home", href: "/" }, { label: "Customer Service", href: "/customer-service" }, ...(parent ? [parent] : []), { label: title }]}
      />
      <div className={side.layout}>
        <SideMenu
          id="info-menu"
          toggleLabel="Customer Service"
          navLabel="Customer Service"
          heading={<h2 className={side.heading}>Customer Service</h2>}
          items={infoMenu.map((m) => ({ href: m.href, label: m.label, active: m.href === active }))}
        />
        <article className={side.content}>
          <h1 className={styles.title}>{title}</h1>
          {effectiveDate && <p className={styles.effective}>Effective date: {effectiveDate}</p>}
          {children}
        </article>
      </div>
    </div>
  );
}
