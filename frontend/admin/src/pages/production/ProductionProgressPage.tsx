import { useState } from "react";
import { Link, useNavigate } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { LinkTabs } from "../../components/ui/LinkTabs";
import { LoadingRow } from "../../components/ui/Loading";
import { errorText } from "../../lib/errors";
import { date, daysAgo, num } from "../../lib/format";
import { fetchOverdue } from "../../lib/production";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

/** "생산 진행"의 탭 둘 */
export const ProgressTabs = () => <LinkTabs label="생산 진행" tabs={[{ to: "/production-progress", text: "늦은 것" }, { to: "/color-swatches", text: "기준 견본" }]} />;
const daysLate = (d: string) => Math.round((Date.parse(daysAgo(0)) - Date.parse(d.slice(0, 10))) / 86_400_000);

// 생산 진행 (4차, 30번, IM-1593 A, 태그 트리 관리자화면_4차확장/02 4-6). 서버는 늦은 발주만 준다. 적는 일은 발주 상세에서 한다
export function ProductionProgressPage() {
  const navigate = useNavigate();
  const [no, setNo] = useState("");
  const { data, error, isLoading, refetch } = useQuery({ queryKey: ["productionOverdue"], queryFn: fetchOverdue });
  return (
    <>
      <h1 className={styles.title}>생산 진행</h1>
      <ProgressTabs />
      <form className={styles.filters} role="search" aria-label="발주로 가기" onSubmit={(e) => { e.preventDefault(); if (no.trim()) navigate(`/purchase-orders/${encodeURIComponent(no.trim())}`); }}>
        <label className={form.field}><span>발주 번호</span><input className={form.control} maxLength={20} value={no} onChange={(e) => setNo(e.target.value)} /></label>
        <div className={styles.buttons}><button type="submit" className={styles.search}>발주 열기</button></div>
      </form>
      <p className={form.small}>공정 예정일이나 납기를 다시 확인하기로 한 날이 지난 발주입니다. 납기 확인, 공정, 검품은 발주를 열어 적습니다.</p>
      {error && data && <p className={form.alert} role="alert">{errorText(error)} 아래는 앞서 읽은 목록입니다.</p>}
      <p className={styles.count} role="status">{data && <>확인할 발주 <span>{num(data.length)}</span>건</>}</p>
      <div className={table.wrap} tabIndex={0} role="region" aria-label="늦은 발주">
        <table className={table.table}>
          <thead><tr><th scope="col">발주 번호</th><th scope="col">협력사</th><th scope="col">상품</th><th scope="col">늦은 공정의 예정일</th><th scope="col">확인하기로 한 날</th><th scope="col">납기</th></tr></thead>
          <tbody>
            {isLoading ? <LoadingRow cols={6} /> : !data ? <tr><td colSpan={6} className={table.empty}><p role="alert">{errorText(error)}</p><button type="button" className={styles.tool} onClick={() => void refetch()}>다시 시도</button></td></tr>
              : data.length === 0 ? <tr><td colSpan={6} className={table.empty}>늦은 발주가 없습니다.</td></tr> : data.map((o) => (
                <tr key={o.purchaseOrderNo}>
                  <th scope="row" className={table.nowrap}><Link to={`/purchase-orders/${o.purchaseOrderNo}`}>{o.purchaseOrderNo}</Link></th><td>{o.supplierNm}</td><td>{o.styleNm ?? "-"}</td>
                  {[o.lateStepPlannedDt, o.missedCheckDt].map((d, i) => <td key={i} className={table.nowrap}>{d ? <>{date(d)} <span className={table.badgeStrong}>{daysLate(d)}일 지남</span></> : "-"}</td>)}<td className={table.nowrap}>{date(o.dueDt)}</td>
                </tr>
              ))}
          </tbody>
        </table>
      </div>
    </>
  );
}
