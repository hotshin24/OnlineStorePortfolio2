import { Link } from "react-router";
import { can, useMe } from "../lib/session";
import { MENU_GROUPS } from "../config/menu";
import styles from "./Pages.module.css";

// 관리자 홈 (관리자 01): 인사, 담당 창고, 내 메뉴 바로가기. 업무 화면은 다음 단계부터 (IM-541 A).
const WAREHOUSE: Record<number, string> = { 1: "이천 출고 센터", 2: "부산 보관 센터" };

export function HomePage() {
  const { data: me } = useMe();
  if (!me) return null;
  const scopes = me.warehouseScopes.includes(-1) ? "전체 창고" : me.warehouseScopes.map((w) => WAREHOUSE[w] ?? `창고 ${w}`).join(", ");
  return (
    <>
      <h1 className={styles.title}>안녕하세요, {me.adminNm}님</h1>
      <p className={styles.text}>
        담당 창고: <b>{scopes || "없음"}</b>
      </p>
      {MENU_GROUPS.map((g) => {
        const items = g.items.filter((m) => can(me, m.code));
        if (items.length === 0) return null;
        return (
          <section key={g.name}>
            <h2 className={styles.groupTitle}>{g.name}</h2>
            <ul className={styles.cards}>
              {items.map((m) => (
                <li key={m.code}>
                  <Link to={m.path}>
                    <small>{m.code}</small>
                    {m.name}
                  </Link>
                </li>
              ))}
            </ul>
          </section>
        );
      })}
    </>
  );
}
