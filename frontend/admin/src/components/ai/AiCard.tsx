import { useAgents } from "../../lib/ai";
import type { AiContext } from "../../lib/aiRun";
import { SectionCard } from "../ui/SectionCard";
import { AiConversation } from "./AiConversation";
import type { DraftTarget } from "./AiAnswerView";

/** 업무 화면 안 도우미 카드 (IM-1000 A). 이 도우미를 쓸 수 없으면 아무것도 그리지 않는다. 처리 단추는 두지 않는다: 확정은 그 화면의 기존 단추로 */
export function AiCard({ agentCd, title, context, examples, drafts }: {
  agentCd: string; title: string; context: AiContext; examples: string[]; drafts?: DraftTarget;
}) {
  const agent = useAgents().find((a) => a.agentCd === agentCd);
  if (!agent) return null;
  return (
    <SectionCard title={`${title} · 확정 전`}>
      <AiConversation key={`${agentCd}.${context.targetNo ?? ""}`} agent={agent} context={context} examples={examples} drafts={drafts} />
    </SectionCard>
  );
}
