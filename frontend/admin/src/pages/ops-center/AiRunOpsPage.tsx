import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { Link, useParams } from "react-router";
import { AiRunBadge } from "../../components/ai/AiRunBadge";
import { KpiGrid } from "../../components/ui/KpiGrid";
import { Loading } from "../../components/ui/Loading";
import { StatePage } from "../../components/ui/StatePage";
import { label } from "../../config/codes";
import { AI_AGENT, AI_BUDGET, AI_FAILURE, usd } from "../../lib/aiAdmin";
import { isApiError } from "../../lib/api";
import { errorText } from "../../lib/errors";
import { num } from "../../lib/format";
import { clock, fetchOpsRun, gap, ms, notJoined, REJECTION, STOP, type Call, type RunNode, type RunTree } from "../../lib/opsCenter";
import { Forbidden } from "../MenuPage";
import form from "../../components/ui/Form.module.css";
import page from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";
import { every, RefreshLine } from "./OpsFrame";
import styles from "./OpsCenter.module.css";

// 실행 한 건: 부모와 자식이 언제 무엇을 불렀는지. 질문·답의 글, 도구에 넘긴 값, 이용자는 API가 주지 않는다.
const SECONDS = 2;
/** 회의에 참여하지 못한 도우미는 실패가 아니라 "참여하지 못함"으로 보인다 */
const absent = (r: RunNode) => { const why = notJoined(r.failureCd); return why && `참여하지 못함 (${why})`; };
const callName = (c: Call) => (c.kind === "MODEL" ? `모델 ${c.turn}차례` : `도구 ${c.toolCd}`);

export function AiRunOpsPage() {
  const { runNo = "" } = useParams();
  const [paused, setPaused] = useState(false);
  const q = useQuery({
    queryKey: ["ops", "run", runNo], queryFn: () => fetchOpsRun(runNo),
    refetchInterval: (s) => {
      const v = s.state.data?.value;
      return v && [v.run, ...v.children].every((r) => r.endedAt) ? false : every(SECONDS, paused)(s);
    },
  });
  const back = <Link className={page.back} to="/ops-center/ai">← AI 관제</Link>;
  if (isApiError(q.error) && q.error.status === 403) return <Forbidden />;
  if (isApiError(q.error) && q.error.status === 404) return <StatePage code="404" title="없는 AI 실행입니다" text="번호를 확인하세요. 보관 기간이 지난 기록은 지워집니다." actions={back} />;
  const v = q.data?.value;
  if (!q.data || !v) return <>{back}{q.error || q.data ? <p className={form.alert} role="alert">{q.error ? errorText(q.error) : "지금 읽을 수 없습니다. 기록이 없다는 뜻이 아닙니다."}</p> : <Loading />}</>;
  const { run, children, total } = v, all = [run, ...children], over = all.every((r) => r.endedAt), readAt = q.data.readAt ?? run.acceptedAt;
  const from = run.startedAt ?? run.acceptedAt;
  return (
    <>
      {back}
      <div className={page.head}>
        <h1 className={page.title}>{label(AI_AGENT, run.agentCd)} <AiRunBadge status={run.status} failure={run.failureCd ? { code: run.failureCd } : null} fake={run.fake} /></h1>
        <p className={page.sub}>실행 번호 {run.runNo} · {run.parentRunNo ? <>자식 {run.childSn} (<Link to={`/ops-center/ai/${encodeURIComponent(run.parentRunNo)}`}>부모 실행 보기</Link>)</> : children.length > 0 ? `부모, 자식 ${children.length}개` : "혼자 돈 실행"}</p>
      </div>
      {over ? <p className={page.muted}>끝난 실행이라 다시 묻지 않습니다. 기록을 읽은 때 {clock(readAt)}</p>
        : <RefreshLine seconds={SECONDS} measured={`기록을 DB에서 읽은 때 ${clock(q.data.readAt)}`} stale={q.data.stale} error={!!q.error} note="도는 동안만 다시 묻습니다" paused={paused} onPause={() => setPaused(!paused)} />}
      {(v.turns?.length ?? 0) > 1 && (
        <section className={page.block} aria-labelledby="run-turns">
          <h2 id="run-turns">이어 물은 회차</h2>
          <ol>
            {v.turns!.map((t, i) => (
              <li key={t.runNo} aria-current={t.runNo === run.runNo ? "true" : undefined}>
                {i + 1}회차 · {clock(t.acceptedAt)} · {t.childCnt > 0 && `자식 ${t.childCnt}개 · `}{t.durationMs === null ? "끝나지 않음" : ms(t.durationMs)} <AiRunBadge status={t.status} fake={t.fake} /> {t.runNo === run.runNo ? <b>지금 보는 실행</b> : <Link to={`/ops-center/ai/${encodeURIComponent(t.runNo)}`}>실행 보기</Link>}
              </li>
            ))}
          </ol>
          <p className={form.small}>회차마다 자료를 다시 조회합니다. 앞 회차에서 넘어가는 것은 질문과 답의 짧은 글뿐입니다.</p>
        </section>
      )}
      <section className={page.block} aria-labelledby="run-time">
        <h2 id="run-time">시간{children.length > 0 && " (부모)"}</h2>
        <KpiGrid label="시간" items={[
          { key: "all", label: "전체 실행 시간", value: run.durationMs, format: ms, empty: run.startedAt ? "도는 중" : "시작 안 함", sub: `시작 전 대기 ${ms(run.queueMs)}` },
          { key: "model", label: "모델 호출 시간", value: run.times.modelMs, format: ms, sub: `${num(run.usage.modelCallCnt)}번` },
          { key: "tool", label: "도구 호출 시간", value: run.times.toolMs, format: ms, sub: `${num(run.usage.toolCallCnt)}번` },
          { key: "wait", label: "허가 대기 시간", value: run.times.permitWaitMs, format: ms, sub: "동시 호출 자리를 기다림" },
        ]} />
        <p className={form.small}>끝난 호출만 더했습니다{run.times.openCallCnt > 0 && ` (아직 부르는 중 ${run.times.openCallCnt}개)`}. 호출이 함께 돌거나 저장·검사 시간이 있어 셋의 합과 전체 시간은 같지 않습니다.</p>
      </section>
      <section className={page.block} aria-labelledby="run-cost">
        <h2 id="run-cost">쓴 양</h2>
        <KpiGrid label="쓴 양" items={[
          { key: "model", label: "모델 호출", value: total.modelCallCnt }, { key: "tool", label: "도구 호출", value: total.toolCallCnt },
          { key: "in", label: "입력 토큰", value: total.inputTokens }, { key: "out", label: "출력 토큰", value: total.outputTokens },
          { key: "cost", label: "비용", value: total.costUsd, format: usd, sub: all.some((r) => r.calls.some((c) => c.kind === "MODEL" && !c.usageVerified)) ? "업체가 확인하지 않은 추정 포함" : undefined },
        ]} />
        {children.length > 0 && <p className={form.small}>부모와 자식의 호출을 한 번씩만 더했습니다. 부모만: 모델 {num(run.usage.modelCallCnt)}번, {usd(run.usage.costUsd)}.</p>}
      </section>
      <section className={page.block} aria-labelledby="run-line">
        <h2 id="run-line">호출 순서</h2>
        <RunLanes tree={v} readAt={readAt} />
        {all.map((r, i) => (
          <details key={r.runNo} open={i === 0} className={page.gapTop}>
            <summary>{r === run ? (children.length > 0 ? "부모" : "이 실행") : `자식 ${r.childSn}`} · {label(AI_AGENT, r.agentCd)} · {absent(r) ?? `호출 ${r.calls.length}개 · ${usd(r.usage.costUsd)}`}</summary>
            <Calls r={r} from={from} />
          </details>
        ))}
        {children.length > 0 && <p className={form.small}>참여하지 못한 도우미는 권한이나 쓸 수 있는 설정이 없어 AI를 부르지 않았습니다. 실패가 아니고 비용도 없습니다. 이 구분을 넣기 전의 실행에는 기록이 없어 나오지 않습니다.</p>}
      </section>
      <section className={page.block} aria-labelledby="run-info">
        <h2 id="run-info">설정</h2>
        <dl className={table.dl}>
          <dt>모델</dt><dd>{run.modelNm ?? "-"}</dd><dt>설정 버전</dt><dd>{run.agentVer}</dd><dt>예산 몫</dt><dd>{label(AI_BUDGET, run.budgetCd)}</dd>
          <dt>접수</dt><dd>{clock(run.acceptedAt)}</dd><dt>시작</dt><dd>{clock(run.startedAt)}</dd><dt>끝</dt><dd>{clock(run.endedAt)}</dd>
        </dl>
        <p className={form.small}>질문과 답의 글, 도구에 넘긴 값, 이용자는 이 화면에 나오지 않습니다.</p>
      </section>
    </>
  );
}

type LaneNames = { run: (r: RunNode) => string; call: (c: Call) => string };
const OPS_NAMES: LaneNames = { run: (r) => `${r.childSn ? `자식 ${r.childSn} · ` : ""}${label(AI_AGENT, r.agentCd)}`, call: callName };

/** 부모와 자식이 같은 시각 축에서 무엇을 불렀는지. 운영 회의실에서도 같은 것을 펼친다 */
export function RunLanes({ tree, readAt, names }: { tree: RunTree; readAt: string; names?: LaneNames }) {
  const { run, children } = tree, all = [run, ...children], from = run.startedAt ?? run.acceptedAt;
  const span = Math.max(1, ...all.flatMap((r) => [gap(from, r.endedAt ?? readAt), ...r.calls.map((c) => gap(from, c.endedAt ?? readAt))]));
  return (
    <>
      <ul className={styles.legend}>
        <li><i className={styles.model} />모델</li><li><i className={styles.tool} />도구</li><li><i className={styles.wait} />허가 대기</li><li>가로 전체 {ms(span)}</li>
      </ul>
      <div aria-hidden="true">{all.map((r) => <Lane key={r.runNo} r={r} root={r === run} from={from} span={span} readAt={readAt} names={names ?? OPS_NAMES} />)}</div>
    </>
  );
}

function Lane({ r, root, from, span, readAt, names }: { r: RunNode; root: boolean; from: string; span: number; readAt: string; names: LaneNames }) {
  const pct = (n: number) => `${Math.max(0, Math.min(100, (n / span) * 100))}%`;
  return (
    <div className={`${styles.lane} ${root ? "" : styles.child}`}>
      <p className={styles.laneHead}>{names.run(r)} · {absent(r) ?? (r.durationMs === null ? (r.startedAt ? "도는 중" : "시작 안 함") : ms(r.durationMs))}</p>
      <ul className={styles.bars}>
        {r.calls.map((c) => {
          const at = gap(from, c.startedAt), len = gap(c.startedAt, c.endedAt ?? readAt), wait = c.kind === "MODEL" ? Math.min(c.waitMs, len) : 0;
          return (
            <li key={`${c.kind}${c.sn}`}>
              <span className={styles.barName}>{names.call(c)}</span>
              <span className={styles.track}>
                {wait > 0 && <span className={`${styles.bar} ${styles.wait}`} style={{ left: pct(at), width: pct(wait) }} />}
                <span className={`${styles.bar} ${c.kind === "MODEL" ? styles.model : styles.tool} ${c.endedAt ? "" : styles.open}`} style={{ left: pct(at + wait), width: pct(len - wait) }} />
              </span>
            </li>
          );
        })}
      </ul>
    </div>
  );
}

function result(c: Call): string {
  if (!c.endedAt) return "부르는 중";
  if (c.failureCd) return `${label(AI_FAILURE, c.failureCd)}${c.kind === "MODEL" && c.vendorResult ? ` (${c.vendorResult})` : ""}`;
  if (c.kind === "MODEL") return label(STOP, c.stopCd);
  return c.rejectionCd ? `거절: ${label(REJECTION, c.rejectionCd)}` : `${num(c.resultCnt)}건${c.truncated ? " (잘라서 보냄)" : ""}`;
}

function Calls({ r, from }: { r: RunNode; from: string }) {
  return (
    <div className={table.wrap} role="group" aria-label="호출 목록" tabIndex={0}>
      <table className={table.table}>
        <thead><tr><th scope="col">순서</th><th scope="col">부른 것</th><th scope="col" className={table.num}>시작 뒤</th><th scope="col" className={table.num}>허가 대기</th><th scope="col" className={table.num}>걸린 시간</th><th scope="col" className={table.num}>토큰 (입력 / 출력)</th><th scope="col" className={table.num}>비용</th><th scope="col">결과</th></tr></thead>
        <tbody>
          {r.calls.length === 0 && <tr><td colSpan={8} className={table.empty}>부른 기록이 없습니다.</td></tr>}
          {r.calls.map((c) => (
            <tr key={`${c.kind}${c.sn}`}>
              <td>{c.sn}</td>
              <td>{callName(c)}{c.kind === "MODEL" && c.attempt > 1 && <span className={table.badge}>다시 부름</span>}{c.kind === "TOOL" && <div className={page.muted}>{c.askedBySn !== null && `순서 ${c.askedBySn}의 모델이 부름`}{c.menuCd && ` · 권한 확인 ${c.menuCd}`}</div>}</td>
              <td className={table.num}>{ms(gap(from, c.startedAt))}</td>
              <td className={table.num}>{c.kind === "MODEL" ? ms(c.waitMs) : "-"}</td>
              <td className={table.num}>{c.durationMs === null ? "부르는 중" : ms(c.kind === "MODEL" ? Math.max(0, c.durationMs - c.waitMs) : c.durationMs)}</td>
              <td className={table.num}>{c.kind === "MODEL" ? `${num(c.inputTokens)} / ${num(c.outputTokens)}` : "-"}</td>
              <td className={table.num}>{c.kind === "MODEL" ? <>{usd(c.costUsd)}{!c.usageVerified && <div className={page.muted}>추정</div>}</> : "-"}</td>
              <td>{result(c)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
