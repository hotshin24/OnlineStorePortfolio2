"use client";

import { usePathname } from "next/navigation";
import { useEffect, useRef } from "react";
import { useSession } from "@/components/layout/session";
import { useShell } from "@/components/layout/ShellProvider";
import { aiServiceModes } from "@/config/aiStudio";
import drawer from "@/components/layout/BagDrawer.module.css";
import form from "@/components/ui/Form.module.css";
import { TabPanel, Tabs } from "@/components/ui/Tabs";
import { AGENT, AI_ENABLED, SIZE_ENABLED, useAgents, VOICE_ENABLED, type AiTab } from "@/lib/ai";
import { FindPanel } from "./FindPanel";
import { SizePanel } from "./SizePanel";
import { StylistPanel } from "./StylistPanel";
import { VoiceStart } from "./VoiceStart";
import styles from "./Ai.module.css";

const TABS = [
  ...(aiServiceModes.find || aiServiceModes.photo ? [{ id: "find", label: "Find products" }] : []),
  ...(SIZE_ENABLED ? [{ id: "size", label: "Find my size" }] : []),
  { id: "style", label: "Style me" },
  ...(VOICE_ENABLED ? [{ id: "voice", label: "Shop by voice" }] : []),
];

// 고객 도우미 서랍 (IM-1001 A): 장바구니 서랍과 같은 틀·키보드 동작(dialog: 초점 가둠, Esc 닫기, 닫으면 연 단추로 초점)
export function AiDrawer() {
  const { ai, openAi, closeAi, openAuth } = useShell();
  const { status } = useSession();
  const ref = useRef<HTMLDialogElement>(null);
  const path = usePathname();
  const shownAt = useRef(path);
  const open = !!ai;
  const agents = useAgents();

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
        <p className={form.notice}>AI can make mistakes. Check the product page before you buy. Your questions, our answers and the details behind them are deleted after 30 days.</p>
        {/* 치수 비교는 로그인하지 않아도 된다 (사이즈-화면 A) */}
        {ai && status === "signedOut" && ai.tab === "size" && ai.styleNo && <SizePanel styleNo={ai.styleNo} styleNm={ai.styleNm} />}
        {ai && status === "signedOut" && !(ai.tab === "size" && ai.styleNo) && (
          <p>
            Please sign in to use the assistant.{" "}
            <button type="button" className={styles.link} onClick={() => openAuth("login")}>
              Sign in
            </button>
          </p>
        )}
        {ai && status === "signedIn" && (
          <>
            <Tabs label="Assistant" idPrefix="ai" tabs={TABS.filter((t) => t.id !== "style" || agents.includes(AGENT.style))} value={ai.tab} onChange={(id) => openAi(id as AiTab, ai.styleNo, ai.styleNm)} />
            <TabPanel idPrefix="ai" id={ai.tab} active>
              {ai.tab === "voice" ? (
                <VoiceStart />
              ) : ai.tab === "find" ? (
                <FindPanel key={ai.photo ? "photo" : "words"} photoFirst={ai.photo} />
              ) : ai.tab === "style" ? (
                <StylistPanel key={`style.${ai.styleNo ?? ""}`} styleNo={ai.styleNo} styleNm={ai.styleNm} onRemove={() => openAi("style")} />
              ) : (
                <SizePanel styleNo={ai.styleNo} styleNm={ai.styleNm} />
              )}
            </TabPanel>
          </>
        )}
      </div>
    </dialog>
  );
}
