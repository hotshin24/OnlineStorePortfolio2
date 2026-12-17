import { useState } from "react";
import { useMutation } from "@tanstack/react-query";
import { Dialog } from "./Dialog";
import { DialogActions, MemoField } from "./DialogParts";
import { adminDownload } from "../../lib/api";
import { errorText } from "../../lib/errors";
import { num } from "../../lib/format";
import form from "./Form.module.css";
import styles from "./Page.module.css";

// 엑셀 내려받기 단추 (새 공용, 관리자 17 IM-743 A·IM-744 A): 지금 조회 조건 그대로 받는다.
// reason: 결제·환불·출고 목록은 사유 1~200자 창을 거침(구현 IM-653 A, 10,000행 상한 IM-650 A). 통계는 사유 없이 바로 받음(작업 로그 STAT_DOWNLOAD).
const MAX_ROWS = 10_000;
const FORM = "excel-export-form";

export function ExcelExportButton({ path, query, totalCnt, reason = false, title = "엑셀 내려받기" }: {
  path: string;
  query: URLSearchParams;
  totalCnt?: number;
  reason?: boolean;
  title?: string;
}) {
  const [open, setOpen] = useState(false);
  const [done, setDone] = useState("");
  const q = new URLSearchParams(query);
  for (const k of ["page", "size", "id"]) q.delete(k);
  const direct = useMutation({ mutationFn: () => adminDownload(`${path}?${q}`), onSuccess: (f) => setDone(`받았습니다: ${f}`) });
  return (
    <>
      <button type="button" className={styles.toolSmall} disabled={direct.isPending}
        onClick={() => { setDone(""); if (reason) setOpen(true); else direct.mutate(); }}>
        {direct.isPending ? "받는 중…" : title}
      </button>
      {done && <span className={styles.muted} role="status">{done}</span>}
      {direct.error && <span className={form.alert} role="alert">{errorText(direct.error)}</span>}
      {open && <ReasonDialog path={path} query={q} totalCnt={totalCnt} onClose={() => setOpen(false)} onDone={(f) => { setOpen(false); setDone(`받았습니다: ${f}`); }} />}
    </>
  );
}

function ReasonDialog({ path, query, totalCnt, onClose, onDone }: { path: string; query: URLSearchParams; totalCnt?: number; onClose: () => void; onDone: (f: string) => void }) {
  const [reason, setReason] = useState("");
  const over = totalCnt !== undefined && totalCnt > MAX_ROWS;
  const m = useMutation({
    mutationFn: () => {
      const q = new URLSearchParams(query);
      q.set("excelReason", reason.trim());
      return adminDownload(`${path}?${q}`);
    },
    onSuccess: onDone,
  });
  return (
    <Dialog title="엑셀 내려받기" open onClose={onClose}
      actions={<DialogActions busy={m.isPending} ok={!over && reason.trim().length > 0} okText="내려받기" onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <p>지금 목록 조건 그대로 {totalCnt === undefined ? "" : `${num(totalCnt)}행을 `}받습니다. 이름·회원 번호는 들어가지 않고, 받은 일은 작업 로그에 사유와 함께 남습니다.</p>
        {over && <p className={form.alert} role="alert">한 번에 {num(MAX_ROWS)}행까지 받을 수 있습니다. 기간·조건을 좁혀 주세요.</p>}
        <MemoField label="사유 (필수, 200자)" value={reason} onChange={setReason} maxLength={200} />
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}
