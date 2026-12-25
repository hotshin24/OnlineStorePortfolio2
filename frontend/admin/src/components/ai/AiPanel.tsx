import { useEffect, useRef, useState, type RefObject } from "react";
import { useLocation } from "react-router";
import { AGENT, agentFor, type AiAgent } from "../../lib/ai";
import { SelectField } from "../ui/DialogParts";
import { AiConversation } from "./AiConversation";
import page from "../ui/Page.module.css";
import styles from "./Ai.module.css";

const WIDE = "(min-width: 1024px)";

// 어느 화면에서나 여는 관리자 도우미 (IM-1000 A). 넓으면 본문 옆 칸이라 화면을 보며 쓰고, 좁으면 전체 화면 창(뒤 화면 막음, 초점 가둠)
export function AiPanel({ agents: all, opener, onClose }: { agents: AiAgent[]; opener: RefObject<HTMLButtonElement | null>; onClose: () => void }) {
  const ref = useRef<HTMLDialogElement>(null);
  const agents = all.filter((a) => a.agentCd !== AGENT.MEETING);   // 회의는 보고서가 넓어 전용 쪽에서 한다
  const path = useLocation().pathname;
  const [agentCd, setAgentCd] = useState(() => agentFor(path, agents)?.agentCd);   // 여는 때의 화면에 맞춘다. 쓰는 중에는 바꾸지 않는다
  const agent = agents.find((a) => a.agentCd === agentCd) ?? agents[0];
  const first = useRef(path);

  useEffect(() => {
    const d = ref.current;
    if (!d) return;
    const back = opener.current;
    const mq = window.matchMedia(WIDE);
    const open = () => {
      if (d.open) d.close();
      if (mq.matches) d.show();
      else d.showModal();
    };
    open();
    mq.addEventListener("change", open);
    return () => {
      mq.removeEventListener("change", open);
      if (d.open) d.close();
      back?.focus();   // 전체 화면 창이 닫힌 뒤라야 뒤 화면 단추가 초점을 받는다
    };
  }, [opener]);

  // 좁은 화면에서 답의 링크로 옮기면 그 화면이 보이게 닫는다
  useEffect(() => {
    if (path !== first.current && !window.matchMedia(WIDE).matches) onClose();
    first.current = path;
  }, [path, onClose]);

  return (
    <dialog id="ai-panel" ref={ref} className={styles.panel} aria-labelledby="ai-panel-title" onCancel={(e) => (e.preventDefault(), onClose())}
      onKeyDown={(e) => { if (e.key === "Escape" && !e.defaultPrevented) onClose(); }}>
      <div className={styles.panelHead}>
        <h2 id="ai-panel-title">AI 도우미</h2>
        <button type="button" className={page.toolSmall} onClick={onClose}>닫기</button>
      </div>
      <SelectField label="도우미" value={agent.agentCd} onChange={setAgentCd} list={agents.map((a) => [a.agentCd, a.agentNm] as const)} />
      <AiConversation key={agent.agentCd} agent={agent} />
    </dialog>
  );
}
