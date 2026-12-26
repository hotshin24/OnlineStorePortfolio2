import { useQuery } from "@tanstack/react-query";
import { Link } from "react-router";
import { LoadingRow } from "../../components/ui/Loading";
import { usd } from "../../lib/aiAdmin";
import { fetchContests } from "../../lib/aiContest";
import { errorText } from "../../lib/errors";
import { num, shortDateTime } from "../../lib/format";
import { AiTabs } from "./AiTabs";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";

// AI 쇼핑 대회 목록 (화면 승인 2026-12-25). 시작하는 단추는 없다: 대회는 격리된 시험 환경에서 미리 돌린다
export function ContestListPage() {
  const { data, error } = useQuery({ queryKey: ["aiContests"], queryFn: fetchContests });
  return (
    <>
      <h1 className={styles.title}>AI 쇼핑 대회</h1>
      <AiTabs />
      <p className={form.small}>가상 고객 네 명이 같은 쇼핑몰에서 저마다 다른 과제를 해 본 기록입니다. 미리 돌려 둔 결과이고 지금 돌고 있는 것이 아닙니다.</p>
      {error && <p className={form.alert} role="alert">{errorText(error)}</p>}
      {!!data?.unreadableCnt && <p className={form.alert} role="alert">읽지 못한 대회 기록이 {num(data.unreadableCnt)}개 있습니다. 나머지만 보입니다.</p>}
      <div className={`${table.wrap} ${styles.gapTop}`}>
        <table className={table.table}>
          <thead><tr><th>회차</th><th>돌린 날</th><th>모델</th><th>DB</th><th className={table.num}>고객</th><th className={table.num}>성공</th><th className={table.num}>비용</th></tr></thead>
          <tbody>
            {!data && !error && <LoadingRow cols={7} />}
            {data?.items.length === 0 && <tr><td colSpan={7} className={table.empty}>아직 저장된 대회 기록이 없습니다.</td></tr>}
            {data?.items.map((r) => (
              <tr key={r.id}>
                <td className={table.nowrap}><Link to={`/ai/contests/${r.id}`}>{r.contestNo ?? r.id}</Link></td>
                <td className={table.nowrap}>{shortDateTime(r.openedAt)}</td>
                <td><span className={r.fake ? table.badge : table.badgeStrong}>{r.fake ? "테스트 모델" : "실제 모델"}</span> {r.modelNm}</td>
                <td>{r.environmentNm ?? "이름 없음"}</td>
                <td className={table.num}>{num(r.customerCnt)}</td><td className={table.num}>{num(r.successCnt)}</td>
                <td className={table.num}>{usd(r.costUsd)}{r.fake && <div className={styles.muted}>계산값</div>}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </>
  );
}
