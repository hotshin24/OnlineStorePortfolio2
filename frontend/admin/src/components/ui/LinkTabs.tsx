import { NavLink } from "react-router";
import styles from "./LinkTabs.module.css";

// 쪽 위 탭 (새 공용, 관리자 03 결제 IM-561 A): 탭마다 경로가 있어 새로고침·뒤로 가기가 자연스럽다. 목록 쪽 사이를 오가는 데만 쓴다(상세에는 두지 않음, IM-575 A).
export function LinkTabs({ label, tabs }: { label: string; tabs: { to: string; text: string; count?: number }[] }) {
  return (
    <nav className={styles.tabs} aria-label={label}>
      {tabs.map((t) => (
        <NavLink key={t.to} to={t.to} end className={({ isActive }) => `${styles.tab} ${isActive ? styles.active : ""}`}>
          {t.text}
          {t.count !== undefined && t.count > 0 && <span className={styles.count}>{t.count}</span>}
        </NavLink>
      ))}
    </nav>
  );
}
