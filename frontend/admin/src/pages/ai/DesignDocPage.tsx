import { AGENT, useAgentsQuery } from "../../lib/ai";
import { isApiError } from "../../lib/api";
import { AiConversation } from "../../components/ai/AiConversation";
import { Loading } from "../../components/ui/Loading";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";

// 목록 조회 실패를 권한 없음이나 사용 중지로 바꾸지 않는다.
export function DesignDocPage() {
  const query = useAgentsQuery();
  const agent = query.data?.find((a) => a.agentCd === AGENT.DESIGN_DOC);
  const status = isApiError(query.error) ? query.error.status : null;
  const message = status === 403 ? "이 도우미 목록을 조회할 권한이 없습니다."
    : status === 404 ? "이 서버에는 AI 도우미 목록이 연결되어 있지 않습니다."
    : "서버에서 AI 도우미 목록을 읽지 못했습니다. 잠시 뒤 다시 시도해 주세요.";
  return <>
    <h1 className={styles.title}>설계 문서 도우미</h1>
    {query.error ? <p className={form.alert} role="alert">{message} <button type="button" className={form.textLink} onClick={() => void query.refetch()}>다시 읽기</button></p>
      : query.isPending ? <Loading />
      : agent ? <AiConversation agent={agent} />
      : <p className={styles.muted}>이 도우미를 쓸 권한이 없거나 서버에서 사용을 중지했습니다.</p>}
  </>;
}
