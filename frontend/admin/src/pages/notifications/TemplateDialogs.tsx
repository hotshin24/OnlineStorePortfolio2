import { useRef, useState, type ReactNode } from "react";
import { useMutation } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { DialogActions, MemoField } from "../../components/ui/DialogParts";
import { TextPreview } from "../../components/ui/TextPreview";
import { errorText } from "../../lib/errors";
import { isApiError } from "../../lib/api";
import {
  approveTemplate, createTemplate, deleteTemplate, rejectTemplate, requestReview, startTemplate, updateTemplate, usedVariables, useTemplateRefresh, type Template,
} from "../../lib/notifications";
import { NOTIFICATION_CHANNEL, NOTIFICATION_TYPE, label } from "../../config/codes";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";

// 관리자 14 알림 템플릿 처리 창 (NT-10 A·NT-58 A, 구현 IM-471~IM-475, 화면 IM-720 A). 화면에서 본 상태·수정 일시를 보내 바뀌었으면 409
const FORM = "template-dialog-form";
/** 제목이 있는 채널 (서버 TITLE_CHANNELS와 같음) */
const TITLED = ["EMAIL", "LMS", "APP_PUSH"];
const name = (t: Template) => `${label(NOTIFICATION_TYPE, t.notificationTypeCd)} · ${label(NOTIFICATION_CHANNEL, t.notificationChannelCd)}`;

function Err({ e }: { e: unknown }) {
  if (!e) return null;
  return <p className={form.alert} role="alert">{errorText(e)}{isApiError(e) && e.status === 409 ? " 화면을 다시 읽었습니다." : ""}</p>;
}

/** 새 버전(edit 없음: source를 복사해 시작)·고치기(작성 중·반려). 변수 단추는 커서 자리에 #{변수}를 넣음, 미리보기는 쓸 수 없는 변수를 붉게 */
export function DraftDialog({ source, edit, variables, onClose, onDone }: {
  source: Template; edit?: Template; variables: string[]; onClose: () => void; onDone: (t: string, saved?: Template) => void;
}) {
  const refresh = useTemplateRefresh();
  const titled = TITLED.includes(source.notificationChannelCd);
  const alimtalk = source.notificationChannelCd === "ALIMTALK";
  const [title, setTitle] = useState(source.titleCn ?? "");
  const [body, setBody] = useState(source.bodyCn);
  const [button, setButton] = useState(source.buttonJson ?? "");
  const [reason, setReason] = useState(edit?.changeReasonCn ?? "");
  const ref = useRef<HTMLTextAreaElement>(null);
  const bad = usedVariables(title, body).filter((v) => !variables.includes(v));
  const changed = !edit ? body !== source.bodyCn || title !== (source.titleCn ?? "") || button !== (source.buttonJson ?? "")
    : body !== edit.bodyCn || title !== (edit.titleCn ?? "") || button !== (edit.buttonJson ?? "") || reason !== (edit.changeReasonCn ?? "");
  const ok = body.trim() !== "" && (!titled || title.trim() !== "") && bad.length === 0 && reason.trim() !== "" && changed;
  const insert = (v: string) => {
    const el = ref.current;
    const at = el ? el.selectionStart : body.length;
    const next = `${body.slice(0, at)}#{${v}}${body.slice(el ? el.selectionEnd : at)}`;
    setBody(next);
    requestAnimationFrame(() => { el?.focus(); el?.setSelectionRange(at + v.length + 3, at + v.length + 3); });
  };
  const m = useMutation({
    mutationFn: () => {
      const d = { titleCn: titled ? title.trim() : null, bodyCn: body, buttonJson: alimtalk && button.trim() ? button.trim() : null, changeReasonCn: reason.trim() };
      return edit ? updateTemplate(edit, d) : createTemplate({ ...d, sourceTemplateId: source.notificationTemplateId });
    },
    onSettled: refresh,
    onSuccess: (saved) => onDone(edit ? `v${saved.templateVersionNo}을 고쳤습니다 (작성 중).` : `새 버전 v${saved.templateVersionNo}을 만들었습니다 (작성 중). 검수 요청을 하세요.`, saved),
  });
  return (
    <Dialog title={edit ? `${name(source)} v${edit.templateVersionNo} 고치기` : `${name(source)} 새 버전 (v${source.templateVersionNo} 복사)`} open onClose={onClose} wide
      actions={<DialogActions busy={m.isPending} ok={ok} okText={edit ? "저장" : "만들기"} onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        {titled && (
          <label className={form.field}><span>제목 (필수, 100자)</span>
            <input className={form.control} value={title} maxLength={100} onChange={(e) => setTitle(e.target.value)} /></label>
        )}
        <label className={form.field}><span>본문 (필수)</span>
          <textarea ref={ref} className={form.control} rows={8} value={body} onChange={(e) => setBody(e.target.value)} /></label>
        <div className={styles.rowTools} aria-label="변수 넣기">
          {variables.map((v) => <button key={v} type="button" className={styles.toolSmall} onClick={() => insert(v)}>{`#{${v}}`}</button>)}
        </div>
        <p className={form.small}>미리보기 (붉은 변수는 이 알림 종류에서 쓸 수 없어 저장되지 않습니다)</p>
        <TextPreview title={titled ? title : null} body={body} allowed={variables} />
        {alimtalk && <MemoField label="버튼 JSON (알림톡, 비우면 없음)" value={button} onChange={setButton} maxLength={1000} />}
        <MemoField label="바꾼 이유 (필수, 500자)" value={reason} onChange={setReason} maxLength={500} />
        <p className={form.small}>변수 목록은 본문에서 서버가 만듭니다. 광고성 알림은 별표 6 표기를 서버가 검사합니다 (IM-474 A, IM-475 A).</p>
        <Err e={m.error} />
      </form>
    </Dialog>
  );
}

function Simple({ title, text, okText, run, done, onClose, children, ok = true }: {
  title: string; text: string; okText: string; run: () => Promise<unknown>; done: (r: unknown) => void; onClose: () => void; children?: ReactNode; ok?: boolean;
}) {
  const refresh = useTemplateRefresh();
  const m = useMutation({ mutationFn: run, onSettled: refresh, onSuccess: done });
  return (
    <Dialog title={title} open onClose={onClose} actions={<DialogActions busy={m.isPending} ok={ok} okText={okText} onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <p className={form.small}>{text}</p>
        {children}
        <Err e={m.error} />
      </form>
    </Dialog>
  );
}

type P = { t: Template; onClose: () => void; onDone: (text: string, saved?: Template) => void };

export function ReviewDialog({ t, onClose, onDone }: P) {
  return <Simple title={`${name(t)} v${t.templateVersionNo} 검수 요청`} text="검수 요청하면 고칠 수 없고, 작성자가 아닌 승인 권한 관리자가 승인·반려합니다." okText="검수 요청"
    run={() => requestReview(t)} done={() => onDone("검수를 요청했습니다.")} onClose={onClose} />;
}

export function DeleteDialog({ t, onClose, onDone }: P) {
  return <Simple title={`${name(t)} v${t.templateVersionNo} 지우기`} text="작성 중·반려 버전만 지울 수 있습니다. 쓴 적 없는 버전이라 행을 지웁니다." okText="지우기"
    run={() => deleteTemplate(t)} done={() => onDone(`v${t.templateVersionNo}을 지웠습니다.`)} onClose={onClose} />;
}

export function ApproveDialog({ t, onClose, onDone }: P) {
  const alimtalk = t.notificationChannelCd === "ALIMTALK";
  const [code, setCode] = useState(t.vendorTemplateCd ?? "");
  return (
    <Simple title={`${name(t)} v${t.templateVersionNo} 승인`} text={alimtalk ? "알림톡은 카카오 검수에서 승인된 업체 템플릿 코드를 넣어야 승인됩니다 (IM-473 A)." : "승인한 뒤 사용 시작을 따로 합니다."}
      okText="승인" ok={!alimtalk || code.trim() !== ""} run={() => approveTemplate(t, alimtalk ? code.trim() : null)} done={() => onDone("승인했습니다. 사용 시작을 하세요.")} onClose={onClose}>
      {alimtalk && <label className={form.field}><span>업체 템플릿 코드 (필수, 100자)</span>
        <input className={form.control} value={code} maxLength={100} onChange={(e) => setCode(e.target.value)} /></label>}
    </Simple>
  );
}

export function RejectDialog({ t, onClose, onDone }: P) {
  const [why, setWhy] = useState("");
  return (
    <Simple title={`${name(t)} v${t.templateVersionNo} 반려`} text="반려하면 작성자가 고쳐 다시 검수 요청합니다." okText="반려" ok={why.trim() !== ""}
      run={() => rejectTemplate(t, why.trim())} done={() => onDone("반려했습니다.")} onClose={onClose}>
      <MemoField label="반려 사유 (필수, 500자)" value={why} onChange={setWhy} maxLength={500} />
    </Simple>
  );
}

export function StartDialog({ t, current, onClose, onDone }: P & { current: Template | null }) {
  const [when, setWhen] = useState<"now" | "at">("now");
  const [at, setAt] = useState("");
  return (
    <Simple title={`${name(t)} v${t.templateVersionNo} 사용 시작`} okText="사용 시작" ok={when === "now" || at !== ""}
      text={current ? `지금 쓰는 v${current.templateVersionNo}은 같은 시각에 끝납니다 (IM-472 A). 시작 예정이 있는 동안 다른 버전은 시작할 수 없습니다.` : "이 종류·채널에 지금 쓰는 버전이 없습니다."}
      run={() => startTemplate(t, when === "now" ? null : `${at}:00`)} done={() => onDone(when === "now" ? "사용을 시작했습니다." : `${at.replace("T", " ")}부터 씁니다.`)} onClose={onClose}>
      <fieldset className={form.fieldset}>
        <legend className={form.legend}>시작 시각</legend>
        <div className={styles.checkList}>
          <label className={form.check}><input type="radio" checked={when === "now"} onChange={() => setWhen("now")} />지금</label>
          <label className={form.check}><input type="radio" checked={when === "at"} onChange={() => setWhen("at")} />시각 지정</label>
        </div>
        {when === "at" && <input type="datetime-local" className={form.control} value={at} onChange={(e) => setAt(e.target.value)} aria-label="시작 시각" />}
      </fieldset>
    </Simple>
  );
}
