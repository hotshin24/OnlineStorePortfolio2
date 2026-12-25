import type { CSSProperties, ReactNode } from "react";
import { faceOf, TEXT } from "../../../config/meetingText";
import { gap, ms, notJoined, type Call, type RunNode, type RunTree } from "../../../lib/opsCenter";
import styles from "./OpsLanes.module.css";

// 회의실 안에서 펼치는 관제의 막대 (관제-1 A). 색은 에이전트, 모양은 하는 일: 모델은 꽉 찬 막대, DB 조회는 낮은 세로줄 막대와 ▼, 차례 대기는 빈 빗금.
// 값과 셈은 관제센터의 막대와 같다. 길이는 실제 시간 그대로이고, 짧은 조회를 길게 그리지 않는다. 관제센터의 화면은 바꾸지 않는다.
const STEPS = [500, 1000, 2000, 5000, 10_000, 15_000, 30_000, 60_000];

/** 둘 이상의 전문 에이전트가 함께 돌던 구간 */
export function together(from: string, children: { startedAt: string | null; endedAt: string | null }[], readAt: string): { from: number; to: number; most: number }[] {
  const marks = children.flatMap((c) => (c.startedAt ? [[gap(from, c.startedAt), 1], [gap(from, c.endedAt ?? readAt), -1]] : [])).sort((a, b) => a[0] - b[0] || a[1] - b[1]);
  const out: { from: number; to: number; most: number }[] = [];
  let n = 0;
  for (const [at, d] of marks) {
    const was = n;
    n += d;
    if (was < 2 && n >= 2) out.push({ from: at, to: at, most: n });
    else if (was >= 2) { const l = out[out.length - 1]; l.to = at; l.most = Math.max(l.most, n); }
  }
  return out.filter((x) => x.to > x.from);
}

export function OpsLanes({ tree, readAt, labels, icon }: { tree: RunTree; readAt: string; labels: Map<string, string>; icon: (agentCd: string) => ReactNode }) {
  const { run, children } = tree, all = [run, ...children], from = run.startedAt ?? run.acceptedAt;
  const span = Math.max(1, ...all.flatMap((r) => [gap(from, r.endedAt ?? readAt), ...r.calls.map((c) => gap(from, c.endedAt ?? readAt))]));
  const step = STEPS.find((x) => span / x <= 8) ?? 120_000, ticks = Array.from({ length: Math.floor(span / step) + 1 }, (_, i) => i * step);
  const pct = (n: number) => `${Math.max(0, Math.min(100, (n / span) * 100))}%`, both = together(from, children, readAt);
  const most = Math.max(0, ...both.map((x) => x.most)), waited = all.some((r) => r.calls.some((c) => c.kind === "MODEL" && c.waitMs > 0));
  return (
    <div className={styles.box}>
      <ul className={styles.legend}>
        <li><i className={styles.model} />AI 모델</li><li><i className={styles.tool} />DB 조회 <b aria-hidden="true">▼</b></li>
        {waited && <li><i className={styles.wait} />모델 호출 차례 대기</li>}
        {most > 1 && <li><i className={styles.both} />동시에 조사한 구간 · 최대 {most}개</li>}
        <li>막대 길이는 실제 시간 · 전체 {ms(span)}</li>
      </ul>
      <div aria-hidden="true" className={styles.chart}>
        <div className={`${styles.row} ${styles.back}`}><span /><div>
          {both.map((x) => <span key={x.from} className={styles.both} style={{ left: pct(x.from), width: pct(x.to - x.from) }} />)}
          {ticks.map((t) => <span key={t} className={styles.line} style={{ left: pct(t) }} />)}
        </div></div>
        {all.map((r) => <Lane key={r.runNo} r={r} root={r === run} at={(c) => gap(from, c.startedAt)} readAt={readAt} pct={pct} label={labels.get(r.agentCd)} icon={icon(r.agentCd)} />)}
        <div className={`${styles.row} ${styles.ticks}`}><span /><div>{ticks.map((t) => <span key={t} style={{ left: pct(t) }}>{t / 1000}초</span>)}</div></div>
      </div>
    </div>
  );
}

function Lane({ r, root, at, readAt, pct, label, icon }: { r: RunNode; root: boolean; at: (c: Call) => number; readAt: string; pct: (n: number) => string; label?: string; icon: ReactNode }) {
  const f = faceOf(r.agentCd, r.agentCd), why = notJoined(r.failureCd);
  return (
    <div className={`${styles.lane} ${root ? styles.root : ""}`} style={{ "--c": f.color, "--ink": f.ink } as CSSProperties}>
      <p>{icon}{f.name} · {why ? `참여하지 않음 (${why})` : [label, r.durationMs === null ? (r.startedAt ? "진행 중" : "시작 전") : ms(r.durationMs)].filter(Boolean).join(" · ")}</p>
      {r.calls.map((c) => {
        const s = at(c), len = gap(c.startedAt, c.endedAt ?? readAt), wait = c.kind === "MODEL" ? Math.min(c.waitMs, len) : 0;
        return (
          <div key={`${c.kind}${c.sn}`} className={styles.row}>
            <span>{c.kind === "MODEL" ? TEXT.call.model(c.turn) : TEXT.call.tool(c.toolCd)}</span>
            <div className={styles.track}>
              {wait > 0 && <span className={`${styles.bar} ${styles.wait}`} style={{ left: pct(s), width: pct(wait) }} />}
              <span className={`${styles.bar} ${c.kind === "MODEL" ? styles.model : styles.tool} ${c.endedAt ? "" : styles.open}`} style={{ left: pct(s + wait), width: pct(len - wait) }} data-ms={len - wait} />
              {c.kind === "TOOL" && <b className={styles.mark} style={{ left: pct(s) }}><i>▼</i>{ms(len)}</b>}
            </div>
          </div>
        );
      })}
    </div>
  );
}
