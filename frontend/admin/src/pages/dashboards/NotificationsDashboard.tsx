import { StackBars } from "../../components/ui/StackBars";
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
        const consent = sec<Row>(data, "consent");
        const trend = rows(data.sections.trend);
        const types = rows(data.sections.types);
        const fails = rows(data.sections.failures);
        return (
          <>
            <Section id="ntf-today" title="오늘 발송 현황" note="오늘 0시~지금 · 보낸 수 = 접수·도달">
              <div className={d.two}>
                {measured && <RatioGauge label="발송 성공률" used={CHANNELS.reduce((a, c) => a + n(ch[c]?.sent), 0)} limit={CHANNELS.reduce((a, c) => a + n(ch[c]?.sent) + n(ch[c]?.failed), 0)} description="접수·도달 / (접수·도달 + 실패), 대기·발송 안 함 제외" />}
                {complete.length > 0 && <StackBars label="오늘 채널별 구성" unit="건" empty="채널 집계 없음" bars={complete.map((c) => ({ key: c, name: label(NOTIFICATION_CHANNEL, c), parts: [{ name: "접수·도달", value: n(ch[c].sent) }, { name: "실패", value: n(ch[c].failed) }, { name: "대기", value: n(ch[c].waiting) }] }))} />}
              </div>
              <KpiGrid colored label="오늘 채널별 발송" items={[
                ...CHANNELS.map((c) => ({ key: c, label: label(NOTIFICATION_CHANNEL, c), value: n(ch[c]?.sent), unit: "건",
                  sub: `실패 ${num(n(ch[c]?.failed))} · 대기 ${num(n(ch[c]?.waiting))}` })),
                { key: "fb", label: "대체 발송", value: n(t.fallback), unit: "건", help: "알림톡 실패 뒤 문자로 다시 보낸 건" },
                { key: "sup", label: "발송 안 함", value: n(t.suppressed), unit: "건", help: "수신 거부·야간 제한 등으로 보내지 않은 건" },
              ]} />
            </Section>
            {consent && (
              <Section id="ntf-consent" title="수신 가능 고객 현황" note="광고 수신 동의 현재 행 · 테스트 계정 제외 · 전일 대비 = 오늘 동의 − 오늘 철회">
                <KpiGrid colored label="수신 가능 고객 현황" items={[
                  { key: "total", label: "전체 회원", value: n(consent.total), unit: "명" },
                  ...["ADVERTISING_SMS", "ADVERTISING_EMAIL", "NIGHT_ADVERTISING"].map((k) => {
                    const r = (consent[k] ?? {}) as Row;
                    const total = n(consent.total);
                    return { key: k, label: `${label(CONSENT_ITEM, k)} 동의`, value: n(r.agreed), unit: "명",
                      delta: n(r.todayAgreed) - n(r.todayRevoked), deltaLabel: "전일 대비",
                      sub: `동의율 ${total === 0 ? "-" : `${((n(r.agreed) * 100) / total).toFixed(1)}%`} · 오늘 동의 ${num(n(r.todayAgreed))} · 철회 ${num(n(r.todayRevoked))}` };
                  }),
                ]} />
              </Section>
            )}
            <Section id="ntf-trend" title="최근 14일 발송">
              <div className={d.stack}>
                <LineChart title="최근 14일 채널별 발송·실패" labels={trend.map((r) => String(r.dt).slice(5))} format={(v) => `${num(v)}건`}
                  series={[...CHANNELS.map((c) => ({ name: label(NOTIFICATION_CHANNEL, c), values: trend.map((r) => n(r[c])) })),
                    { name: "실패", values: trend.map((r) => n(r.failed)) }]} />
                <div className={table.wrap}>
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
                </div>
              </div>
            </Section>
            <>
              <Section id="ntf-types" title="알림 종류" link={<Link to="/notifications/templates">템플릿 관리 ›</Link>}>
                <div className={table.wrap}>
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
                </div>
              </Section>
              <Section id="ntf-fail" title="최근 실패 10건" note="받는 사람은 보이지 않음 · 대체 발송 여부">
                <div className={table.wrap}>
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
                </div>
              </Section>
            </>
          </>
        );
      }}
    </DashboardFrame>
  );
}
