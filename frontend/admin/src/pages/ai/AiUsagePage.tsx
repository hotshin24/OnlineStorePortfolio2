import { useState } from "react";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { AiRunBadge } from "../../components/ai/AiRunBadge";
import { SelectField } from "../../components/ui/DialogParts";
import { KpiGrid } from "../../components/ui/KpiGrid";
import { Loading } from "../../components/ui/Loading";
import { Pagination } from "../../components/ui/Pagination";
import { AI_AGENT, AI_BUDGET, AI_FAILURE, AI_RUN_STATUS, fetchAiRuns, fetchAiUsage, modelNotice, usd } from "../../lib/aiAdmin";
import { label } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { daysAgo, num, shortDateTime } from "../../lib/format";
import { useStatQuery } from "../../lib/stats";
import { StatForm } from "../stats/StatForm";
import { AiTabs } from "./AiTabs";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";

// AI 사용량·비용 (AIC-07). [임시 계약] lib/aiAdmin.ts. 읽기만 하고 한도를 바꾸는 단추는 없다
const KEYS = ["from", "to"];

export function AiUsagePage() {
  const defaults = { from: daysAgo(6), to: daysAgo(0) };
  const query = useStatQuery(KEYS, defaults);
  const from = query.get("from")!, to = query.get("to")!;
  const { data: u, error, isFetching } = useQuery({ queryKey: ["aiUsage", from, to], queryFn: () => fetchAiUsage(from, to) });
  return (
    <>
      <h1 className={styles.title}>AI 사용량·비용</h1>
      <AiTabs />
      <StatForm keys={KEYS} defaults={defaults} hint="접수한 날 기준" busy={isFetching} />
      {error && <p className={form.alert} role="alert">{errorText(error)}</p>}
      {!u ? !error && <Loading /> : (
        <>
          <div className={form.notice} role="note">
            <strong>지금 보는 DB: {u.environmentNm ?? "이름 없음"}</strong>
            <div>이 DB에 적힌 실행만 셉니다. 다른 DB(가상 고객 시험 등)에서 쓴 비용은 들어 있지 않아 <b>프로젝트 전체 비용이 아닙니다.</b> 전체 예산과 실제 청구 금액은 AI 업체 콘솔에서 확인하세요.</div>
            {modelNotice(u.models.map((m) => m.fake)) && <div>{modelNotice(u.models.map((m) => m.fake))}</div>}
          </div>
          <section className={styles.block} aria-labelledby="ai-budget">
            <h2 id="ai-budget">이 DB의 하루 예산 · {u.budgetDt}</h2>
            <div className={table.wrap}>
              <table className={table.table}>
                <thead><tr><th>몫</th><th className={table.num}>한도</th><th className={table.num}>실제 비용</th><th className={table.num}>추정 비용</th><th className={table.num}>예약 비용</th><th className={table.num}>남은 예산</th></tr></thead>
                <tbody>
                  {u.budgets.map((b) => (
                    <tr key={b.code}>
                      <th scope="row">{label(AI_BUDGET, b.code)}</th>
                      <td className={table.num}>{usd(b.limitUsd)}</td><td className={table.num}>{usd(b.actualUsd)}</td><td className={table.num}>{usd(b.estimatedUsd)}</td><td className={table.num}>{usd(b.reservedUsd)}</td>
                      <td className={table.num}><b>{usd(b.remainingUsd)}</b>{b.remainingUsd <= 0 && <span className={table.badgeStrong}> 새 실행 멈춤</span>}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            <dl className={table.dl}>
              <dt>실제 비용</dt><dd>업체가 알려 준 토큰 수로 계산한 금액. 업체 청구서와 조금 다를 수 있음</dd>
              <dt>추정 비용</dt><dd>시간 초과나 끊김으로 사용량을 받지 못해 그 호출의 최대 금액으로 적은 것</dd>
              <dt>예약 비용</dt><dd>아직 끝나지 않은 실행이 잡아 둔 최대 금액. 끝나면 쓰지 않은 만큼 풀림</dd>
              <dt>남은 예산</dt><dd>한도에서 위 셋을 뺀 금액 (서버 계산)</dd>
            </dl>
          </section>

          <section className={styles.block} aria-labelledby="ai-total">
            <h2 id="ai-total">기간 합계 · {from} ~ {to}</h2>
            <KpiGrid label="실행 수" items={[
              { key: "total", label: "실행", value: u.runs.totalCnt, unit: "건" }, { key: "ok", label: "성공", value: u.runs.succeededCnt, unit: "건" }, { key: "part", label: "일부 성공", value: u.runs.partialCnt, unit: "건" },
              { key: "fail", label: "실패", value: u.runs.failedCnt, unit: "건" }, { key: "cancel", label: "취소", value: u.runs.canceledCnt, unit: "건" }, { key: "active", label: "대기·실행 중", value: u.runs.activeCnt, unit: "건" },
            ]} />
            <div className={styles.gapTop}>
              <KpiGrid label="토큰과 비용" items={[
              { key: "in", label: "입력 토큰", value: u.tokens.input, sub: `캐시 읽기 ${num(u.tokens.cacheRead)} · 쓰기 ${num(u.tokens.cacheWrite)}` }, { key: "out", label: "출력 토큰", value: u.tokens.output },
              { key: "act", label: "실제 비용", value: u.cost.actualUsd, format: usd }, { key: "est", label: "추정 비용", value: u.cost.estimatedUsd, format: usd }, { key: "res", label: "예약 비용", value: u.cost.reservedUsd, format: usd },
            ]} />
            </div>
            {u.failures.length > 0 && <p className={form.small}>실패 사유: {u.failures.map((f) => `${label(AI_FAILURE, f.code)} ${num(f.cnt)}건`).join(" · ")}</p>}
          </section>

          <section className={styles.block} aria-labelledby="ai-model">
            <h2 id="ai-model">모델별</h2>
            <div className={table.wrap}>
              <table className={table.table}>
                <thead><tr><th>모델</th><UsageHead /></tr></thead>
                <tbody>
                  {u.models.length === 0 && <tr><td colSpan={7} className={table.empty}>모델 호출이 없습니다.</td></tr>}
                  {u.models.map((m) => <tr key={m.vendorNm + m.modelNm}><td>{m.vendorNm} {m.modelNm}{m.fake && <span className={table.badge}>테스트 모델 · 요금 없음</span>}</td><UsageCells r={m} /></tr>)}
                </tbody>
              </table>
            </div>
          </section>

          <section className={styles.block} aria-labelledby="ai-agent">
            <h2 id="ai-agent">도우미별</h2>
            <div className={table.wrap}>
              <table className={table.table}>
                <thead><tr><th>도우미</th><th className={table.num}>실행</th><th className={table.num}>성공 · 일부 · 실패 · 취소</th><UsageHead /></tr></thead>
                <tbody>
                  {u.agents.length === 0 && <tr><td colSpan={9} className={table.empty}>실행이 없습니다.</td></tr>}
                  {u.agents.map((a) => (
                    <tr key={a.agentCd}><td className={table.nowrap}>{label(AI_AGENT, a.agentCd)}</td><td className={table.num}>{num(a.runCnt)}</td>
                      <td className={table.num}>{[a.succeededCnt, a.partialCnt, a.failedCnt, a.canceledCnt].map(num).join(" · ")}</td><UsageCells r={a} /></tr>
                  ))}
                </tbody>
              </table>
            </div>
          </section>
          <Runs key={`${from}~${to}`} from={from} to={to} />
        </>
      )}
    </>
  );
}

const UsageHead = () => <><th className={table.num}>모델 호출</th><th className={table.num}>그중 재시도</th><th className={table.num}>입력 토큰</th><th className={table.num}>출력 토큰</th><th className={table.num}>실제 비용</th><th className={table.num}>추정 비용</th></>;
const UsageCells = ({ r }: { r: { modelCallCnt: number; retryCnt: number; inputTokens: number; outputTokens: number; actualUsd: number; estimatedUsd: number } }) => (
  <>
    <td className={table.num}>{num(r.modelCallCnt)}</td><td className={table.num}>{num(r.retryCnt)}</td><td className={table.num}>{num(r.inputTokens)}</td>
    <td className={table.num}>{num(r.outputTokens)}</td><td className={table.num}>{usd(r.actualUsd)}</td><td className={table.num}>{usd(r.estimatedUsd)}</td>
  </>
);

/** 실행 목록: 누가 무엇을 물었는지는 보이지 않는다 (질문·답·이용자 없음) */
function Runs({ from, to }: { from: string; to: string }) {
  const [f, setF] = useState({ agentCd: "", status: "", page: 1, size: 50 });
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
                    <td className={table.nowrap}>{shortDateTime(r.acceptedAt)}</td><td className={table.nowrap}>{label(AI_AGENT, r.agentCd)}</td><td><AiRunBadge status={r.status} failure={r.failure} fake={r.fake} /></td>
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
