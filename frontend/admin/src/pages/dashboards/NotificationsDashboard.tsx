import { StackBars } from "../../components/ui/StackBars";
import { DonutChart } from "../../components/ui/DonutChart";
import { RatioGauge } from "../../components/ui/RatioGauge";
import { Link } from "react-router";
import { n, rows, sec, type Row } from "../../lib/dashboards";
import { num, shortDateTime } from "../../lib/format";
import { LineChart } from "../../components/ui/LineChart";
import { KpiGrid } from "../../components/ui/KpiGrid";
import { label, CONSENT_ITEM, NOTIFICATION_CHANNEL, NOTIFICATION_FAILURE_REASON, NOTIFICATION_TYPE } from "../../config/codes";
import table from "../../components/ui/Table.module.css";
import { DashboardFrame, Section } from "./DashboardFrame";
import d from "./Dashboards.module.css";

const CHANNEL_COLOR: Record<string, string> = { ALIMTALK: "var(--c-series-1)", SMS: "var(--c-series-2)", LMS: "var(--c-series-3)", EMAIL: "var(--c-series-4)" };
const CHANNELS = ["ALIMTALK", "SMS", "LMS", "EMAIL"] as const;

// 4. 메시지 대시보드 (관리자 33, 참고 이미지 "메시지 대시보드"): 오늘 채널별 발송 · 수신 동의 · 최근 14일 · 종류별 템플릿 · 최근 실패
export function NotificationsDashboard() {
  return (
    <DashboardFrame name="notifications" title="메시지 대시보드">
      {(data) => {
        const t = sec<Row>(data, "today")!;
        const ch = (t.channels ?? {}) as Record<string, Row>;
        const channelRows = CHANNELS.filter((c) => ch[c] !== undefined);
        const measured = channelRows.length > 0 && channelRows.every((c) => typeof ch[c].sent === "number" && typeof ch[c].failed === "number");
        const complete = channelRows.filter((c) => [ch[c].sent, ch[c].failed, ch[c].waiting].every((v) => typeof v === "number"));
        const sent = channelRows.reduce((sum, c) => sum + n(ch[c].sent), 0);
        const processed = channelRows.reduce((sum, c) => sum + n(ch[c].sent) + n(ch[c].failed), 0);
        const consent = sec<Row>(data, "consent");
        const trend = rows(data.sections.trend);
        const closed = trend.filter(r => String(r.dt) < data.baseAt.slice(0,10));
        const types = rows(data.sections.types);
        const fails = rows(data.sections.failures);
        return (
          <>
            <KpiGrid showTable={false} colored label="오늘 메시지 요약" items={[
              ...([['sent', '접수·도달'], ['failed', '실패'], ['waiting', '대기']] as const).map(([key, label]) => ({ key, label, unit: '건', value: complete.length === channelRows.length && complete.length > 0 ? complete.reduce((sum, c) => sum + n(ch[c][key]), 0) : null })),
              { key: 'fallback', label: '대체 발송', value: typeof t.fallback === 'number' ? t.fallback : null, unit: '건' },
            ]} />
            <Section id="ntf-channels" title="오늘 채널별 발송 상태" note="오늘 (진행 중) · 파랑은 접수·도달, 노랑은 실패, 초록은 대기 상태이며 채널 색과 다릅니다">
              <StackBars label="채널별 메시지 상태" unit="건" empty="채널별 상태 자료가 없습니다." bars={complete.map(c => ({ key:c, name:label(NOTIFICATION_CHANNEL,c), parts:[{name:"접수·도달",value:n(ch[c].sent)}, {name:"실패",value:n(ch[c].failed)}, {name:"대기",value:n(ch[c].waiting)}] }))} />
            </Section>
            <Section id="ntf-trend" title="최근 14일 발송" note="어제까지 채널 누적막대 · 오늘은 위에 별도 표시">
              <div className={d.stack}>
                <LineChart height={300} title="최근 14일 채널별 발송·실패" labels={closed.map((r) => String(r.dt).slice(5))} format={(v) => `${num(v)}건`}
                  stackedBars={CHANNELS.map((c) => ({ color: CHANNEL_COLOR[c], name: label(NOTIFICATION_CHANNEL, c), values: closed.map((r) => typeof r[c] === "number" ? r[c] as number : null) }))}
                  series={[{ color: "var(--c-series-5)", name: "실패", values: closed.map((r) => typeof r.failed === "number" ? r.failed : null) }]} />
                <details><summary>표로 보기</summary><div className={table.wrap}>
                  <table className={table.table}>
                    <thead><tr><th>날짜</th>{CHANNELS.map((c) => <th key={c} className={table.num}>{label(NOTIFICATION_CHANNEL, c)}</th>)}<th className={table.num}>실패</th></tr></thead>
                    <tbody>
                      {[...trend].reverse().map((r) => (
                        <tr key={String(r.dt)}>
                          <td className={table.nowrap}>{String(r.dt)}</td>
                          {CHANNELS.map((c) => <td key={c} className={table.num}>{num(n(r[c]))}</td>)}
                          <td className={table.num}>{num(n(r.failed))}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div></details>
              </div>
            </Section>
            <div className={d.insights}>
            <Section id="ntf-today" title="오늘 발송 현황" note="오늘 0시~지금 · 보낸 수 = 접수·도달">
              <div className={d.stack}>
                {measured && <div>
                  <p className={d.cellSub}>처리 완료 {num(processed)}건 중 접수·도달 {num(sent)}건 (대기·발송 안 함 제외)</p>
                  <RatioGauge label="발송 성공률" used={sent} limit={processed} description={`처리 완료 ${num(processed)}건 중 접수·도달 ${num(sent)}건, 대기·발송 안 함 제외`} />
                </div>}
                {complete.length > 0 ? <>
                  {complete.every((c) => n(ch[c].sent) + n(ch[c].failed) + n(ch[c].waiting) === 0) && <p className={d.cellSub}>오늘 집계된 발송이 없어 채널 구성비를 계산하지 않습니다.</p>}
                  <DonutChart showTable={false} title="오늘 채널별 발송 비중" totalLabel="발송" format={(v) => `${num(v)}건`} parts={complete.map((c) => ({ label: label(NOTIFICATION_CHANNEL, c), color: CHANNEL_COLOR[c], value: n(ch[c].sent) + n(ch[c].failed) + n(ch[c].waiting) }))} />
                  <div className={table.wrap}><table className={table.table}>
                    <thead><tr><th>채널</th><th>접수·도달</th><th>실패</th><th>대기</th></tr></thead>
                    <tbody>{complete.map((c) => <tr key={c}><th>{label(NOTIFICATION_CHANNEL, c)}</th><td>{num(n(ch[c].sent))}</td><td>{num(n(ch[c].failed))}</td><td>{num(n(ch[c].waiting))}</td></tr>)}</tbody>
                  </table></div>
                  <p className={d.cellSub}>접수·도달 + 실패 + 대기의 채널별 비중입니다. 대체 발송은 각 채널의 발송으로 집계합니다.</p>
                </> : <p className={d.cellSub}>채널별 집계를 읽지 못해 구성비를 표시하지 않습니다.</p>}
                {complete.length > 0 && complete.length < channelRows.length && <p className={d.cellSub}>집계 항목이 누락된 채널은 구성비에서 제외했습니다.</p>}

              </div>
              <KpiGrid showTable={false} colored label="오늘 채널별 발송" items={[
                { key: "fb", label: "대체 발송", value: n(t.fallback), unit: "건", help: "알림톡 실패 뒤 문자로 다시 보낸 건" },
                { key: "sup", label: "발송 안 함", value: n(t.suppressed), unit: "건", help: "수신 거부·야간 제한 등으로 보내지 않은 건" },
              ]} />
            </Section>
            {consent && (
              <Section id="ntf-consent" title="수신 가능 고객 현황" note="광고 수신 동의 현재 행 · 테스트 계정 제외 · 오늘 순변동 = 오늘 동의 − 오늘 철회">
                <div className={d.consentKpis}><KpiGrid showTable={false} colored label="수신 가능 고객 현황" items={[
                  { key: "total", label: "전체 회원", value: n(consent.total), unit: "명" },
                  ...["ADVERTISING_SMS", "ADVERTISING_EMAIL", "NIGHT_ADVERTISING"].map((k) => {
                    const r = (consent[k] ?? {}) as Row;
                    const total = n(consent.total);
                    return { key: k, label: `${label(CONSENT_ITEM, k)} 동의`, value: n(r.agreed), unit: "명",
                      delta: n(r.todayAgreed) - n(r.todayRevoked), deltaLabel: "오늘 순변동",
                      sub: `동의율 ${total === 0 ? "-" : `${((n(r.agreed) * 100) / total).toFixed(1)}%`} · 오늘 동의 ${num(n(r.todayAgreed))} · 철회 ${num(n(r.todayRevoked))}` };
                  }),
                ]} /></div>
              </Section>
            )}
            </div>

            <>
              <Section id="ntf-types" title="알림 종류" link={<Link to="/notifications/templates">템플릿 관리 ›</Link>}>
                <details><summary>표로 보기</summary><div className={table.wrap}>
                  <table className={table.table}>
                    <thead><tr><th>알림 종류</th><th>채널</th><th className={table.num}>사용 중 버전</th><th className={table.num}>검수 대기</th>
                      <th className={table.num}>오늘 보냄</th><th className={table.num}>오늘 실패</th></tr></thead>
                    <tbody>
                      {types.length === 0 && <tr><td colSpan={6} className={table.empty}>템플릿이 없습니다.</td></tr>}
                      {types.map((r) => (
                        <tr key={`${r.typeCd}-${r.channelCd}`}>
                          <td><Link to={`/notifications/templates?type=${r.typeCd}`}>{label(NOTIFICATION_TYPE, r.typeCd)}</Link></td>
                          <td className={table.nowrap}>{label(NOTIFICATION_CHANNEL, r.channelCd)}</td>
                          <td className={table.num}>{r.currentVersionNo == null ? "없음" : `v${r.currentVersionNo}`}</td>
                          <td className={table.num}>{n(r.inReviewCnt) > 0 ? <span className={table.badgeStrong}>{num(n(r.inReviewCnt))}</span> : "0"}</td>
                          <td className={table.num}>{num(n(r.todaySentCnt))}</td>
                          <td className={table.num}>{num(n(r.todayFailedCnt))}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div></details>
              </Section>
              <Section id="ntf-fail" title="최근 실패 10건" note="받는 사람은 보이지 않음 · 대체 발송 여부">
                <details><summary>표로 보기</summary><div className={table.wrap}>
                  <table className={table.table}>
                    <thead><tr><th>시각</th><th>알림 종류</th><th>채널</th><th>실패 사유</th><th>대체 발송</th></tr></thead>
                    <tbody>
                      {fails.length === 0 && <tr><td colSpan={5} className={table.empty}>실패한 발송이 없습니다.</td></tr>}
                      {fails.map((r) => (
                        <tr key={String(r.sendId)}>
                          <td className={table.nowrap}>{shortDateTime(r.createdAt)}</td>
                          <td>{label(NOTIFICATION_TYPE, r.typeCd)}</td>
                          <td className={table.nowrap}>{label(NOTIFICATION_CHANNEL, r.channelCd)}</td>
                          <td>{label(NOTIFICATION_FAILURE_REASON, r.failureReasonCd)}</td>
                          <td className={table.nowrap}>{r.fellBack ? "보냄" : "없음"}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div></details>
              </Section>
            </>
          </>
        );
      }}
    </DashboardFrame>
  );
}
