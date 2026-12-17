import { useAuditAdmins } from "../../lib/audit";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

// 감사 화면 공용 칸 (화면 IM-730 A·IM-733 A)
/** 관리자 select: 이름(로그인 ID), 퇴사·잠금은 상태 표시 (IM-733 A) */
export function AdminSelect({ value, onChange }: { value: string; onChange: (v: string) => void }) {
  const admins = useAuditAdmins().data?.admins ?? [];
  return (
    <label className={form.field}>
      <span>관리자</span>
      <select className={form.control} value={value} onChange={(e) => onChange(e.target.value)}>
        <option value="">전체</option>
        {admins.map((a) => (
          <option key={a.adminUserId} value={String(a.adminUserId)}>
            {a.adminNm} ({a.loginId}){a.adminUserStatusCd === "RETIRED" ? " · 퇴사" : ""}
          </option>
        ))}
      </select>
    </label>
  );
}

/** 기간 칸 (비우면 최근 1개월, 최대 3개월, 한 대상 지정 때 3년) */
export function PeriodField({ from, to, set, hint }: { from: string; to: string; set: (k: "from" | "to", v: string) => void; hint: string }) {
  return (
    <label className={form.field}>
      <span>기간 ({hint})</span>
      <span className={styles.range}>
        <input type="date" className={form.control} value={from} onChange={(e) => set("from", e.target.value)} aria-label="시작일" />
        ~
        <input type="date" className={form.control} value={to} onChange={(e) => set("to", e.target.value)} aria-label="종료일" />
      </span>
    </label>
  );
}
