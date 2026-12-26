import type { CSSProperties } from "react";
import { faceOf } from "../../config/meetingText";
import { label } from "../../config/codes";
import { AI_RUN_STATUS } from "../../lib/aiAdmin";
import { clock, gap, ms, notJoined, type RunNode, type RunTree } from "../../lib/opsCenter";
import { failedText, together } from "../../pages/ai/meeting/OpsLanes";
import { ServiceIcon } from "./ServiceIcon";
import form from "../ui/Form.module.css";
import styles from "./BriefLanes.module.css";

// 에이전트마다 한 줄 (AI관제-1 A, 2 A): 색은 에이전트, 모양은 하는 일. 회의실의 막대(OpsLanes)와 같은 값과 셈이고, 호출마다의 줄은 실행 상세에 있다.
// 길이는 서버가 적은 시각 그대로다. 기록에 없는 것은 그리지 않고, 진행률도 만들지 않는다.
const shown = (r: RunNode) => faceOf(r.agentCd, r.agentCd);
const did = (r: RunNode) => `모델 ${r.usage.modelCallCnt} · 조회 ${r.usage.toolCallCnt}`;
const took = (r: RunNode) => (notJoined(r.failureCd) ? `참여하지 않음 (${notJoined(r.failureCd)})` : r.durationMs != null ? ms(r.durationMs) : r.startedAt ? "진행 중" : "시작 전");

/** @param dense 줄 끝에 상태와 부른 수를 붙인다 (관제 현황) */
export function BriefLanes({ tree, readAt, dense, large }: { tree: RunTree; /** 읽은 때. 없으면 끝나지 않은 막대의 길이를 알 수 없어 시작만 그린다 */ readAt: string | null; dense?: boolean; /** 통합 대시보드의 큰 막대 */ large?: boolean }) {
  const { run, children } = tree, all = [run, ...children], from = all.map((r) => r.startedAt).filter((at): at is string => !!at).sort()[0];
  if (!from) return <p>아직 실제로 시작한 실행이 없어 타임라인을 표시하지 않습니다.</p>;
  const span = Math.max(1, ...all.map((r) => Math.max(...[r.startedAt && (r.endedAt ?? readAt ?? r.startedAt), ...r.calls.map((c) => c.endedAt ?? readAt ?? c.startedAt)].map((x) => (x ? gap(from, x) : 0)))));
  const pct = (n: number) => `${Math.max(0, Math.min(100, (n / span) * 100))}%`, both = readAt || children.every((c) => !c.startedAt || c.endedAt) ? together(from, children, readAt ?? from) : [], most = Math.max(0, ...both.map((x) => x.most));
  const calls = all.flatMap((r) => r.calls);
  return (
    <figure className={`${styles.box} ${dense ? styles.dense : ""} ${large ? styles.large : ""}`}>
      <div className={styles.chart} aria-hidden="true">
        <div className={`${styles.row} ${styles.back}`}><span /><div>{both.map((x) => <i key={x.from} className={styles.both} style={{ left: pct(x.from), width: pct(x.to - x.from) }} />)}</div>{dense && <span />}</div>
        {all.map((r) => {
          const f = shown(r);
          return (
            <div key={r.runNo} className={styles.row} style={{ "--c": f.color, "--ink": f.ink } as CSSProperties}>
              <span className={styles.name}><ServiceIcon name={f.icon} /><b>{f.name.replace(" 에이전트", "")}</b></span>
              <div className={styles.track}>
                {r.startedAt && !r.calls.length && !notJoined(r.failureCd) && <i className={styles.idle} style={{ left: pct(gap(from, r.startedAt)), width: pct(gap(r.startedAt, r.endedAt ?? readAt ?? r.startedAt)) }} />}
                {r.calls.map((c) => {
                  const at = gap(from, c.startedAt), len = gap(c.startedAt, c.endedAt ?? readAt ?? c.startedAt), bad = failedText(c);
                  return (
                    <span key={`${c.kind}${c.sn}`}>
                      <i className={`${c.kind === "MODEL" ? styles.model : styles.tool} ${c.endedAt ? "" : styles.open} ${bad ? styles.failed : ""}`} style={{ left: pct(at), width: pct(len) }} />
                      {(c.kind === "TOOL" || bad) && <em style={{ left: pct(at) }}>{bad ? "✕" : "▼"}</em>}
                    </span>
                  );
                })}
              </div>
              {dense && <span className={styles.did}><b>{notJoined(r.failureCd) ? "참여하지 않음" : label(AI_RUN_STATUS, r.status)}</b><small>{did(r)} · {took(r)}</small></span>}
            </div>
          );
        })}
      </div>
      <figcaption>
        <p>실제 시작 {clock(from)} · {run.endedAt ? `종료 ${clock(run.endedAt)}` : readAt ? `조회 ${clock(readAt)} 기준` : "종료 시각 미수신"}</p>
        <ul className={styles.legend}>
          <li><i className={styles.model} />AI 모델</li><li><i className={styles.tool} />▼ DB 조회</li>
          {calls.some((c) => c.kind === "MODEL" && c.waitMs > 0) && <li>대기 시간은 합계만 제공되어 구간 위치를 표시하지 않습니다.</li>}
          {calls.some(failedText) && <li><i className={`${styles.model} ${styles.failed}`} />✕ 실패</li>}
          {most > 1 && <li><i className={styles.both} />동시 실행 구간 · 최대 {most}개</li>}
          {!readAt && all.some((r) => r.startedAt && !r.endedAt) && <li>기준 시각을 받지 못해 진행 중인 구간은 시작 지점만 표시</li>}
          <li>전체 {ms(span)} · 막대 길이는 실제 소요 시간</li>
        </ul>
      </figcaption>
      <ul className={form.srOnly}>
        {all.map((r) => <li key={r.runNo}>{shown(r).name}: {r.startedAt ? `${clock(r.startedAt)} 시작, ` : ""}{took(r)}, {did(r)}{r.calls.some(failedText) ? ", 실패한 호출 있음" : ""}</li>)}
      </ul>
    </figure>
  );
}
