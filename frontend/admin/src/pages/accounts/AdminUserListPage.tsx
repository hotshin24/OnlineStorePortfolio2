import { useState } from "react";
import { Link, useNavigate, useSearchParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { can, useMe } from "../../lib/session";
import { errorText } from "../../lib/errors";
import { dt, fetchUsers } from "../../lib/adminAccounts";
import { ADMIN_USER_STATUS, LOCK_REASON, label } from "../../config/codes";
import { IssueDialog } from "./AccountDialogs";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";
import { LoadingRow } from "../../components/ui/Loading";

// 관리자 15 관리자 계정 목록 (설계 계정 화면 ② 8·15, 구현 IM-201·IM-444, 화면 IM-722~IM-724).
// 목록 조회는 접속 기록 BULK_VIEW, 사유 SYSTEM_OPERATION 고정이라 열람 사유 칸이 없다 (AD-48 A, AD-53 A)
const s = (v: unknown) => (v === null || v === undefined || v === "" ? "-" : String(v));

export function StatusBadge({ st, lock }: { st: string; lock?: string | null }) {
  const text = label(ADMIN_USER_STATUS, st) || st;
  return (
    <span className={st === "ACTIVE" ? table.badge : table.badgeStrong}>
      {text}{st === "LOCKED" && lock ? ` (${label(LOCK_REASON, lock) || lock})` : ""}
    </span>
  );
}

export function AdminUserListPage() {
  const [sp, setSp] = useSearchParams();
  const status = sp.get("status") ?? "";
  const q = sp.get("q") ?? "";
  const [text, setText] = useState(q);
  const navigate = useNavigate();
  const { data: me } = useMe();
  const write = can(me, "SYS_ADMIN_USER", "WRITE");
  const [issue, setIssue] = useState(false);
  const list = useQuery({ queryKey: ["adminUsers", status, q], queryFn: () => fetchUsers(status, q) });
  const set = (k: string, v: string) => setSp((p) => { const x = new URLSearchParams(p); if (v) x.set(k, v); else x.delete(k); return x; });

  return (
    <>
      <div className={styles.pageHead}>
        <h1 className={styles.title}>관리자 계정</h1>
        {write && <div className={styles.buttons}><button type="button" className={styles.toolSmall} onClick={() => setIssue(true)}>계정 발급</button></div>}
      </div>
      <p className={form.small}>계정 목록·상세 조회는 개인정보 접속 기록에 남습니다(사유: 시스템 운영). 가린 연락처는 이 화면에서 풀 수 없습니다.</p>
      <form className={styles.filters} onSubmit={(e) => { e.preventDefault(); set("q", text.trim()); }}>
        <div className={styles.filterRow}>
          <SelectField label="상태" value={status} onChange={(v) => set("status", v)} list={ADMIN_USER_STATUS} empty="전체" />
          <label className={form.field}><span>검색어 (로그인 ID·이름 앞부분, 사번)</span>
            <input className={form.control} value={text} onChange={(e) => setText(e.target.value)} /></label>
          <button type="submit" className={styles.search}>검색</button>
        </div>
      </form>
      <div className={styles.countRow}><span className={styles.count}>{list.data ? `${list.data.length}명` : ""}</span></div>
      <div className={table.wrap}>
        <table className={table.table}>
          <thead><tr><th>로그인 ID</th><th>이름</th><th>사번</th><th>상태</th><th>역할 (지금 효력)</th><th className={table.nowrap}>마지막 로그인</th></tr></thead>
          <tbody>
            {list.isPending && <LoadingRow cols={6} />}
            {list.isError && <tr><td colSpan={6} className={table.empty}>{errorText(list.error)}</td></tr>}
            {list.data?.length === 0 && <tr><td colSpan={6} className={table.empty}>조건에 맞는 계정이 없습니다.</td></tr>}
            {(list.data ?? []).map((u) => (
              <tr key={u.adminUserId} className={table.clickable} onClick={() => navigate(`/admin-users/${u.adminUserId}`)}>
                <td><Link to={`/admin-users/${u.adminUserId}`} onClick={(e) => e.stopPropagation()}>{u.loginId}</Link></td>
                <td className={table.nowrap}>{u.adminNm}{me?.adminUserId === u.adminUserId && <span className={styles.muted}> (나)</span>}</td>
                <td>{s(u.employeeNo)}</td>
                <td><StatusBadge st={u.adminUserStatusCd} lock={u.lockReasonCd} /></td>
                <td>{s(u.roleNms)}</td>
                <td className={table.nowrap}>{dt(u.lastLoginAt)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      {issue && <IssueDialog onClose={() => setIssue(false)} onDone={(_, id) => { setIssue(false); if (id) navigate(`/admin-users/${id}?issued=1`); }} />}
    </>
  );
}
