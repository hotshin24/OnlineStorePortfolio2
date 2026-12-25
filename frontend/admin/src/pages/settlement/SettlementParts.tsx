import type { ReactNode } from "react";
import { Loading } from "../../components/ui/Loading";
import { errorText } from "../../lib/errors";
import { won } from "../../lib/format";
import type { Difference, Sourced } from "../../lib/settlement";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

/** 가짜 자료와 우리 장부를 나눠 보인다 (승인 조건 8). 서버가 DB라고 밝힌 때만 장부의 숫자로 보고, 장부여도 가짜 업체의 줄이 있으면 알린다 */
export const SourceNote = ({ data }: { data: Sourced }) => {
  if (data.dataSourceCd !== "DB") return <p className={form.alert}><strong>시험용 가짜 자료</strong>입니다. 장부의 숫자가 아닙니다.</p>;
  if (data.fakeVendorYn !== "N") return <p className={form.alert}>장부에서 읽은 숫자이지만 <strong>가짜 업체</strong>(결제사, 은행, 택배사)가 만든 줄이 들어 있습니다. 실제로 오간 돈이 아닙니다.</p>;
  return <p className={form.small}>장부에서 읽은 숫자입니다.</p>;
};
export const FakeVendor = ({ d }: { d: Difference }) => (d.fakeVendorYn !== "N" ? <span className={table.badge}>가짜 업체</span> : null);

/** 원가를 모르면 0원이 아니라 "미확인" (WC-443 A) */
export const Cost = ({ n }: { n?: number | null }) => (n == null ? <span className={table.badgeStrong}>미확인</span> : won(n));

/** 옆으로 굴러가는 표. heads의 두 번째 값이 true면 숫자 열 */
export function DataTable({ label, heads, children, foot }: { label: string; heads: readonly (readonly [string, boolean?])[]; children: ReactNode; foot?: ReactNode }) {
  return (
    <div className={table.wrap} tabIndex={0} role="region" aria-label={label}>
      <table className={table.table}>
        <thead><tr>{heads.map(([t, n]) => <th key={t} scope="col" className={n ? table.num : table.nowrap}>{t}</th>)}</tr></thead>
        <tbody>{children}</tbody>
        {foot && <tfoot>{foot}</tfoot>}
      </table>
    </div>
  );
}
export const EmptyRow = ({ cols, children }: { cols: number; children: ReactNode }) => <tr><td colSpan={cols} className={table.empty}>{children}</td></tr>;

/** 처음 읽는 중이거나 읽지 못했을 때 */
export const NotReady = ({ loading, error, retry }: { loading: boolean; error: unknown; retry: () => void }) =>
  loading ? <Loading /> : <><p className={form.alert} role="alert">{errorText(error)}</p><button type="button" className={styles.tool} onClick={retry}>다시 시도</button></>;

export const Again = ({ d }: { d: Difference }) => (d.recurrenceSn > 1 ? <span className={table.badgeStrong}>해결 뒤 다시 나옴, {d.recurrenceSn}번째</span> : null);
