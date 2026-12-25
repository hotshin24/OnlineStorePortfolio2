import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { LoadingRow } from "../../components/ui/Loading";
import { errorText } from "../../lib/errors";
import { num } from "../../lib/format";
import { fetchSatisfaction } from "../../lib/inquiries";
import { InquiryTabs } from "./InquiryTabs";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 달마다의 상담 만족도 (22번, IM-1419 B). 상담원마다의 점수나 순위는 만들지 않는다. 평균과 응답률은 서버의 값이다.
const RANGE = [["6", "최근 6개월"], ["12", "최근 12개월"]] as const;

export function SatisfactionPage() {
  const [months, setMonths] = useState("6");
  const { data, error } = useQuery({ queryKey: ["inquirySatisfaction", months], queryFn: () => fetchSatisfaction(months) });
  return (
    <>
      <h1 className={styles.title}>고객센터</h1>
      <InquiryTabs />
      <p className={form.small}>문의가 끝난 달을 기준으로, 모든 상담을 합친 값입니다. 한 문의의 점수와 의견은 그 문의에서 봅니다.</p>
      <SelectField label="기간" value={months} onChange={setMonths} list={RANGE} />
      {error && <p className={form.alert} role="alert">{errorText(error)}</p>}
      <div className={`${table.wrap} ${styles.gapTop}`} tabIndex={0} role="region" aria-label="달마다의 상담 만족도">
        <table className={table.table}>
          <thead><tr><th>달</th><th>평균 점수 (5점 가운데)</th><th>평가 건수</th><th>끝난 문의</th><th>응답률</th></tr></thead>
          <tbody>
            {!data && !error && <LoadingRow cols={5} />}
            {data?.length === 0 && <tr><td colSpan={5} className={table.empty}>아직 남긴 평가가 없습니다.</td></tr>}
            {data?.map((m) => (
              <tr key={m.month}>
                <td className={table.nowrap}>{m.month}</td>
                <td>{m.averageScore == null ? "평가 없음" : `${m.averageScore}점`}{m.smallSample && m.averageScore != null && <div className={styles.muted}>평가가 적어 한두 건에도 크게 바뀝니다</div>}</td>
                <td className={table.num}>{num(m.ratedCnt)}</td>
                <td className={table.num}>{num(m.closedCnt)}</td>
                <td className={table.num}>{m.responsePercent == null ? "-" : `${m.responsePercent}%`}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </>
  );
}
