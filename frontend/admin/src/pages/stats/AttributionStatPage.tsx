import { useQuery } from "@tanstack/react-query";
import { HBarChart } from "../../components/ui/HBarChart";
import { ExcelExportButton } from "../../components/ui/ExcelExport";
import { SelectField } from "../../components/ui/DialogParts";
import { can, useMe } from "../../lib/session";
import { errorText } from "../../lib/errors";
import { num } from "../../lib/format";
import { fetchAttribution, n0, thisMonth, type Row, useStatQuery } from "../../lib/stats";
import { StatForm } from "./StatForm";
import { MemberStatTabs } from "./MemberStatTabs";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";

// 관리자 20 가입 유입 경로 (설계 통계 ② 6, ST-23 A, 백엔드 IM-761 A·IM-762 A, 화면 IM-771 A·IM-772 A).
// 출처 = UTM 출처 → 유입 도메인 " (referral)" → "(direct)". 테스트 계정 제외, 탈퇴 회원 포함. 회원 ID·개인정보 없음
const KEYS = ["from", "to", "basis", "groupBy"];
const BASIS = [["JOIN", "가입 직전 방문"], ["FIRST_VISIT", "첫 방문"]] as const;
const GROUP_BY = [["SOURCE", "출처"], ["SOURCE_MEDIUM", "출처 + 매체"], ["CAMPAIGN", "출처 + 캠페인"]] as const;
const TOP = 10;

/** 막대 이름: 묶음 기준대로 출처와 매체·캠페인을 잇는다 */
function name(r: Row, groupBy: string): string {
  const s = String(r.sourceNm ?? "");
  if (groupBy === "SOURCE_MEDIUM") return `${s} / ${String(r.mediumNm ?? "")}`;
  if (groupBy === "CAMPAIGN") return `${s} / ${String(r.campaignNm ?? "")}`;
  return s;
}

export function AttributionStatPage() {
  const defaults = { ...thisMonth(), basis: "JOIN", groupBy: "SOURCE" };
  const query = useStatQuery(KEYS, defaults);
  const groupBy = query.get("groupBy") ?? "SOURCE";
  const { data: me } = useMe();
  const q = useQuery({ queryKey: ["statAttribution", query.toString()], queryFn: () => fetchAttribution(query) });
  const rows = q.data ?? [];
  const total = rows.reduce((a, r) => a + n0(r.joinCnt), 0);
  const rest = rows.slice(TOP).reduce((a, r) => a + n0(r.joinCnt), 0);
  const bars = [
    ...rows.slice(0, TOP).map((r) => ({ label: name(r, groupBy), value: n0(r.joinCnt), note: `${String(r.joinRt ?? "")}%` })),
    ...(rest > 0 ? [{ label: `기타 ${rows.length - TOP}개`, value: rest, other: true }] : []),
  ];
  const cols = groupBy === "SOURCE" ? 1 : 2;

  return (
    <>
      <div className={styles.pageHead}><h1 className={styles.title}>회원 통계</h1></div>
      <MemberStatTabs />
      <p className={form.small}>
        가입 행에 남은 UTM 기준(테스트 계정은 뺌, 탈퇴 회원은 셈). UTM이 없으면 바깥 사이트 도메인 "(referral)", 그것도 없으면 "(direct)"로 묶습니다.
        첫 방문 기준은 첫 방문 UTM이 없으면 "(direct)"입니다.
      </p>
      <StatForm keys={KEYS} defaults={defaults} hint="최대 3개월" busy={q.isFetching}
        extra={(v, set) => (
          <>
            <SelectField label="기준" value={v.basis ?? "JOIN"} onChange={(x) => set("basis", x)} list={BASIS} />
            <SelectField label="묶음" value={v.groupBy ?? "SOURCE"} onChange={(x) => set("groupBy", x)} list={GROUP_BY} />
          </>
        )}
        tools={can(me, "SYS_STAT_MEMBER", "EXPORT") ? <ExcelExportButton path="/api/admin/stats/members/attribution/export" query={query} /> : null} />
      {q.isError && <p className={form.alert} role="alert">{errorText(q.error)}</p>}
      {q.data && (
        <>
          <HBarChart title={`가입 ${num(total)}명`} format={(n) => `${num(n)}명`} bars={bars} />
          <div className={table.wrap}>
            <table className={table.table}>
              <thead>
                <tr>
                  <th>출처</th>
                  {groupBy === "SOURCE_MEDIUM" && <th>매체</th>}
                  {groupBy === "CAMPAIGN" && <th>캠페인</th>}
                  <th className={table.num}>가입</th>
                  <th className={table.num}>비율 (%)</th>
                </tr>
              </thead>
              <tbody>
                {rows.length === 0 && <tr><td colSpan={cols + 2} className={table.empty}>기간 안에 가입이 없습니다.</td></tr>}
                {rows.map((r, i) => (
                  <tr key={i}>
                    <td>{String(r.sourceNm ?? "")}</td>
                    {groupBy === "SOURCE_MEDIUM" && <td>{String(r.mediumNm ?? "")}</td>}
                    {groupBy === "CAMPAIGN" && <td>{String(r.campaignNm ?? "")}</td>}
                    <td className={table.num}>{num(n0(r.joinCnt))}</td>
                    <td className={table.num}>{String(r.joinRt ?? "")}</td>
                  </tr>
                ))}
              </tbody>
              {rows.length > 0 && (
                <tfoot>
                  <tr><td colSpan={cols}>합계</td><td className={table.num}>{num(total)}</td><td className={table.num}>100.0</td></tr>
                </tfoot>
              )}
            </table>
          </div>
        </>
      )}
    </>
  );
}
