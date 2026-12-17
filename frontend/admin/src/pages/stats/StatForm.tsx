import { useState, type ReactNode } from "react";
import { useSearchParams } from "react-router";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";

// 통계 쪽 공용 조건 줄 (관리자 17): 기간 + 덧붙일 칸, 조회하면 주소에 (?from&to…). 엑셀 단추는 조건 줄 오른쪽
export function StatForm({ keys, defaults, hint, extra, tools, busy }: {
  keys: string[];
  defaults: Record<string, string>;
  hint: string;
  extra?: (v: Record<string, string>, set: (k: string, x: string) => void) => ReactNode;
  tools?: ReactNode;
  busy: boolean;
}) {
  const [sp, setSp] = useSearchParams();
  const applied = Object.fromEntries(keys.map((k) => [k, sp.get(k) ?? defaults[k] ?? ""]));
  const [v, setV] = useState(applied);
  const set = (k: string, x: string) => setV((p) => ({ ...p, [k]: x }));
  return (
    <form className={styles.filters} onSubmit={(e) => { e.preventDefault(); setSp(new URLSearchParams(Object.entries(v).filter(([, x]) => x))); }}>
      <div className={styles.filterRow}>
        <label className={form.field}>
          <span>기간 ({hint})</span>
          <span className={styles.range}>
            <input type="date" className={form.control} value={v.from} onChange={(e) => set("from", e.target.value)} aria-label="시작일" required />
            ~
            <input type="date" className={form.control} value={v.to} onChange={(e) => set("to", e.target.value)} aria-label="종료일" required />
          </span>
        </label>
        {extra?.(v, set)}
        <button type="submit" className={styles.search}>{busy ? "조회 중…" : "조회"}</button>
        {tools}
      </div>
    </form>
  );
}
