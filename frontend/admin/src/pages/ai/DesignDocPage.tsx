import { AGENT, useAgents } from "../../lib/ai";
import { AiConversation } from "../../components/ai/AiConversation";
import styles from "../../components/ui/Page.module.css";

// 설계 문서 도우미 (#21, IM-1004 A). 볼 수 있는 사람은 서버가 정한다: 에이전트 목록에 없으면 안내만 보인다
export function DesignDocPage() {
  const agent = useAgents().find((a) => a.agentCd === AGENT.DESIGN_DOC);
  return (
    <>
      <h1 className={styles.title}>설계 문서 도우미</h1>
      {agent ? <AiConversation agent={agent} /> : <p className={styles.muted}>이 도우미를 쓸 권한이 없거나 아직 준비되지 않았습니다.</p>}
    </>
  );
}
