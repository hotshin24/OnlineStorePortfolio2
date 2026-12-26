import { useState } from "react";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { Link } from "react-router";
import { Loading } from "../../components/ui/Loading";
import { Pagination } from "../../components/ui/Pagination";
import { fetchTestRuns, modelNotice, usd } from "../../lib/aiAdmin";
import { errorText } from "../../lib/errors";
import { num, shortDateTime } from "../../lib/format";
import { AiTabs } from "./AiTabs";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";

// 가상 고객 시험 차례 목록 (#11-A). [임시 계약]. 시험을 시작하는 단추는 없다: 시작은 격리 시험 환경의 시험 도구만 한다 (AI-89 A)
export function TestRunListPage() {
  const [p, setP] = useState({ page: 1, size: 50 });
  const { data, error } = useQuery({ queryKey: ["aiTestRuns", p], queryFn: () => fetchTestRuns(p.page, p.size), placeholderData: keepPreviousData });
  return (
    <>
      <h1 className={styles.title}>가상 고객 시험</h1>
      <AiTabs />
      <p className={form.small}>AI가 고객처럼 쇼핑몰을 써 본 기록입니다. 격리된 시험 DB와 가짜 결제·배송·알림에서만 돌고, 실제 주문이 아닙니다.</p>
      {error && <p className={form.alert} role="alert">{errorText(error)}</p>}
      {!data ? !error && <Loading /> : (
        <>
          {data.items.length > 0 && (
            <div className={form.notice} role="note">
              <strong>지금 보는 DB: {data.items[0].environmentNm ?? "이름 없음"}</strong>
              <div>{modelNotice(data.items.map((r) => r.fake))}</div>
            </div>
          )}
          <div className={`${table.wrap} ${styles.gapTop}`}>
            <table className={table.table}>
              <thead><tr><th>시험 차례</th><th>시작 ~ 끝</th><th>모델</th><th className={table.num}>고객</th><th className={table.num}>통과</th><th className={table.num}>결함</th><th className={table.num}>상한으로 중단</th><th className={table.num}>시작 못 함</th><th className={table.num}>비용</th></tr></thead>
              <tbody>
                {data.items.length === 0 && <tr><td colSpan={9} className={table.empty}>아직 돌린 시험이 없습니다.</td></tr>}
                {data.items.map((r) => (
                  <tr key={r.runNo}>
                    <td className={table.nowrap}><Link to={`/ai/test-runs/${r.runNo}`}>{r.runNo}</Link>{r.activeCnt > 0 && <span className={table.badge}> {num(r.activeCnt)}명 진행 중</span>}</td>
                    <td className={table.nowrap}>{shortDateTime(r.openedAt)} ~ {shortDateTime(r.closedAt)}</td><td>{r.fake ? <span className={table.badge}>테스트 모델</span> : r.modelNm ?? "-"}</td>
                    <td className={table.num}>{num(r.customerCnt)}</td><td className={table.num}>{num(r.passedCnt)}</td><td className={table.num}>{num(r.defectCnt)}</td><td className={table.num}>{num(r.limitedCnt)}</td><td className={table.num}>{num(r.notStartedCnt)}</td><td className={table.num}>{usd(r.costUsd)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <Pagination page={data.page} size={data.size} total={data.totalCnt} onPage={(page) => setP({ ...p, page })} onSize={(size) => setP({ page: 1, size })} />
        </>
      )}
    </>
  );
}
