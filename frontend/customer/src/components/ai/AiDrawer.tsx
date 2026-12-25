"use client";

import { usePathname } from "next/navigation";
import { useEffect, useRef } from "react";
import { useSession } from "@/components/layout/session";
import { useShell } from "@/components/layout/ShellProvider";
import { aiServiceModes } from "@/config/aiStudio";
import drawer from "@/components/layout/BagDrawer.module.css";
import form from "@/components/ui/Form.module.css";
import { TabPanel, Tabs } from "@/components/ui/Tabs";
import { AGENT, AI_ENABLED, type AiTab } from "@/lib/ai";
import { AiConversation } from "./AiConversation";
import styles from "./Ai.module.css";

// 설정에서 연 것만. 이 판의 사이즈 탭은 검증하지 않은 초안이라 시연에서는 열지 않는다
const TABS = [
  ...(aiServiceModes.find ? [{ id: "find", label: "Find products" }] : []),
  ...(aiServiceModes.size ? [{ id: "size", label: "Find my size" }] : []),
];

// 고객 도우미 서랍 (IM-1001 A): 장바구니 서랍과 같은 틀·키보드 동작(dialog: 초점 가둠, Esc 닫기, 닫으면 연 단추로 초점)
export function AiDrawer() {
  const { ai, openAi, closeAi, openAuth } = useShell();
  const { status } = useSession();
  const ref = useRef<HTMLDialogElement>(null);
  const path = usePathname();
  const shownAt = useRef(path);
  const open = !!ai;

  useEffect(() => {
    const d = ref.current;
    if (!d) return;
    if (open && !d.open) d.showModal();
    if (!open && d.open) d.close();
  }, [open]);

  // 답의 상품을 눌러 옮기면 그 쪽이 보이게 닫는다
  useEffect(() => {
    if (shownAt.current !== path) closeAi();
    shownAt.current = path;
  }, [path, closeAi]);

  if (!AI_ENABLED) return null;
  return (
    <dialog ref={ref} className={drawer.drawer} aria-labelledby="ai-title" onClose={closeAi}>
      <div className={drawer.head}>
        <h2 id="ai-title">AI Studio</h2>
        <button type="button" className={drawer.close} onClick={closeAi}>
          Close
        </button>
      </div>
      <div className={styles.body}>
        <p className={form.notice}>Please don&apos;t include names, contact details or body measurements. AI can make mistakes. Check the product page before you buy. Your questions, our answers and the details behind them are deleted after 30 days.</p>
        {ai && status === "signedOut" && (
          <p>
            Please sign in to use the assistant.{" "}
            <button type="button" className={styles.link} onClick={() => openAuth("login")}>
              Sign in
            </button>
          </p>
        )}
        {ai && status === "signedIn" && (
          <>
            <Tabs label="Assistant" idPrefix="ai" tabs={TABS} value={ai.tab} onChange={(id) => openAi(id as AiTab, ai.styleNo)} />
            <TabPanel idPrefix="ai" id={ai.tab} active>
              {ai.tab === "find" ? (
                <AiConversation
                  key="find"
                  agentCd={AGENT.find}
                  label="Find products"
                  placeholder="A warm wool coat under ₩2,000,000"
                  examples={["A warm wool coat under ₩2,000,000", "A bag that goes with a black dress"]}
                />
              ) : (
                <AiConversation
                  key={`size.${ai.styleNo ?? ""}`}
                  agentCd={AGENT.size}
                  label="Find my size"
                  placeholder="I'm 172 cm and usually wear a medium. Which size should I choose?"
                  examples={ai.styleNo ? ["How does this item fit?", "Which size fits a 96 cm chest?"] : ["How do I measure my chest?"]}
                  context={ai.styleNo ? { screenCd: "PRODUCT_DETAIL", targetNo: ai.styleNo } : undefined}
                />
              )}
            </TabPanel>
          </>
        )}
      </div>
    </dialog>
  );
}
