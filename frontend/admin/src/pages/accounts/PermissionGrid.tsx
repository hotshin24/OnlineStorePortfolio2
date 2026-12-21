import { Fragment } from "react";
import { MENU_GROUPS } from "../../config/menu";
import { PERMISSION_ACTION } from "../../config/codes";
import type { Permission } from "../../lib/adminAccounts";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";

// 역할 권한 표 (화면 IM-725 A): 메뉴(그룹별) × 동작 격자. 없는 권한 칸은 빈칸, 개인정보 권한은 "개", 인터넷망 차단 권한은 "망" 표지

export function PermissionGrid({ perms, ids, onToggle }: { perms: Permission[]; ids: Set<number>; onToggle?: (id: number) => void }) {
  const at = new Map(perms.map((p) => [`${p.menuCd}:${p.permissionActionCd}`, p]));
  const actions = PERMISSION_ACTION.filter(([a]) => perms.some((p) => p.permissionActionCd === a));
  return (
    <div className={table.wrap}>
      <table className={table.table}>
        <thead><tr><th>메뉴</th>{actions.map(([a, n]) => <th key={a} className={table.nowrap}>{n}</th>)}</tr></thead>
        <tbody>
          {MENU_GROUPS.map((g) => (
            <Fragment key={g.name}>
              <tr><th colSpan={actions.length + 1} className={styles.muted}>{g.name}</th></tr>
              {g.items.map((m) => (
                <tr key={m.code}>
                  <td>{m.name} <span className={styles.muted}>{m.code}</span></td>
                  {actions.map(([a, n]) => {
                    const p = at.get(`${m.code}:${a}`);
                    if (!p) return <td key={a} />;
                    const mark = `${p.piiYn === "Y" ? " 개" : ""}${p.internetIsolationRequiredYn === "Y" ? " 망" : ""}`;
                    return (
                      <td key={a} className={table.nowrap}>
                        {onToggle ? (
                          <label><input type="checkbox" checked={ids.has(p.adminPermissionId)} onChange={() => onToggle(p.adminPermissionId)} aria-label={`${m.name} ${n}`} />{mark}</label>
                        ) : ids.has(p.adminPermissionId) ? `●${mark}` : <span className={styles.muted}>·</span>}
                      </td>
                    );
                  })}
                </tr>
              ))}
            </Fragment>
          ))}
        </tbody>
      </table>
    </div>
  );
}
