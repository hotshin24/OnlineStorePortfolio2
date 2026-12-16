import { can, useMe } from "../lib/session";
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

export function Forbidden() {
  return (
    <>
      <h1 className={styles.title}>권한이 없습니다</h1>
      <p className={styles.text}>이 메뉴를 볼 권한이 없습니다. 필요하면 계정·권한 관리자에게 역할을 요청하세요.</p>
    </>
  );
}

export function NotFound() {
  return (
    <>
      <h1 className={styles.title}>쪽을 찾을 수 없습니다</h1>
      <p className={styles.text}>주소를 확인하거나 왼쪽 메뉴에서 고르세요.</p>
    </>
  );
}
