import { useQuery } from "@tanstack/react-query";
import { Link, useParams, useSearchParams } from "react-router";
import { AiRunBadge } from "../../components/ai/AiRunBadge";
import { Loading } from "../../components/ui/Loading";
import { DEFECTS, fetchTestRun, fetchTestSteps, LIMIT_CAUSE, TEST_REJECT, TEST_VERDICT, usd, type TestCustomer } from "../../lib/aiAdmin";
import { label } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { num, shortDateTime } from "../../lib/format";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";

// 시험 한 차례 (#11-A): 고객마다 단계·모델 호출·재시도·토큰·비용을 상한과 함께(AI-90 B, AI-91 B), 고른 고객의 행동 이력. [임시 계약]
// 진행 중인 고객이 있으면 5초마다 다시 읽고, 모두 끝나면 멈춘다
const POLL_MS = 5000;
const running = (c: TestCustomer) => c.status === "ACCEPTED" || c.status === "RUNNING";

export function TestRunDetailPage() {
  const { runNo = "" } = useParams();
  const [sp, setSp] = useSearchParams();
  const { data: r, error } = useQuery({ queryKey: ["aiTestRun", runNo], queryFn: () => fetchTestRun(runNo), refetchInterval: (q) => (q.state.data?.customers.some(running) ? POLL_MS : false) });
  const back = <Link className={styles.back} to="/ai/test-runs">← 가상 고객 시험</Link>;
  if (!r) return <>{back}{error ? <p className={form.alert} role="alert">{errorText(error)}</p> : <Loading />}</>;
  const picked = r.customers.find((c) => c.runNo === sp.get("customer"));
  return (
    <>
      {back}
      <div className={styles.head}>
        <h1 className={styles.title}>시험 {r.runNo} <span className={r.fake ? table.badge : table.badgeStrong}>{r.fake ? "가짜 모델 · 실제 AI 결과가 아님" : "실제 모델"}</span></h1>
        <p className={styles.sub}>{shortDateTime(r.openedAt)} ~ {shortDateTime(r.closedAt)} · {r.modelNm ?? "모델 미정"} · 이 시험의 비용 {usd(r.costUsd)} · DB {r.environmentNm ?? "이름 없음"}</p>
      </div>
      {error && <p className={form.alert} role="alert">{errorText(error)}</p>}
      {r.notStarted.length > 0 && (
        <div className={form.notice}>
          <strong>시작하지 못한 고객 {num(r.notStarted.length)}명</strong>
          {r.notStarted.map((n, i) => <div key={i}>{n.personaCd} {n.personaNm} · {n.scenarioCd}: {label(TEST_REJECT, n.reasonCd)}</div>)}
        </div>
      )}
      <section className={styles.block} aria-labelledby="vc-list">
        <h2 id="vc-list">고객 {num(r.customers.length)}명</h2>
        <div className={table.wrap}>
          <table className={table.table}>
            <thead>
              <tr><th>고객</th><th>할 일</th><th>실행</th><th>판정</th><th className={table.num}>단계</th><th className={table.num}>모델 호출</th><th className={table.num}>그중 재시도</th><th className={table.num}>입력 토큰</th><th className={table.num}>출력 토큰</th><th className={table.num}>비용</th><th>행동 이력</th></tr>
            </thead>
            <tbody>
              {r.customers.length === 0 && <tr><td colSpan={11} className={table.empty}>시작한 고객이 없습니다.</td></tr>}
              {r.customers.map((c) => (
                <tr key={c.runNo}>
                  <td><b>{c.personaCd}</b> {c.personaNm}{c.keyboardOnly && <div className={styles.muted}>키보드만 사용</div>}</td>
                  <td>{c.scenarioCd} {c.scenarioNm}</td>
                  <td><AiRunBadge status={c.status} failure={c.failure} fake={false} /></td>
                  <td>
                    {c.verdictCd ? <span className={DEFECTS.includes(c.verdictCd) ? table.badgeStrong : table.badge}>{label(TEST_VERDICT, c.verdictCd)}</span> : <span className={styles.muted}>{running(c) ? "진행 중" : "판정 전"}</span>}
                    {c.limitCauseCd && <div>원인: {label(LIMIT_CAUSE, c.limitCauseCd)}</div>}
                    {c.verdictNote && <div>{c.verdictNote}</div>}
                  </td>
                  <Of v={c.used.steps} max={c.limit.steps} /><Of v={c.used.modelCalls} max={c.limit.modelCalls} /><td className={table.num}>{num(c.used.retries)}</td>
                  <Of v={c.used.inputTokens} max={c.limit.inputTokens} /><Of v={c.used.outputTokens} max={c.limit.outputTokens} />
                  <td className={table.num}>{usd(c.used.costUsd)}<div className={styles.muted}>상한 {usd(c.limit.costUsd)}</div>{c.estimatedUsd > 0 && <div className={styles.muted}>그중 추정 {usd(c.estimatedUsd)}</div>}{c.reservedUsd > 0 && <div className={styles.muted}>예약 {usd(c.reservedUsd)}</div>}</td>
                  <td><button type="button" className={styles.toolSmall} aria-pressed={picked?.runNo === c.runNo} aria-label={`${c.personaCd} ${c.scenarioCd} 행동 이력`} onClick={() => setSp(picked?.runNo === c.runNo ? {} : { customer: c.runNo }, { replace: true })}>{picked?.runNo === c.runNo ? "닫기" : "보기"}</button></td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        <p className={form.small}>판정은 시험 코드가 DB와 API를 확인해 정합니다. AI가 "끝났다"고 말한 것은 판정이 아닙니다. "상한으로 중단"은 결함으로 세지 않습니다.</p>
      </section>
      {picked && <Steps key={picked.runNo} runNo={runNo} c={picked} />}
    </>
  );
}

const Of = ({ v, max }: { v: number; max: number }) => <td className={table.num}>{num(v)}<div className={styles.muted}>/ {num(max)}</div></td>;

function Steps({ runNo, c }: { runNo: string; c: TestCustomer }) {
  const { data, error } = useQuery({ queryKey: ["aiTestSteps", runNo, c.runNo], queryFn: () => fetchTestSteps(runNo, c.runNo), refetchInterval: running(c) ? POLL_MS : false });
  return (
    <section className={styles.block} aria-labelledby="vc-steps">
      <h2 id="vc-steps">{c.personaCd} {c.personaNm} · {c.scenarioCd} 행동 이력</h2>
      {error && <p className={form.alert} role="alert">{errorText(error)}</p>}
      {!data ? !error && <Loading /> : (
        <div className={table.wrap}>
          <table className={table.table}>
            <thead><tr><th className={table.num}>단계</th><th>시각</th><th>본 화면</th><th>한 행동</th><th>까닭 (AI가 말한 것)</th><th>결과</th><th className={table.num}>걸린 시간</th></tr></thead>
            <tbody>
              {data.length === 0 && <tr><td colSpan={7} className={table.empty}>아직 기록된 행동이 없습니다.</td></tr>}
              {data.map((s) => (
                <tr key={s.stepNo}><td className={table.num}>{s.stepNo}</td><td className={table.nowrap}>{shortDateTime(s.at)}</td><td>{s.path}</td><td>{s.action}</td><td>{s.reason ?? "-"}</td>
                  <td>{s.error ? <span className={table.badgeStrong}>오류: {s.error}</span> : s.result ?? "-"}</td><td className={table.num}>{s.elapsedMs === null ? "-" : `${(s.elapsedMs / 1000).toFixed(1)}초`}</td></tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </section>
  );
}
