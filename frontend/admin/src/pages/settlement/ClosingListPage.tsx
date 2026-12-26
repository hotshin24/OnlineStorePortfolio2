import { Link, useSearchParams } from "react-router";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { label, SETTLEMENT_CLOSING_STATUS } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { num, shortDateTime } from "../../lib/format";
import { fetchClosings, ymText } from "../../lib/settlement";
import { DataTable, EmptyRow, NotReady, SourceNote } from "./SettlementParts";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 월 마감 목록 (4차 정산, 30번, 태그 트리 관리자화면_4차확장/05 3장)
const HEADS = [["달"], ["상태"], ["가마감"], ["마감"], ["회계 전달"], ["결산 확정"], ["막는 까닭", true], ["풀리지 않은 차이", true], ["마감 취소", true]] as const;
const done = (at?: string | null, by?: string | null) => (at ? `${shortDateTime(at)} ${by ?? "배치"}` : "-");

export function ClosingListPage() {
  const [params, setParams] = useSearchParams();
  const year = params.get("year") ?? "";
  const { data, error, isLoading, refetch } = useQuery({ queryKey: ["settlementClosings", year], queryFn: () => fetchClosings(year), placeholderData: keepPreviousData });
  return (
    <>
      <h1 className={styles.title}>월 마감</h1>
      {!data ? <NotReady loading={isLoading} error={error} retry={() => void refetch()} /> : (
        <>
          <SourceNote data={data} />
          {error && <p className={form.alert} role="alert">{errorText(error)} 아래는 앞서 읽은 목록입니다.</p>}
          <div className={styles.countRow}>
            <SelectField label="연도" value={year} onChange={(v) => setParams(v ? { year: v } : {})} empty="전체" list={data.years.map((y) => [y, `${y}년`] as const)} />
          </div>
          <DataTable label="월 마감 목록" heads={HEADS}>
            {data.items.length === 0 ? <EmptyRow cols={HEADS.length}>아직 정산을 연 달이 없습니다.</EmptyRow> : data.items.map((c) => (
              <tr key={c.closingYm}>
                <th scope="row" className={table.nowrap}><Link to={`/settlement-closings/${c.closingYm}`}>{ymText(c.closingYm)}</Link></th>
                <td className={table.nowrap}><span className={table.badge}>{label(SETTLEMENT_CLOSING_STATUS, c.settlementClosingStatusCd)}</span></td>
                <td className={table.nowrap}>{done(c.preClosedAt, c.preClosedByAdminNm)}</td><td className={table.nowrap}>{done(c.closedAt, c.closedByAdminNm)}</td>
                <td className={table.nowrap}>{done(c.handedOverAt, c.handedOverByAdminNm)}</td><td className={table.nowrap}>{done(c.finalizedAt, c.finalizedByAdminNm)}</td>
                <td className={table.num}>{c.blockCnt > 0 ? <span className={table.badgeStrong}>{num(c.blockCnt)}개</span> : "없음"}</td><td className={table.num}>{num(c.openDifferenceCnt)}건</td><td className={table.num}>{num(c.closeCancelCnt)}번</td>
              </tr>
            ))}
          </DataTable>
        </>
      )}
    </>
  );
}
