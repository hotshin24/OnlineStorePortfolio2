import { useState } from "react";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { Link } from "react-router";
import { AiRunBadge } from "../../components/ai/AiRunBadge";
import { SelectField } from "../../components/ui/DialogParts";
import { Pagination } from "../../components/ui/Pagination";
import { AI_AGENT, AI_RUN_STATUS, fetchAiRuns, usd } from "../../lib/aiAdmin";
import { label } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { num, shortDateTime } from "../../lib/format";
import { canOps } from "../../lib/opsCenter";
import { useMe } from "../../lib/session";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";

export const UsageHead = () => <><th className={table.num}>모델 호출</th><th className={table.num}>재시도</th><th className={table.num}>입력 토큰</th><th className={table.num}>출력 토큰</th><th className={table.num}>실제 비용</th><th className={table.num}>추정 비용</th></>;
export const UsageCells = ({ r }: { r: { modelCallCnt: number; retryCnt: number; inputTokens: number; outputTokens: number; actualUsd: number; estimatedUsd: number } }) => (
  <>
    <td className={table.num}>{num(r.modelCallCnt)}</td><td className={table.num}>{num(r.retryCnt)}</td><td className={table.num}>{num(r.inputTokens)}</td>
    <td className={table.num}>{num(r.outputTokens)}</td><td className={table.num}>{usd(r.actualUsd)}</td><td className={table.num}>{usd(r.estimatedUsd)}</td>
  </>
);

/** 실행 목록: 누가 무엇을 물었는지는 보이지 않는다 (질문·답·이용자 없음) */
export function RunList({ from, to, agentCd = "", status = "" }: { from: string; to: string; agentCd?: string; status?: string }) {
  const ops = canOps(useMe().data);
  const [f, setF] = useState({ agentCd, status, page: 1, size: 50 });
  const { data, error } = useQuery({ queryKey: ["aiRuns", from, to, f], queryFn: () => fetchAiRuns(from, to, f), placeholderData: keepPreviousData });
  return (
    <section className={styles.block} aria-labelledby="ai-runs">
      <h2 id="ai-runs">실행 {data && `${num(data.totalCnt)}건`}</h2>
      <div className={styles.filterRow}>
        <SelectField label="도우미" value={f.agentCd} onChange={(v) => setF({ ...f, agentCd: v, page: 1 })} list={AI_AGENT} empty="전체" />
        <SelectField label="상태" value={f.status} onChange={(v) => setF({ ...f, status: v, page: 1 })} list={AI_RUN_STATUS} empty="전체" />
      </div>
      {error && <p className={form.alert} role="alert">{errorText(error)}</p>}
      {data && (
        <>
          <div className={`${table.wrap} ${styles.gapTop}`}>
            <table className={table.table}>
              <thead><tr><th>접수</th><th>도우미</th><th>상태</th><th className={table.num}>도구 호출</th><UsageHead /><th className={table.num}>예약 비용</th></tr></thead>
              <tbody>
                {data.items.length === 0 && <tr><td colSpan={11} className={table.empty}>조건에 맞는 실행이 없습니다.</td></tr>}
                {data.items.map((r) => (
                  <tr key={r.runNo}>
                    <td className={table.nowrap}>{ops ? <Link to={`/ops-center/ai/${encodeURIComponent(r.runNo)}`} aria-label={`${shortDateTime(r.acceptedAt)} 실행 상세`}>{shortDateTime(r.acceptedAt)}</Link> : shortDateTime(r.acceptedAt)}</td><td className={table.nowrap}>{label(AI_AGENT, r.agentCd)}</td><td><AiRunBadge status={r.status} failure={r.failure} fake={r.fake} /></td>
                    <td className={table.num}>{num(r.toolCallCnt)}</td><UsageCells r={r} /><td className={table.num}>{usd(r.reservedUsd)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <Pagination page={data.page} size={data.size} total={data.totalCnt} onPage={(page) => setF({ ...f, page })} onSize={(size) => setF({ ...f, size, page: 1 })} />
        </>
      )}
    </section>
  );
}
