import { Link } from "react-router";
import { can, useMe } from "../lib/session";
import { StatePage } from "../components/ui/StatePage";
import state from "../components/ui/StatePage.module.css";
import type { MenuItem } from "../config/menu";
import styles from "./Pages.module.css";

// 메뉴 쪽 자리 (IM-541 A): 권한(READ)이 없으면 권한 없음, 있으면 화면을 만들 때까지 "준비 중"(메뉴 이름, 설계 화면 PDF).
export function MenuPage({ menu }: { menu: MenuItem }) {
  const { data: me } = useMe();
  if (!can(me, menu.code)) return <Forbidden />;
  return (
    <>
      <h1 className={styles.title}>{menu.name}</h1>
      <p className={styles.text}>준비 중인 화면입니다.</p>
      <p className={`${styles.text} ${styles.muted}`}>
        메뉴 <code>{menu.code}</code> · 설계 화면 <code>docs/pdf/화면/관리자/{menu.screen}</code>
      </p>
    </>
  );
}

// 권한 없음·404 (관리자 18, IM-756 A): 오류 쪽과 같은 공용 StatePage, 홈으로 버튼
export function Forbidden() {
  return (
    <StatePage
      code="403"
      title="권한이 없습니다"
      text="이 메뉴를 볼 권한이 없습니다. 필요하면 계정·권한 관리자에게 역할을 요청하세요."
      actions={<Link className={state.secondary} to="/">홈으로</Link>}
    />
  );
}

export function NotFound() {
  return (
    <StatePage
      code="404"
      title="쪽을 찾을 수 없습니다"
      text="주소를 확인하거나 왼쪽 메뉴에서 고르세요."
      actions={<Link className={state.secondary} to="/">홈으로</Link>}
    />
  );
}
