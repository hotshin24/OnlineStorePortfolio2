import { AiCard } from "../../components/ai/AiCard";
import { SectionCard } from "../../components/ui/SectionCard";
import { AGENT, useAgents } from "../../lib/ai";
import form from "../../components/ui/Form.module.css";

const MAX_DAYS = 92;   // 통계 도구가 한 번에 읽는 기간

/** 통계 쪽의 AI 카드 (켜기-매출 A, AI-210). 보던 조건을 그대로 넘기고 무엇으로 답하는지 적는다. 조건을 바꾸면 새 대화가 된다 */
export function StatAiCard({ title, screenCd, from, to, option, optionLabel, examples }: {
  title: string; screenCd: "SALES_STAT" | "PRODUCT_STAT" | "MEMBER_STAT"; from: string; to: string; option?: string | null; optionLabel?: string; examples: string[];
}) {
  const allowed = useAgents().some((a) => a.agentCd === AGENT.SALES);
  if (!allowed) return null;
  const days = Math.round((Date.parse(to) - Date.parse(from)) / 86_400_000) + 1;
  if (days > MAX_DAYS) return <SectionCard title={title}><p className={form.small}>AI 분석은 {MAX_DAYS}일까지입니다. 지금 {days}일을 보고 있으니 기간을 줄여 주세요.</p></SectionCard>;
  return (
    <>
      <p className={form.small}>아래 AI는 이 화면의 조건({from} ~ {to}{optionLabel ? `, ${optionLabel}` : ""})으로 답합니다.</p>
      <AiCard agentCd={AGENT.SALES} title={title} context={{ screenCd, targetNo: [from, to, option].filter(Boolean).join("~") }} examples={examples} />
    </>
  );
}
