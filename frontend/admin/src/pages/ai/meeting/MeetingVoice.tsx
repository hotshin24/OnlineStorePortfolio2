import { useEffect, useRef, useState, type RefObject } from "react";
import type { AiContext } from "../../../lib/aiRun";
import type { Meeting } from "../../../lib/meeting";
import { followStyles, useMeetingVoice, VOICE_STATE } from "../../../lib/meetingVoice";
import form from "../../../components/ui/Form.module.css";
import page from "../../../components/ui/Page.module.css";

// 말로 묻고 듣는 칸의 가장 단순한 모양 (HACDS). 상태와 규칙은 lib/meetingVoice.ts에 있고, 모양은 회의실 화면(11번)이 정한다.
export function MeetingVoice({ busy, doneNo, found, report, ask }: {
  busy: boolean; /** 끝난 회의의 실행 번호 */ doneNo?: string; found: Meeting | null; report: RefObject<HTMLElement | null>; ask: (text: string, context?: AiContext) => boolean;
}) {
  const styles = followStyles(found), [picked, setPicked] = useState<string | null>(null);
  const styleNo = styles.length === 1 ? styles[0] : styles.includes(picked ?? "") ? picked! : null;
  const waiting = useRef(false);   // 이 칸에서 물은 답만 저절로 읽는다. 새로고침으로 다시 열린 답은 읽지 않는다
  const v = useMeetingVoice({ busy, onSend: (t) => (waiting.current = ask(t, styleNo ? { screenCd: "STYLE_DETAIL", targetNo: styleNo } : undefined)) });
  useEffect(() => {
    if (busy || !doneNo || !waiting.current) return;
    waiting.current = false;
    v.read(report.current);
  });

  const talk = v.state === "listening" ? "그만 듣기" : v.state === "reading" ? "멈추고 말하기" : v.state === "confirm" ? "다시 말하기" : "누르고 말하기";
  return (
    <section className={page.filters} aria-label="음성으로 묻기">
      <p className={form.small} role="status">{VOICE_STATE[v.state] ?? (v.state === "unsupported" ? "이 브라우저는 이 컴퓨터 안에서 말을 글자로 바꾸지 못합니다. 글로 물어 주세요." : "")}{v.state === "listening" && ` · ${v.interim || (v.sound ? "말소리가 들어옵니다" : "말씀하세요")}`}{v.saying && ` · ${v.saying}`}</p>
      {v.error && <p className={form.alert} role="alert">{v.error}</p>}
      {styles.length > 1 && <fieldset className={form.fieldset}><legend className={form.legend}>어느 상품을 이어서 볼까요?</legend>{styles.map((s) => <label key={s} className={form.check}><input type="radio" name="follow-style" checked={s === styleNo} onChange={() => setPicked(s)} />{s}</label>)}</fieldset>}
      {styleNo && <p className={form.small}>이 상품을 두고 묻습니다: <b>{styleNo}</b>. 값은 다시 조회합니다.</p>}
      <label className={form.field}>
        <span>{v.state === "confirm" ? "이렇게 들었습니다. 고친 뒤 보내세요" : "말하거나 적은 질문"}</span>
        <textarea className={form.control} rows={2} maxLength={1000} value={v.draft} disabled={v.state === "listening"} onChange={(e) => v.setDraft(e.target.value)} />
      </label>
      <div className={page.buttons}>
        {v.state === "download" ? <button type="button" className={page.toolSmall} onClick={() => void v.install()}>한국어 음성 자료 받기</button>
          : v.state !== "unsupported" && v.state !== "checking" && <button type="button" className={page.toolSmall} disabled={busy} onClick={v.press}>{talk}</button>}
        {v.draft && <button type="button" className={page.toolSmall} onClick={v.discard}>지우기</button>}
        {v.state === "reading" ? <button type="button" className={page.toolSmall} onClick={v.stop}>읽기 멈춤</button> : doneNo && !v.muted && <button type="button" className={page.toolSmall} onClick={() => v.read(report.current)}>결과 듣기</button>}
        <button type="button" className={page.toolSmall} aria-pressed={v.muted} onClick={() => v.setMuted(!v.muted)}>{v.muted ? "소리 켜기" : "소리 끄기"}</button>
        <button type="button" className={page.search} disabled={busy || !v.draft.trim() || v.state === "listening"} onClick={v.send}>보내기</button>
      </div>
    </section>
  );
}
