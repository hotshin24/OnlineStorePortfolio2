import { StackBars } from "../../components/ui/StackBars";
import { KpiGrid } from "../../components/ui/KpiGrid";
import { DonutChart } from "../../components/ui/DonutChart";
import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { Link, useSearchParams } from "react-router";
import { BATCH_RUN_STATUS, label, RECON_RUN_STATUS, STOCK_EXCEPTION_TYPE } from "../../config/codes";
import { num, shortDateTime } from "../../lib/format";
import { ago, CHECK_STATUS, clock, DOMAIN, fetchOpsIntegrity, SHOWN, shown, WHY, type CheckStatus, type OpsIntegrity, type Rule, type Shown } from "../../lib/opsCenter";
import form from "../../components/ui/Form.module.css";
import page from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";
import { every, OpsFrame, RefreshLine, Unread } from "./OpsFrame";
import styles from "./OpsCenter.module.css";

// 관제센터 무결성 탭. 검증은 매일 배치가 하고 여기는 마지막 결과만 본다. 돌지 않은 것과 만들지 않은 것을 정상으로 보이지 않는다.
const SECONDS = 30;
const MARK: Record<CheckStatus, string> = { DEFECT: "●", UNVERIFIED: "○", KNOWN_EXCEPTION: "◐", NORMAL: "✓" };
const SHOWN_MARK: Record<Shown, string> = { PASS: "✓", VIOLATION: "●", KNOWN: "◐", FAILED: "✕", OUTDATED: "◷", NOT_RUN: "○", NOT_BUILT: "–" };
const SCREEN: Record<string, [string, string]> = {
  ORDERS: ["주문", "/orders"], PAYMENT_EXCEPTIONS: ["결제 예외 처리함", "/payment-exceptions"], REFUNDS: ["환불 요청", "/refund-requests"], SHIPMENTS: ["출고", "/shipments"], STOCKS: ["재고", "/stocks"],
  STOCK_EXCEPTIONS: ["재고 예외", "/stock-exceptions"], STYLES: ["상품", "/products"], PRICE_REQUESTS: ["가격 변경", "/products/price-changes"], BATCHES: ["배치", "/batches"],
};

function Status({ s }: { s: CheckStatus }) {
  return <span className={s === "DEFECT" ? table.badgeStrong : table.badge}><span aria-hidden="true">{MARK[s]} </span>{label(CHECK_STATUS, s)}</span>;
}

export function IntegrityOpsPage() {
  const [paused, setPaused] = useState(false);
  const q = useQuery({ queryKey: ["ops", "integrity"], queryFn: fetchOpsIntegrity, refetchInterval: every(SECONDS, paused) });
  const d = q.data;
  return (
    <OpsFrame q={q}>
      {d && (
        <>
          <RefreshLine seconds={SECONDS} measured={`마지막 결과를 DB에서 읽은 때 ${clock(d.readAt)} · 규칙을 확인한 때는 아래 표`} stale={d.stale} error={!!q.error} note="검증은 매일 새벽에 돌고, 이 화면은 마지막 결과만 보입니다" paused={paused} onPause={() => setPaused(!paused)} />
          {d.value && d.readAt ? <Body v={d.value} now={d.readAt} /> : <Unread />}
        </>
      )}
    </OpsFrame>
  );
}

function Body({ v, now }: { v: OpsIntegrity; now: string }) {
  const [sp, setSp] = useSearchParams();
  const sum = (k: "defectCnt" | "unverifiedCnt" | "notRunCnt" | "failedCnt" | "outdatedCnt" | "notBuiltCnt" | "knownExceptionCnt" | "normalCnt") => v.domains.reduce((a, x) => a + x[k], 0);
  const built = sum("defectCnt") + sum("unverifiedCnt") + sum("knownExceptionCnt") + sum("normalCnt");
  const domain = v.domains.find((x) => x.domain === sp.get("domain")), status = sp.get("status");
  const rules = (domain ? [domain] : v.domains).flatMap((x) => x.rules).filter((r) => !status || shown(r) === status);
  const pick = (k: string, to: string | null) => setSp((p) => {
    if (to == null || p.get(k) === to) p.delete(k);
    else p.set(k, to);
    return p;
  }, { replace: true });
  const types = [...new Set(v.stockExceptions.map((e) => e.typeCd))];
  const cnt = (t: string, f: (s: string) => boolean) => v.stockExceptions.filter((e) => e.typeCd === t && f(e.statusCd)).reduce((a, e) => a + e.cnt, 0);
  return (
    <>

      <section className={page.block} aria-labelledby="it-summary">
        <h2 id="it-summary">검증 결과 요약</h2>
        <KpiGrid colored label="무결성 검증 현황" items={[
          { key: "passed", color: "green", label: "통과", value: sum("normalCnt"), unit: "개" },
          { key: "defect", color: "orange", label: "위반", value: sum("defectCnt"), unit: "개" },
          { key: "unverified", color: "amber", label: "미검증", value: sum("unverifiedCnt"), unit: "개", sub: "실패·오래된 결과·아직 돌지 않음" },
          { key: "candidate", color: "gray", label: "미구현 후보", value: sum("notBuiltCnt"), unit: "개", sub: "검증 대상 규칙 수에서 제외" },
        ]} />
        <div className={styles.primary}><h3>도메인별 검증 상태</h3><StackBars label="도메인별 검증 상태" unit="개" empty="검증 도메인 자료 없음" bars={[...v.domains].sort((a, b) => b.defectCnt - a.defectCnt).map((x) => ({ key: x.domain, name: label(DOMAIN, x.domain), parts: [
          { name: '통과', color: 'var(--c-ink-3)', value: x.normalCnt }, { name: '위반', color: 'var(--c-ink-2)', value: x.defectCnt }, { name: '정상 예외', color: 'var(--c-ink-1)', value: x.knownExceptionCnt }, { name: '미검증', color: 'var(--c-ink-4)', value: x.unverifiedCnt },
        ] }))} /></div>
        <details><summary>전체 구성비 보기</summary>{built > 0 ? <DonutChart title="정해 둔 규칙의 결과 구성비" totalLabel="규칙" format={(v) => `${num(v)}개`} parts={[
          { label: "통과", color: "var(--c-ink-3)", value: sum("normalCnt") }, { label: "위반", color: "var(--c-ink-2)", value: sum("defectCnt") },
          { label: "정상 예외", color: "var(--c-ink-1)", value: sum("knownExceptionCnt") }, { label: "미검증", color: "var(--c-ink-4)", value: sum("unverifiedCnt") },
        ]} /> : <p>정해 둔 검증 규칙이 없어 구성비를 계산하지 않습니다.</p>}</details>
      </section>
      <p className={form.notice} role="note">
        <strong>정해 둔 규칙 {num(built)}개 가운데 {num(sum("normalCnt"))}개 통과</strong>
        위반 {num(sum("defectCnt"))} · 정상 예외 {num(sum("knownExceptionCnt"))} · 실패 {num(sum("failedCnt"))} · 오래된 결과 {num(sum("outdatedCnt"))} · 아직 돌지 않음 {num(sum("notRunCnt"))}. 이와 별도로 필요하지만 아직 만들지 않은 후보 규칙이 {num(sum("notBuiltCnt"))}개 있습니다. 모두 통과해도 돈과 재고가 맞는다는 뜻은 아닙니다.
      </p>
      <section className={page.block} aria-labelledby="it-domain">
        <h2 id="it-domain">도메인</h2>
        <ul className={styles.domains}>
          {v.domains.map((x) => (
            <li key={x.domain}>
              <button type="button" className={styles.domain} aria-pressed={domain === x} onClick={() => pick("domain", x.domain)}>
                <b>{label(DOMAIN, x.domain)}</b>
                <span><Status s={x.status} /></span>
                {x.why === "NO_RULE" ? <span>검증하는 규칙이 아직 없음</span> : <span>{([["위반", x.defectCnt], ["정상 예외", x.knownExceptionCnt], ["실패", x.failedCnt], ["오래된 결과", x.outdatedCnt], ["아직 돌지 않음", x.notRunCnt], ["아직 만들지 않음", x.notBuiltCnt]] as [string, number][]).filter(([, n]) => n > 0).map(([k, n]) => `${k} ${n} · `).join("")}통과 {x.normalCnt}</span>}
                {!!x.reconUnverifiedCnt && <span>끝나지 않은 재고 대사 {x.reconUnverifiedCnt}개</span>}
                {x.jobFailed && !x.reconUnverifiedCnt && <span>재고 대사 작업의 마지막 실행이 성공이 아님</span>}
                {!!x.openExceptionCnt && <span>확인 중인 재고 예외 {num(x.openExceptionCnt)}건</span>}
              </button>
            </li>
          ))}
        </ul>
      </section>
      <section className={page.block} aria-labelledby="it-rule">
        <h2 id="it-rule">규칙 · {domain ? label(DOMAIN, domain.domain) : "전체"}</h2>
        <div className={styles.filter} role="group" aria-label="상태로 거르기">
          {[["", "전부"], ...SHOWN].map(([c, n]) => <button key={c} type="button" className={page.toolSmall} aria-pressed={(status ?? "") === c} onClick={() => pick("status", c || null)}>{n}</button>)}
        </div>
        <Rules rules={rules} now={now} empty={domain?.why === "NO_RULE" ? "AI 자료를 검증하는 규칙이 아직 없습니다. 정상이라는 뜻이 아닙니다." : "고른 조건의 규칙이 없습니다."} />
      </section>
      <section className={page.block} aria-labelledby="it-stock">
        <h2 id="it-stock">재고 대사와 예외</h2>
        <details><summary>표로 보기</summary><div className={table.wrap} role="group" aria-label="마지막 재고 대사" tabIndex={0}>
          <table className={table.table}>
            <thead><tr><th scope="col">대사</th><th scope="col">기준일</th><th scope="col">상태</th><th scope="col" className={table.num}>비교</th><th scope="col" className={table.num}>비교 못 함</th><th scope="col" className={table.num}>차이</th><th scope="col" className={table.num}>새 예외</th></tr></thead>
            <tbody>
              {v.recons.map((r) => (
                <tr key={r.typeCd + r.targetCd}>
                  <td>{label(STOCK_EXCEPTION_TYPE, r.typeCd)}</td><td className={table.nowrap}>{r.baseDt ?? "-"}</td>
                  <td>{r.why === "NEVER_RUN" ? "최근 31일에 돌지 않음" : <>{label(RECON_RUN_STATUS, r.status)}{r.why && <div className={page.muted}>{label(WHY, r.why)}</div>}</>}</td>
                  {[r.comparedCnt, r.skippedCnt, r.differenceCnt, r.newExceptionCnt].map((n, i) => <td key={i} className={table.num}>{num(n)}</td>)}
                </tr>
              ))}
            </tbody>
          </table>
        </div></details>
        <details><summary>표로 보기</summary><div className={`${table.wrap} ${page.gapTop}`} role="group" aria-label="재고 예외 표" tabIndex={0}>
          <table className={table.table}>
            <thead><tr><th scope="col">재고 예외</th><th scope="col" className={table.num}>확인 중 (결함)</th><th scope="col" className={table.num}>조정 없음 (정상 예외)</th><th scope="col" className={table.num}>조정·처리 완료</th></tr></thead>
            <tbody>
              {types.length === 0 && <tr><td colSpan={4} className={table.empty}>기록된 재고 예외가 없습니다.</td></tr>}
              {types.map((t) => <tr key={t}><td>{label(STOCK_EXCEPTION_TYPE, t)}</td><td className={table.num}>{num(cnt(t, (s) => s === "CHECKING"))}</td><td className={table.num}>{num(cnt(t, (s) => s === "NO_ADJUSTMENT"))}</td><td className={table.num}>{num(cnt(t, (s) => s !== "CHECKING" && s !== "NO_ADJUSTMENT"))}</td></tr>)}
            </tbody>
          </table>
        </div></details>
        <p className={form.small}><Link to="/stock-exceptions">재고 예외 ›</Link></p>
      </section>
      <section className={page.block} aria-labelledby="it-job">
        <h2 id="it-job">검증 작업</h2>
        <details><summary>표로 보기</summary><div className={table.wrap} role="group" aria-label="검증 작업" tabIndex={0}>
          <table className={table.table}>
            <thead><tr><th scope="col">작업</th><th scope="col">주기</th><th scope="col">마지막 실행</th><th scope="col">마지막 성공</th><th scope="col">기록과 해설</th></tr></thead>
            <tbody>{v.jobs.map((j) => (
              <tr key={j.jobCd}>
                <td>{j.jobNm}<div className={page.muted}>{j.jobCd}</div></td><td>{j.schedule}</td>
                <td>{j.lastRunId == null ? "한 번도 돌지 않음" : <>{label(BATCH_RUN_STATUS, j.lastStatus)} · {shortDateTime(j.lastEndedAt ?? j.lastStartedAt)}</>} {j.running && <span className={table.badge}>도는 중</span>}{j.outdated && <span className={table.badgeStrong}>오래됨</span>}{j.stopped && <span className={table.badgeStrong}>사용 중지</span>}</td>
                <td className={table.nowrap}>{j.lastSuccessAt ? <>{shortDateTime(j.lastSuccessAt)}<div className={page.muted}>{ago(j.lastSuccessAt, now)}</div></> : "없음"}</td>
                <td>{j.lastRunId != null && <Link to={`/batches/runs/${j.lastRunId}`}>실행 상세에서 도우미에게 묻기 ›</Link>}</td>
              </tr>
            ))}</tbody>
          </table>
        </div></details>
      </section>
      <section className={page.block} aria-labelledby="it-plan">
        <h2 id="it-plan">2~4차 설계에만 있는 규칙</h2>
        <p className={page.muted}>아직 만들지 않은 기능의 규칙입니다. 지금 쇼핑몰의 결함이나 미검증으로 세지 않습니다. 통합 검토에서 고른 것만 있고 전체가 아닙니다.</p>
        <details>
          <summary>{num(v.planned.length)}개 펼치기</summary>
          <details><summary>표로 보기</summary><div className={table.wrap} role="group" aria-label="2~4차 규칙" tabIndex={0}>
            <table className={table.table}>
              <thead><tr><th scope="col">차수</th><th scope="col">맞아야 하는 것</th><th scope="col">설계</th></tr></thead>
              <tbody>{v.planned.map((p) => <tr key={p.ruleCd}><td className={table.nowrap}>{p.phase}차 예정</td><td>{p.meaning}<div className={page.muted}>{p.ruleCd}</div></td><td className={table.nowrap}>{p.designStatus}</td></tr>)}</tbody>
            </table>
          </div></details>
        </details>
      </section>
    </>
  );
}

/** 어디까지 보았는지. 검증이 남긴 칸만 */
function Extent({ e }: { e: NonNullable<Rule["extent"]> }) {
  const parts = [
    e.baseAt && `기준 시각 ${shortDateTime(e.baseAt)}`, e.rowsTotal === 0 ? "검사할 행이 없었음" : e.rowsTotal != null && `${num(e.rowsTotal)}행 가운데 ${num(e.rowsSeen)}행을 봄`,
    e.failedSlices && `읽지 못한 구간 ${e.failedSlices}`, !!e.notCompared && `대조하지 못함 ${num(e.notCompared)}건 (위반도 통과도 아님)`,
  ].filter(Boolean);
  return parts.length > 0 && <div className={page.muted}>{parts.join(" · ")}</div>;
}

function Rules({ rules, now, empty }: { rules: Rule[]; now: string; empty: string }) {
  return (
    <details><summary>표로 보기</summary><div className={table.wrap} role="group" aria-label="규칙 목록" tabIndex={0}>
      <table className={table.table}>
        <thead><tr><th scope="col">결과</th><th scope="col">규칙</th><th scope="col" className={table.num}>위반</th><th scope="col">결과가 나온 때</th><th scope="col">할 일</th><th scope="col">볼 곳</th></tr></thead>
        <tbody>
          {rules.length === 0 && <tr><td colSpan={6} className={table.empty}>{empty}</td></tr>}
          {rules.map((r) => (
            <tr key={`${r.jobCd}${r.ruleCd}`}>
              <td className={table.nowrap}><span className={shown(r) === "VIOLATION" ? table.badgeStrong : table.badge}><span aria-hidden="true">{SHOWN_MARK[shown(r)]} </span>{label(SHOWN, shown(r))}</span>{r.why && r.why !== "NOT_BUILT" && <div className={page.muted}>{label(WHY, r.why)}</div>}</td>
              <td>{r.meaning ?? "설명이 없는 규칙"}<div className={page.muted}>{r.ruleCd}</div>{r.extent && <Extent e={r.extent} />}{r.knownReason && <div className={page.muted}>예외로 둔 까닭: {r.knownReason} (근거 {r.knownEvidence})</div>}</td>
              <td className={table.num}>{num(r.violations)}{r.extent?.violationsAtLeast && "건 이상"}{r.why && r.violations != null && <div className={page.muted}>{r.previous ? "마지막 성공 때" : r.why === "INCOMPLETE" ? "본 데까지" : "옛 결과"}</div>}</td>
              <td className={table.nowrap}>{r.checkedAt ? <>{shortDateTime(r.checkedAt)}<div className={page.muted}>{ago(r.checkedAt, now)}</div></> : "-"}</td>
              <td>{r.status === "DEFECT" ? r.todo ?? "-" : "-"}</td>
              <td className={table.nowrap}>{r.screen && SCREEN[r.screen] ? <Link to={SCREEN[r.screen][1]}>{SCREEN[r.screen][0]} ›</Link> : "-"}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div></details>
  );
}
