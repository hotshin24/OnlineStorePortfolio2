import { useState } from "react";
import { useMutation } from "@tanstack/react-query";
import { Dialog } from "./Dialog";
import { DialogActions, MemoField } from "./DialogParts";
import { Field } from "./Field";
import { errorText } from "../../lib/errors";
import { useAccessReason, type AccessReason } from "../../lib/accessReason";
import { ACCESS_REASON, label } from "../../config/codes";
import { num } from "../../lib/format";
import { filePasswordProblem, PII_DOWNLOAD_MAX_ROWS, type PiiDownloadResult } from "../../lib/piiDownload";
import form from "./Form.module.css";
import styles from "./Page.module.css";

// 개인정보 다운로드 창 (공용, 관리자 12 회원 목록·관리자 02 주문 목록, 구현 IM-705~IM-708, API IM-690~IM-696).
// 지금 검색 조건 그대로 받는다(IM-705 A). 사유 코드는 쪽 위 열람 사유, 설명은 이 창에서 10자 이상(IM-706 A, IM-693 A).
// 파일 암호는 두 번 넣고 규칙을 바로 보임, 받은 뒤 칸을 비움(IM-707 A, IM-692 A). 결과 안내는 쪽 위(IM-708 A).

const FORM = "pii-download-form";
const DESC_MIN = 10;

export function PiiDownloadDialog({ title, groups, totalCnt, condition, marketingNote, marketingBlocked = false, onDownload, onClose, onDone }: {
  title: string;
  groups: readonly (readonly [string, string])[];
  totalCnt: number;
  condition: string;
  /** 사유가 마케팅일 때 창에 보일 안내 (주문은 서버가 거절) */
  marketingNote: string;
  /** 마케팅 사유면 받을 수 없음 (주문, 서버도 거절 IM-694 A) */
  marketingBlocked?: boolean;
  onDownload: (groups: string[], reason: AccessReason, password: string) => Promise<string>;
  onClose: () => void;
  onDone: (r: PiiDownloadResult) => void;
}) {
  const pageReason = useAccessReason();
  const [picked, setPicked] = useState<string[]>([]);
  const [desc, setDesc] = useState("");
  const [pw, setPw] = useState("");
  const [pw2, setPw2] = useState("");
  const pwProblem = pw === "" ? null : filePasswordProblem(pw);
  const pw2Problem = pw2 !== "" && pw2 !== pw ? "두 암호가 다릅니다." : null;
  const tooMany = totalCnt > PII_DOWNLOAD_MAX_ROWS;
  const marketing = pageReason?.code === "MARKETING";
  const ok = !!pageReason && pageReason.code !== "" && !(marketing && marketingBlocked) && !tooMany && totalCnt > 0 && picked.length > 0
    && desc.trim().length >= DESC_MIN && pw !== "" && !pwProblem && pw2 === pw;
  const m = useMutation({
    mutationFn: () => onDownload(picked, { code: pageReason!.code, desc: desc.trim() }, pw),
    onSuccess: (fileName) => {
      setPw("");
      setPw2("");
      onDone({ fileName, rows: totalCnt, marketing });
      onClose();
    },
    onError: () => {
      setPw("");
      setPw2("");
    },
  });
  return (
    <Dialog title={title} open onClose={onClose}
      actions={<DialogActions busy={m.isPending} ok={ok} okText="내려받기" onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }} autoComplete="off">
        <p className={form.small}>
          지금 검색 조건 그대로 <b>{num(totalCnt)}</b>건을 암호 걸린 엑셀로 받습니다. 조건: {condition}
        </p>
        {tooMany && <p className={form.alert} role="alert">{num(PII_DOWNLOAD_MAX_ROWS)}건까지 받을 수 있습니다. 조건을 좁혀 다시 검색해 주세요.</p>}
        {marketing && <p className={marketingBlocked ? form.alert : form.notice} role={marketingBlocked ? "alert" : undefined}>{marketingNote}</p>}
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
        <fieldset className={form.fieldset}>
          <legend className={form.legend}>원문으로 받을 항목 (하나 이상, 고르지 않은 항목은 가려서 들어감)</legend>
          <div className={styles.checkList}>
            {groups.map(([g, n]) => (
              <label key={g} className={form.check}>
                <input type="checkbox" checked={picked.includes(g)} onChange={(e) => setPicked((s) => (e.target.checked ? [...s, g] : s.filter((x) => x !== g)))} />
                {n}
              </label>
            ))}
          </div>
        </fieldset>
        <p className={form.small}>사유: {pageReason ? label(ACCESS_REASON, pageReason.code) : "없음"} (쪽 위 열람 사유, 바꾸려면 창을 닫고 고르세요)</p>
        <MemoField label={`내려받는 이유 (필수, ${DESC_MIN}자 이상)`} value={desc} onChange={setDesc} maxLength={200} />
        <Field label="파일 암호" type="password" value={pw} onChange={(e) => setPw(e.target.value)} maxLength={64}
          error={pwProblem ?? undefined} hint="10~64자, 대문자·소문자·숫자·특수문자 중 3종류 이상. 서버에 남지 않으니 받는 사람에게 따로 알려 주세요." />
        <Field label="파일 암호 확인" type="password" value={pw2} onChange={(e) => setPw2(e.target.value)} maxLength={64} error={pw2Problem ?? undefined} />
      </form>
    </Dialog>
  );
}
