import { useSearchParams } from "react-router";
import { daysAgo } from "../../lib/format";
import { useStatQuery } from "../../lib/stats";
import { StatForm } from "../stats/StatForm";
import { RunList } from "./RunList";
import styles from "../../components/ui/Page.module.css";

// 실행 이력 (AI Control Center): 모든 AI 서비스의 실행을 기간, 서비스, 결과로 찾는다. 대시보드의 결과 칸과 서비스 카드가 조건을 넘긴다
const KEYS = ["from", "to"];

export function RunsPage() {
  const defaults = { from: daysAgo(6), to: daysAgo(0) }, query = useStatQuery(KEYS, defaults), [url] = useSearchParams();
  const from = query.get("from")!, to = query.get("to")!, agentCd = url.get("agentCd") ?? "", status = url.get("status") ?? "";
  return (
    <>
      <h1 className={styles.title}>실행 이력</h1>
      <p className={styles.muted}>전체 AI 서비스의 실행 결과와 사용량을 조회합니다. 질문과 답변 내용, 이용자 정보는 표시하지 않습니다.</p>
      <StatForm keys={KEYS} defaults={defaults} hint="접수일 기준" busy={false} />
      <RunList key={`${from}~${to}~${agentCd}~${status}`} from={from} to={to} agentCd={agentCd} status={status} />
    </>
  );
}
