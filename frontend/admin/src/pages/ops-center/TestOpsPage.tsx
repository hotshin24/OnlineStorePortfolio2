import { StackBars } from "../../components/ui/StackBars";
import { DonutChart } from "../../components/ui/DonutChart";
import { KpiGrid } from "../../components/ui/KpiGrid";
import { Link } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { fetchOpsTests, type TestResult } from "../../lib/opsCenter";
import { num } from "../../lib/format";
import form from "../../components/ui/Form.module.css";
import page from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";
import { OpsFrame } from "./OpsFrame";
import styles from "./OpsCenter.module.css";

// 관제센터 장애 시험 탭 (관제-1 A). 미리 잰 기록이라 지금 상태로 읽히지 않게 맨 위에 적고, 표시도 운영 탭의 배지와 다르게 점선으로 둔다.
// 저절로 다시 묻지 않는다: 파일의 기록이라 자주 바뀌지 않는다.
type Outcome = "PASS" | "FAIL" | "UNDECIDED" | "NONE";
const OUTCOME: Record<Outcome, string> = { PASS: "통과", FAIL: "실패", UNDECIDED: "판정 불가", NONE: "미검증" };

/** 장애 시험 F1~F9. 시험이 둘이면 둘 다 통과해야 통과다 */
const FAULTS: [string, string, string[]][] = [
  ["F1", "AI 모델이 늦거나 답이 없을 때의 주문", ["MODEL_DOWN"]],
  ["F2, F3", "AI 모델의 오류(429·529·500)와 연결 끊김", ["MODEL_ERRORS"]],
  ["F4", "결제사가 답하지 않을 때", ["PG_SILENT"]],
  ["F5", "DB 연결이 끊기거나 느릴 때", ["DB_CUT"]],
  ["F6", "서버를 강제로 끈 뒤의 복구", ["RESTART", "RESTART_TOOL"]],
  ["F7", "같은 요청을 동시에 여러 번", ["DUPLICATE"]],
  ["F8", "마지막 재고 1개에 50명", ["RACE"]],
  ["F9", "AI 요청이 몰릴 때의 주문", ["AI_FLOOD"]],
];
const OTHERS: Record<string, string> = { DEADLOCK: "교착을 고치기 전과 후", CANCEL_MANY: "주문 취소 100건이 함께 올 때", OPS_BURDEN: "관제 화면의 부담", METRICS_COST: "지표 코드의 부담", OPS_AI: "AI 관제의 값과 권한", INTEGRITY: "무결성 관제의 값과 권한" };

/** 시험마다 보일 핵심 값. 칸이 없으면 "-"이고 0으로 바꾸지 않는다 */
const FACTS: Record<string, [string, string][]> = {
  MODEL_DOWN: [["주문 성공", "orderSuccessPct%"], ["닫히지 않은 AI 실행", "unclosedRuns"], ["느린 5%의 시간, 정상의", "p95Ratio배"]],
  MODEL_ERRORS: [["부른 횟수: 429", "calls429"], ["529", "calls529"], ["500", "calls500"], ["끊김", "callsCut"]],
  PG_SILENT: [["결과를 못 가린 결제", "unresolved"], ["틀린 결과", "wrongResult"], ["중복 결제", "duplicatePayments"]],
  DB_CUT: [["다시 되기까지", "recoverSec초"], ["그동안 실패한 요청", "failedDuring"], ["중복 결제", "duplicatePayments"]],
  RESTART: [["강제로 끔", "kills번"], ["마무리까지", "closedWithinMin분"], ["중복 결제", "duplicatePayments"], ["사라진 확보", "missingReservations"]],
  RESTART_TOOL: [["도구를 쓰는 중에 끔", "kills번"], ["마무리까지", "closedWithinMin분"], ["모델을 다시 부름", "modelCalledAgain"]],
  DUPLICATE: [["함께 보낸 요청", "together"], ["주문", "orders"], ["결제", "payments"], ["AI 실행", "aiRuns"]],
  RACE: [["산 사람", "sold"], ["품절", "soldOut"], ["재고 음수", "stockNegative"]],
  AI_FLOOD: [["주문 성공", "orderSuccessPct%"], ["느린 5%의 시간, 정상의", "p95Ratio배"]],
  CANCEL_MANY: [["취소", "cancels"], ["취소 실패", "cancelFailed"], ["다른 고객의 실패", "othersFailed"], ["돌려주지 못한 연결", "leakedConnections"]],
  DEADLOCK: [["교착, 앞", "deadlocksBefore"], ["뒤", "deadlocksAfter"]],
};
function facts(r: TestResult): string {
  return (FACTS[r.block] ?? []).map(([name, key]) => {
    const [, k, unit] = key.match(/^([A-Za-z0-9]+)(.*)$/)!, v = r.values[k];
    return `${name} ${typeof v === "number" ? num(v) + unit : "-"}`;
  }).join(", ") || "-";
}

const merge = (l: TestResult[], need: string[]): Outcome =>
  l.some((r) => r.result === "FAIL") ? "FAIL" : need.some((b) => !l.some((r) => r.block === b)) ? "NONE" : l.some((r) => r.result === "UNDECIDED") ? "UNDECIDED" : "PASS";
const Mark = ({ o }: { o: Outcome }) => <span className={o === "FAIL" ? `${styles.outcome} ${styles.outcomeBad}` : styles.outcome}>{OUTCOME[o]}</span>;

function Cells({ r }: { r: TestResult }) {
  return (
    <>
      <td>{facts(r)}{r.accelerated && <div className={page.muted}>시간을 앞당겨 잰 시험</div>}{r.failedCnt > 0 && <div className={page.muted}>기록 {num(r.recordedCnt)}번 가운데 {num(r.failedCnt)}번 실패</div>}</td>
      <td className={table.num}>{num(r.runs)}</td><td className={table.nowrap}>{r.at}</td><td><code>{r.commit.slice(0, 8)}</code></td><td>{r.env}<div className={page.muted}>AI 모델: {r.model}</div></td>
    </>
  );
}

function Head({ first }: { first: string }) {
  return <thead><tr><th scope="col">{first}</th><th scope="col">볼 것</th><th scope="col">결과</th><th scope="col">핵심 값</th><th scope="col" className={table.num}>회</th><th scope="col">실행한 때</th><th scope="col">기준 커밋</th><th scope="col">수행 환경</th></tr></thead>;
}

export function TestOpsPage() {
  const q = useQuery({ queryKey: ["ops", "tests"], queryFn: fetchOpsTests, staleTime: 60_000 });
  const d = q.data;
  return <OpsFrame q={q}>{d && <Body d={d} />}</OpsFrame>;
}

function Body({ d }: { d: NonNullable<Awaited<ReturnType<typeof fetchOpsTests>>> }) {
  const note = (
    <div className={styles.record} role="note">
      <p><b>미리 잰 시험의 기록입니다. 지금 서버의 상태가 아닙니다.</b></p>
      <p>장애를 일부러 낸 시험용 DB에서 쟀고 운영 규모가 아닙니다. 지금 상태는 시스템과 무결성 탭에서 봅니다.</p>
    </div>
  );
  if (!d.enabled) return <section className={styles.record} aria-label="시험 기록 비활성 상태"><h2>시험 기록 읽기 꺼짐</h2><p className={form.notice} role="note">이 서버는 시험 기록을 읽지 않게 되어 있습니다. 시험을 하지 않았다는 뜻도, 통과했다는 뜻도 아닙니다.</p><p><Link to="/ops-center/system">현재 시스템 상태 보기</Link> · <Link to="/ops-center/integrity">마지막 무결성 검증 보기</Link></p><p>미리 잰 장애 시험의 기록을 보여 주는 화면입니다. 현재 상태는 위 링크에서 확인하세요.</p></section>;
  // 실제 시간으로 잰 것만 F의 판정에 쓴다. 앞당겨 잰 것은 줄로만 보인다
  const faults = FAULTS.map(([no, what, need]) => {
    const rows = d.items.filter((r) => need.includes(r.block)), real = rows.filter((r) => !r.accelerated);
    return { no, what, rows, outcome: merge(real, need) };
  });
  const listed = FAULTS.flatMap(([, , need]) => need), others = d.items.filter((r) => !listed.includes(r.block));
  const count = (o: Outcome) => faults.filter((f) => f.outcome === o).length;
  return (
    <>
      {note}
      {d.unreadableLineCnt > 0 && <p className={form.alert} role="alert">읽지 못한 기록이 {num(d.unreadableLineCnt)}줄 있습니다. 아래 결과가 전부가 아닐 수 있습니다.</p>}
      <section className={page.block} aria-labelledby="test-sum">
        <h2 id="test-sum">시험 기록 요약</h2>
        <KpiGrid colored label="장애 시험 판정 수" items={(["PASS", "FAIL", "UNDECIDED", "NONE"] as const).map((o) => ({ key: o, label: OUTCOME[o], value: count(o), unit: "묶음" }))} />
        <div className={styles.primary}><StackBars label="장애 유형별 판정" unit="묶음" empty="시험 기록 없음" bars={faults.map((f) => ({ key: f.no, name: `${f.no} · ${f.what}`, parts: (["PASS", "FAIL", "UNDECIDED", "NONE"] as const).map((o) => ({ name: OUTCOME[o], value: f.outcome === o ? 1 : 0 })) }))} /></div>
        <details><summary>전체 구성비 보기</summary><DonutChart title="장애 시험 판정 구성" totalLabel="시험 묶음" format={(v) => `${num(v)}묶음`} parts={(["PASS", "FAIL", "UNDECIDED", "NONE"] as const).map((o) => ({ label: OUTCOME[o], value: count(o) }))} /></details>
        <p className={form.small}>번호가 함께 묶인 시험은 하나의 판정으로 셉니다. 필요한 실제 시간 시험 기록이 모두 있어야 통과로 판정합니다.</p>
      </section>
      <section className={page.block} aria-labelledby="test-fault">
        <h2 id="test-fault">장애 시험 F1~F9</h2>
        <details><summary>표로 보기</summary><div className={table.wrap} role="group" aria-label="장애 시험" tabIndex={0}>
          <table className={table.table}>
            <Head first="번호" />
            <tbody>{faults.map((f) => f.rows.length === 0
              ? <tr key={f.no}><th scope="row" className={table.nowrap}>{f.no}</th><td>{f.what}</td><td><Mark o="NONE" /></td><td colSpan={5}>-</td></tr>
              : f.rows.map((r, i) => (
                <tr key={f.no + r.block + r.accelerated}>
                  {i === 0 && <><th scope="row" rowSpan={f.rows.length} className={table.nowrap}>{f.no}</th><td rowSpan={f.rows.length}>{f.what}</td><td rowSpan={f.rows.length}><Mark o={f.outcome} /></td></>}
                  <Cells r={r} />
                </tr>
              )))}</tbody>
          </table>
        </div></details>
        <p className={form.small}>미검증은 이 시험을 아직 마치지 않았다는 뜻입니다. 결함이 없다는 뜻이 아닙니다. 고치기 전의 실패는 다시 재어 통과할 때까지 실패로 보입니다. 통과는 적힌 기준 커밋에서 확인했다는 뜻이고, 그 커밋이 이 서버에 들어 있다는 뜻은 아닙니다.</p>
      </section>
      <section className={page.block} aria-labelledby="test-other">
        <h2 id="test-other">그 밖의 시험</h2>
        {others.length === 0 ? <p>기록이 없습니다.</p> : (
          <details><summary>표로 보기</summary><div className={table.wrap} role="group" aria-label="그 밖의 시험" tabIndex={0}>
            <table className={table.table}>
              <Head first="이름" />
              <tbody>{others.map((r) => <tr key={r.block + r.accelerated}><th scope="row"><code>{r.block}</code></th><td>{OTHERS[r.block] ?? "-"}</td><td><Mark o={r.result} /></td><Cells r={r} /></tr>)}</tbody>
            </table>
          </div></details>
        )}
      </section>
    </>
  );
}
