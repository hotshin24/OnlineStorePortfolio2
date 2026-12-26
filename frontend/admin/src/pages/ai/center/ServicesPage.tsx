import { useQuery } from "@tanstack/react-query";
import { Link } from "react-router";
import { ServiceIcon } from "../../../components/ai/ServiceIcon";
import { Loading } from "../../../components/ui/Loading";
import { StaleNote } from "../../../components/ui/Panel";
import { AI_SERVICES, MEETING_AGENTS, type AiService } from "../../../config/aiCenter";
import { label } from "../../../config/codes";
import { AGENT, useAgents } from "../../../lib/ai";
import { fetchAiUsage, fetchServices, fetchVerifications, STOP_REASON, type ServiceState, type Verification, type VerifyState } from "../../../lib/aiAdmin";
import { daysAgo, num } from "../../../lib/format";
import { canOps, clock, fetchOpsAi } from "../../../lib/opsCenter";
import { useMe } from "../../../lib/session";
import form from "../../../components/ui/Form.module.css";
import page from "../../../components/ui/Page.module.css";
import styles from "./Services.module.css";

// AI 서비스 15개의 상태와 바로가기 (읽기 전용). 운영 상태, 검증 상태, 현재 실행 상태는 서로 다른 물음이라 따로 보인다.
// 상태는 서버가 준 것만 적는다. 읽지 못했으면 "중지"가 아니라 "확인 불가"다. 설정을 바꾸는 단추는 없다.
const VERIFY: Record<VerifyState, [string, string]> = {
  VERIFIED_REAL: ["✓✓", "검증 완료 (실제 AI)"], VERIFIED_TEST: ["✓", "검증 완료 (테스트 모델)"], RECHECK: ["↻", "재검증 대기"], UNVERIFIED: ["!", "미검증"],
};
/** 조회는 되었는데 기록이 없는 서비스는 확인 불가가 아니라 미검증이다 */
const NOT_LISTED = (agentCd: string): Verification => ({ agentCd, state: "UNVERIFIED", agentVer: null, commit: null, modelNm: null, promptVer: null, fake: null, result: null, verifiedDt: null, verifiedBy: null, unverifiedItems: [], limits: [], recheckReason: null });
const OPEN_PARTS: Record<string, string> = { SIZE_HELPER: "치수 계산 기능은 계속 제공됩니다.", BUSINESS_SIMULATOR: "할인 계산 기능은 계속 제공됩니다." };

export function ServicesPage() {
  const { data: me } = useMe(), ops = canOps(me), agents = useAgents();
  const states = useQuery({ queryKey: ["aiServices"], queryFn: fetchServices, refetchInterval: 30_000 });
  const verified = useQuery({ queryKey: ["aiVerifications"], queryFn: fetchVerifications, refetchInterval: 60_000 });
  const usage = useQuery({ queryKey: ["aiUsage", daysAgo(6), daysAgo(0)], queryFn: () => fetchAiUsage(daysAgo(6), daysAgo(0)) });
  const today = useQuery({ queryKey: ["aiUsage", daysAgo(0), daysAgo(0)], queryFn: () => fetchAiUsage(daysAgo(0), daysAgo(0)), refetchInterval: 30_000 });
  // 운영 상태(running)는 예산을 빼고 센 값이다. 오늘 예산이 다 되면 새 요청이 거절되므로 따로 적는다
  const spent = (use: string) => !!today.data?.budgets.some((b) => (b.code === "TOTAL" || b.code === use) && b.remainingUsd <= 0);
  const now = useQuery({ queryKey: ["ops", "ai"], queryFn: fetchOpsAi, enabled: ops, refetchInterval: 5000 });
  const list = states.data?.services, meeting = agents.some((a) => a.agentCd === AGENT.MEETING);
  const card = (s: AiService, group: string) => {
    const st = list?.find((x) => x.agentCd === s.agentCd), v = verified.data?.items.find((x) => x.agentCd === s.agentCd) ?? (verified.data ? NOT_LISTED(s.agentCd) : undefined), active = now.data?.runs.value?.active;
    const cnt = usage.data ? (usage.data.agents.find((a) => a.agentCd === s.agentCd)?.runCnt ?? 0) : null;
    return <Service key={s.agentCd} s={s} st={st} v={v} running={active ? active.filter((r) => r.agentCd === s.agentCd && r.status === "RUNNING").length : null} cnt={cnt} customer={group === "고객 화면"} spent={spent(group === "고객 화면" ? "CUSTOMER" : group === "시험" ? "TEST" : "ADMIN")} meeting={meeting} />;
  };
  return (
    <>
      <div className={styles.head}>
        <div>
          <h1 className={page.title}>AI 서비스</h1>
          <p className={page.muted}>고객, 관리자, 시험용 AI 서비스의 상태를 확인하고 해당 화면으로 이동합니다. 설정 변경은 제공하지 않습니다.</p>
        </div>
        {meeting && <Link className={styles.enter} to="/ai/meeting">회의실 입장</Link>}
        {ops && <Link className={styles.line} to="/ops-center/ai">AI 실행 관제</Link>}
      </div>
      {states.isPending ? <Loading /> : (
        <p className={styles.sum} role="status">
          {list ? <>운영 중 <b>{num(list.filter((x) => x.running).length)}</b> · 중지 <b>{num(list.filter((x) => !x.running).length)}</b> · 서버 확인 시각 {clock(states.data!.readAt)}</>
            : states.error ? "서비스 운영 상태를 불러오지 못했습니다. 중지를 뜻하지 않습니다." : "이 서버는 서비스 운영 상태를 제공하지 않아 '확인 불가'로 표시합니다."}
        </p>
      )}
      <StaleNote q={states} /><StaleNote q={verified} />
      {["MODEL_OFF", "SPEND_LIMIT"].filter((r) => list?.length && list.every((x) => x.reasons.includes(r))).map((r) => <p key={r} className={form.notice} role="note">전체 서비스가 신규 요청을 받지 않습니다: {label(STOP_REASON, r)}</p>)}
      <dl className={styles.how}>
        <div><dt>운영 상태</dt><dd>신규 요청을 받고 있는지 여부. 서버 설정값 기준이며 개인 권한은 반영하지 않음</dd></div>
        <div><dt>검증 상태</dt><dd>개발에 참여하지 않은 담당자의 독립 검증 결과. 테스트 모델과 실제 AI를 구분하며, 미검증은 검증 기록이 없거나 기준을 통과하지 못한 상태</dd></div>
        <div><dt>현재 실행</dt><dd>지금 처리 중인 요청 수</dd></div>
        <div><dt>확인 불가</dt><dd>서버에서 상태를 불러오지 못한 경우에만 표시하며, 중지나 미검증을 뜻하지 않음</dd></div>
      </dl>
      <p className={styles.fake} role="note">테스트 모델은 외부 AI를 호출하지 않는 시험용 응답입니다.</p>
      {AI_SERVICES.map((g) => (
        <section key={g.title} className={styles.group} aria-labelledby={`sv-${g.items[0].agentCd}`}>
          <h2 id={`sv-${g.items[0].agentCd}`}>{g.title} <small>{g.items.length}개</small></h2>
          <ul>{g.items.map((s) => card(s, g.title))}</ul>
        </section>
      ))}
    </>
  );
}

function Service({ s, st, v, running, cnt, customer, spent, meeting }: { s: AiService; st?: ServiceState; v?: Verification; running: number | null; cnt: number | null; customer: boolean; spent: boolean; meeting: boolean }) {
  const inMeeting = MEETING_AGENTS.includes(s.agentCd) && s.agentCd !== AGENT.MEETING, enter = s.agentCd === AGENT.MEETING;
  const done = v?.state.startsWith("VERIFIED"), paused = !!st && !st.running && done;   // 중지된 서비스는 "검증 완료"로 적지 않는다 (사용 중인 것으로 읽힌다)
  const [mark, text] = !v ? ["?", "확인 불가"] : paused ? ["–", "검증 기록 있음 (중지 상태)"] : VERIFY[v.state];
  return (
    <li className={`${styles.card} ${st?.running ? styles.on : ""}`}>
      <div className={styles.name}>
        <ServiceIcon name={s.icon} />
        <h3>{s.name}{s.en && <small lang="en">{s.en}</small>}</h3>
      </div>
      <dl className={styles.states}>
        <div><dt>운영 상태</dt><dd className={!st ? styles.unknown : st.running ? (spent ? styles.spent : styles.run) : styles.stop}>{!st ? "? 확인 불가" : st.running ? `● 운영 중${spent ? " · 오늘 예산 소진" : ""}` : "❚❚ 중지"}</dd></div>
        <div><dt>검증 상태</dt><dd className={v && !paused ? styles[v.state] : styles.unknown}>{mark} {text}</dd></div>
        <div><dt>현재 실행</dt><dd>{running === null ? "? 확인 불가" : running > 0 ? <b>▶ {num(running)}건 처리 중</b> : "대기 중"}</dd></div>
      </dl>
      {st?.running && spent && <p className={styles.why}>오늘 예산이 소진되어 신규 요청이 거절됩니다. 예산은 다음 날 초기화됩니다.</p>}
      {st && !st.running && <p className={styles.why}>중지 사유: {st.reasons.length ? st.reasons.map((r) => label(STOP_REASON, r)).join(", ") : "확인 불가"}</p>}
      {st && !st.running && OPEN_PARTS[s.agentCd] && <p className={styles.inside}>{OPEN_PARTS[s.agentCd]}</p>}
      {inMeeting && (st && !st.running && st.worksInMeeting ? <p className={styles.inside}><b>HACDS에서 사용 가능</b> 단독 실행은 중지되었으나 운영 회의실에서는 참여 에이전트로 동작합니다.</p>
        : st?.worksInMeeting === false ? <p className={styles.inside}>HACDS 운영 회의실에서도 현재 사용할 수 없습니다.</p> : <p className={styles.inside}>HACDS 운영 회의실의 참여 에이전트입니다.</p>)}
      <p className={styles.place}>연동 기능: {s.place}</p>
      {customer && <p className={styles.place}>쇼핑몰 노출 여부는 쇼핑몰 배포 설정에 따르며 이 화면에서 확인할 수 없습니다.</p>}
      {v && (v.state !== "UNVERIFIED" || v.result || v.unverifiedItems.length > 0 || v.limits.length > 0) && <Detail v={v} />}
      <footer>
        <Link to={`/ai/runs?agentCd=${s.agentCd}`}>실행 이력{cnt === null ? "" : ` ${num(cnt)}건`}</Link>
        {s.to && (!enter || meeting) && <Link to={s.to} aria-label={`${s.name} ${s.go ?? "서비스 바로가기"}`}>{s.go ?? "서비스 바로가기"} ›</Link>}
      </footer>
    </li>
  );
}

function Detail({ v }: { v: Verification }) {
  const rows: [string, string | null][] = [["검증 모델", v.fake === null ? null : `${v.fake ? "테스트 모델" : "실제 AI"}${v.modelNm ? ` (${v.modelNm})` : ""}`], ["대상 버전", v.agentVer === null ? null : String(v.agentVer)], ["대상 커밋", v.commit && v.commit.slice(0, 9)],
    ["프롬프트 버전", v.promptVer === null ? null : String(v.promptVer)], ["검증 결과", v.result], ["검증 일시", v.verifiedDt], ["담당자", v.verifiedBy], ["재검증 사유", v.recheckReason]];
  return (
    <details className={styles.detail}>
      <summary>검증 내역</summary>
      <dl>
        {rows.map(([k, x]) => x && <div key={k}><dt>{k}</dt><dd>{x}</dd></div>)}
        <div><dt>미검증 항목</dt><dd>{v.unverifiedItems.length ? v.unverifiedItems.join(", ") : "기록 없음"}</dd></div>
        <div><dt>제한 사항</dt><dd>{v.limits.length ? v.limits.join(", ") : "기록 없음"}</dd></div>
      </dl>
    </details>
  );
}
