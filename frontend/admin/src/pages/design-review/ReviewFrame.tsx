import type { ReactNode } from "react";
import { KpiGrid } from "../../components/ui/KpiGrid";
import { LinkTabs } from "../../components/ui/LinkTabs";
import { Loading } from "../../components/ui/Loading";
import { AGENT, useAgents } from "../../lib/ai";
import { isApiError } from "../../lib/api";
import { commit8, DESIGN_STATUS, FOUND_BY, RESULT, SIDE, useReviewScreens, type Counts, type DesignStatus, type Evidence, type FoundBy, type Head, type Result, type ScreenCd } from "../../lib/designReview";
import { errorText } from "../../lib/errors";
import { num, shortDateTime } from "../../lib/format";
import { useMe } from "../../lib/session";
import { Forbidden } from "../MenuPage";
import form from "../../components/ui/Form.module.css";
import page from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";
import own from "./DesignReview.module.css";

// 설계·아키텍처 검토 화면의 공통 틀 (13번). 읽기만 하는 화면이다: 고치기, 실행, 적용 단추를 두지 않는다.
const TABS: [ScreenCd, string, string][] = [["SUMMARY", "/design-review", "전체"], ["FINDINGS", "/design-review/findings", "결함과 권고"], ["COMPARE", "/design-review/compare", "정합성 비교"], ["HISTORY", "/design-review/history", "이력"], ["IMPACT", "/design-review/impact", "영향도"]];

/** 어느 커밋을, 어디서, 언제, 무엇까지 검토했나 (사용자 조건: 커밋, 검증 환경, 검증 시각, 대상 범위, 미검증 상태) */
function HeadLine({ head }: { head: Head }) {
  const { run, serverCommit } = head;
  if (!run) return null;
  const old = serverCommit != null && commit8(serverCommit) !== commit8(run.commit);
  return (
    <>
      <dl className={table.dl} aria-label="검토의 기준">
        <dt>기준 커밋</dt><dd><code>{commit8(run.commit)}</code></dd>
        <dt>검증한 때</dt><dd>{shortDateTime(run.endedAt)}</dd>
        <dt>검증 환경</dt><dd>{run.environment ?? "적혀 있지 않음"}</dd>
        <dt>대상 범위</dt><dd>테이블 {run.scope.tableCnt == null ? "수를 재지 못함" : `${num(run.scope.tableCnt)}개`}{run.scope.phases.length > 0 && ` · ${run.scope.phases.join("·")}차`}{run.scope.notComparedWhy && <><br />{run.scope.notComparedWhy}</>}</dd>
        <dt>끝까지 돌았나</dt><dd>{run.status === "DONE" ? "예" : <b>{run.status === "PARTIAL" ? "일부 검사가 돌지 못함" : "돌지 못함"}</b>}</dd>
      </dl>
      {serverCommit == null && <p className={form.notice} role="note">지금 서버의 커밋을 알 수 없어, 이 결과가 지금 코드의 것인지 확인할 수 없습니다.</p>}
      {old && <p className={form.notice} role="note">지금 서버({commit8(serverCommit)})와 다른 커밋의 결과입니다. 그 뒤에 바뀐 것은 반영되지 않았습니다.</p>}
      <p className={form.small}>검사하지 않은 것은 문제가 없다는 뜻이 아닙니다. "맞음"은 이 검사가 본 것 가운데 어긋난 것이 없었다는 뜻이고, 설계가 안전하다는 뜻이 아닙니다.</p>
    </>
  );
}

export function ReviewFrame({ screen, q, title, children }: { screen: ScreenCd; q: { data?: Head; error: unknown }; title?: ReactNode; children: ReactNode }) {
  const { data: me } = useMe();
  const screens = useReviewScreens(me);
  const askable = useAgents().some((a) => a.agentCd === AGENT.DESIGN_DOC);
  if (me && !me.superAdmin) return <Forbidden />;
  const state = screens.data?.screens;
  const off = import.meta.env.VITE_DESIGN_REVIEW !== "on" || isApiError(screens.error) && screens.error.status === 404 || state?.[screen] === "OFF";
  if (isApiError(screens.error) && screens.error.status === 403) return <Forbidden />;
  return (
    <>
      {title ?? <h1 className={page.title}>설계·아키텍처 검토</h1>}
      {!off && state && <LinkTabs label="설계 검토" tabs={[...TABS.filter(([cd]) => (state[cd] ?? "OFF") !== "OFF").map(([cd, to, text]) => ({ to, text: state[cd] === "TRIAL" ? `${text} (시험용)` : text })), ...(askable ? [{ to: "/ai/docs", text: "묻기" }] : [])]} />}
      {off ? <p className={form.notice} role="note">이 서버에서는 이 화면을 켜지 않았습니다.</p>
        : screens.error ? <p className={form.alert} role="alert">{errorText(screens.error)}</p>
        : q.error ? <p className={form.alert} role="alert">{errorText(q.error)}</p>
        : !state || !q.data ? <Loading />
        : <>
          {state[screen] === "TRIAL" && <p className={form.alert} role="note">시험용 화면입니다. 이 화면의 자료를 만드는 검사는 아직 시험을 마치지 않았습니다.</p>}
          {q.data.rejectedWhy && <p className={form.alert} role="alert">가장 새로운 결과 파일을 쓰지 못했습니다: {q.data.rejectedWhy}{q.data.run && " 아래는 그 앞의 결과입니다."}</p>}
          {q.data.run ? <><HeadLine head={q.data} />{children}</> : <p className={form.notice} role="note">검토한 결과가 아직 없습니다. 문제가 없다는 뜻이 아닙니다.</p>}
        </>}
    </>
  );
}

export const ResultBadge = ({ r }: { r: Result }) => <span className={r === "MISMATCH" || r === "ERROR" ? table.badgeStrong : table.badge}>{RESULT[r]}</span>;
export const StatusBadge = ({ s }: { s: DesignStatus }) => <span className={table.badge}>{DESIGN_STATUS[s]}</span>;
export const FoundByBadge = ({ f }: { f: FoundBy }) => <span className={table.badge}>{FOUND_BY[f]}</span>;
/** 수. 없으면 0이 아니라 "재지 못함" */
export const Cnt = ({ n }: { n: number | null | undefined }) => n === null || n === undefined ? <span className={page.muted}>재지 못함</span> : <>{num(n)}</>;

/** 근거: 자리와 그때의 값만 글로 보인다. 파일을 열거나 내려받지 않는다 */
export function EvidenceList({ list }: { list: Evidence[] }) {
  if (list.length === 0) return <span className={page.muted}>근거의 자리가 적혀 있지 않음</span>;
  return (
    <ul>
      {list.map((e, i) => <li key={i}>{e.side && `${SIDE[e.side]} `}<code>{e.path}{e.line != null && `:${e.line}`}</code>{e.commit && ` · ${commit8(e.commit)}`}{e.value && <> · 값 <code>{e.value}</code></>}</li>)}
    </ul>
  );
}

/** 결과마다의 수. 기계 검증과 AI의 의견을 더하지 않고, 돌지 못한 것과 검사하지 않은 것을 맞음으로 세지 않는다 */
export function CountGrid({ label, counts, ai }: { label: string; counts: Counts; ai?: number | null }) {
  const one = (r: Result, sub?: string) => ({ key: r, label: RESULT[r], value: counts[r], empty: "재지 못함", sub });
  return <KpiGrid label={label} items={[one("MISMATCH", "기계 검증이 찾음"), one("ERROR"), one("NOT_CHECKED"), one("KNOWN"), one("MATCH"), ...(ai !== undefined ? [{ key: "AI", label: "AI의 의견", value: ai, empty: "재지 못함", sub: "확인 전. 앞의 수에 더하지 않음" }] : [])]} />;
}

/** 넓으면 안에서 옆으로 굴리는 표 */
export function ReviewTable({ label, head, empty, children }: { label: string; head: string[]; empty?: string; children: ReactNode[] }) {
  return (
    <div className={table.wrap} role="group" aria-label={label} tabIndex={0}>
      <table className={`${table.table} ${own.fit}`}>
        <thead><tr>{head.map((h) => <th key={h} scope="col">{h}</th>)}</tr></thead>
        <tbody>{children.length > 0 ? children : <tr><td colSpan={head.length} className={table.empty}>{empty ?? "보일 것이 없습니다."}</td></tr>}</tbody>
      </table>
    </div>
  );
}
