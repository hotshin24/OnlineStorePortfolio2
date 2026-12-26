"use client";

import { useEffect, useRef, useState } from "react";
import form from "@/components/ui/Form.module.css";
import button from "@/components/ui/Button.module.css";
import { AGENT, PHOTO_AGENT, useAgents } from "@/lib/ai";
import type { AiTurn } from "@/lib/aiRun";
import { readImageFeatures } from "@/lib/aiExtras";
import { fileProblem, PHOTO_TYPES, type PhotoProblem } from "@/lib/photo";
import { AiConversation } from "./AiConversation";
import { PHOTO_PROBLEMS, PhotoSearch } from "./PhotoSearch";
import ai from "./Ai.module.css";
import styles from "./PhotoSearch.module.css";

/** "Find products" 탭. 사진 검색(사용자 승인 2026-12-25)은 서버가 그 도우미를 열어 두었을 때만 단추가 보인다 */
export function FindPanel({ photoFirst = false }: { photoFirst?: boolean }) {
  const agents = useAgents();
  const input = useRef<HTMLInputElement>(null);
  const opener = useRef<HTMLButtonElement>(null);
  const [view, setView] = useState<"words" | "photo">(photoFirst ? "photo" : "words");
  const [file, setFile] = useState<File | null>(null);
  const [problem, setProblem] = useState<PhotoProblem | null>(null);
  // 보낸 사진의 주소. 이 화면의 메모리에만 있고 서랍을 닫거나 새로고침하면 사라진다
  const [hasSavedPhoto, setHasSavedPhoto] = useState(false);
  useEffect(() => { setHasSavedPhoto(hasPhotoSearch()); }, []);
  const [sent, setSent] = useState<string | null>(null);
  useEffect(() => () => void (sent && URL.revokeObjectURL(sent)), [sent]);

  const choose = () => input.current?.click();
  function picked(f?: File) {
    if (!f) return;
    const bad = fileProblem(f);
    setProblem(bad);
    if (bad) return;
    setFile(f);
    setView("photo");
  }
  const picker = (
    <input
      ref={input} type="file" accept={PHOTO_TYPES.join(",")} hidden tabIndex={-1} aria-label="Photo to search with"
      onChange={(e) => {
        picked(e.target.files?.[0]);
        e.target.value = "";   // 같은 사진을 다시 골라도 열리게
      }}
    />
  );
  const alert = problem && (
    <p className={form.alert} role="alert">
      {PHOTO_PROBLEMS[problem]}
    </p>
  );
  if (view === "words" || !agents.includes(PHOTO_AGENT))   // 서버가 사진 검색을 열지 않았으면 글로 찾는다
    return (
      <>
        {agents.includes(PHOTO_AGENT) && (
          <div className={styles.entry}>
            {picker}
            <button ref={opener} type="button" className={`${button.btn} ${button.line}`} onClick={choose}>
              Search with a photo
            </button>
            {hasSavedPhoto && (
              <button type="button" className={ai.link} onClick={() => setView("photo")}>
                See your last photo search
              </button>
            )}
            {alert}
          </div>
        )}
        <AiConversation key="find" agentCd={AGENT.find} label="Find products" placeholder="A warm wool coat under ₩2,000,000" examples={["A warm wool coat under ₩2,000,000", "A bag that goes with a black dress"]} />
      </>
    );
  const close = () => {
    setFile(null);
    if (!hasPhotoSearch()) setView("words");
    requestAnimationFrame(() => opener.current?.focus());
  };
  return (
    // data-wide: 넓은 화면에서 서랍을 넓힌다 (BagDrawer.module.css)
    <div data-wide="">
      {picker}
      {!file && (
        <div className={styles.entry}>
          <button type="button" className={`${button.btn} ${button.line}`} onClick={choose}>
            {photoFirst && !sent && !hasSavedPhoto ? "Choose a photo" : "Choose another photo"}
          </button>
          <button type="button" className={ai.link} onClick={() => { setHasSavedPhoto(hasPhotoSearch()); setView("words"); }}>
            Search with words
          </button>
        </div>
      )}
      {alert}
      <AiConversation
        key="photo"
        agentCd={PHOTO_AGENT}
        label="Search with a photo"
        placeholder="Cheaper? Another color?"
        intro={() => <p>Choose a photo to start.</p>}
        compose={
          file
            ? (send) => (
                <PhotoSearch
                  key={`${file.name}.${file.size}.${file.lastModified}`}
                  file={file}
                  onCancel={close}
                  onSend={(question, image, url) => {
                    send(question, { photo: { image, imageSendConfirmed: true } });
                    setSent(url);
                    setFile(null);
                  }}
                />
              )
            : undefined
        }
        lead={(t) => <PhotoLead turn={t} url={sent} />}
      />
    </div>
  );
}

/** 이 탭에서 물은 사진 검색이 있는가. 사진이 아니라 실행 번호만 남아 있다 */
function hasPhotoSearch() {
  try {
    return !!sessionStorage.getItem(`ai.${PHOTO_AGENT}.`);
  } catch {
    return false;
  }
}

const words = (code: string) => code.charAt(0) + code.slice(1).toLowerCase().replace(/_/g, " ");

function PhotoLead({ turn: t, url }: { turn: AiTurn; url: string | null }) {
  const seen = readImageFeatures((t.run?.answer as { imageFeatures?: unknown } | null)?.imageFeatures);
  if (!t.photo) return null;
  const line = (name: string, code: string | null, unused = false) =>
    code && (
      <>
        <dt>{name}</dt>
        <dd>
          {words(code)}
          {unused && <small> (not used to search)</small>}
        </dd>
      </>
    );
  return (
    <div className={styles.lead}>
      {/* eslint-disable-next-line @next/next/no-img-element -- 브라우저 메모리의 사진(blob:)은 next/image가 다루지 못한다 */}
      {url ? <img src={url} alt="Your photo, selected area" /> : <p className={styles.gone}>Photo not kept.</p>}
      <h3>Your photo</h3>
      {seen && (
        <dl aria-label="What we saw">
          {line("Type", seen.type)}
          {line("Color", seen.color)}
          {line("Fit", seen.fit, true)}
          {line("Pattern", seen.pattern, true)}
        </dl>
      )}
    </div>
  );
}
