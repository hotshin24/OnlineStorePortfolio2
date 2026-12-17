import { useState, type ReactNode } from "react";
import { useMutation } from "@tanstack/react-query";
import { Dialog } from "./Dialog";
import { adminDownload } from "../../lib/api";
import { errorText } from "../../lib/errors";
import form from "./Form.module.css";
import table from "./Table.module.css";
import styles from "./Page.module.css";

// 엑셀 일괄 등록 창 (새 공용, 관리자 11 IM-660 A): 양식 받기 → 파일 고름 → 검사(저장 안 함) → 결과(총 줄·요약·틀린 줄) → 틀린 줄이 없을 때만 [저장].
// 서버가 같은 파일을 다시 검사하므로 고친 파일은 다시 검사해야 저장할 수 있다. 한 줄이라도 틀리면 파일 전체를 받지 않는다.
type Checked = { totalCnt: number; errors: { rowNo: number; message: string }[] };

export function ExcelUploadDialog<C extends Checked, S>({ title, template, templateName, check, save, summary, preview, onClose, onSaved }: {
  title: string; template: string; templateName: string;
  check: (f: File) => Promise<C>; save: (f: File) => Promise<S>;
  summary?: (c: C) => ReactNode; preview?: (c: C) => ReactNode;
  onClose: () => void; onSaved: (s: S) => void;
}) {
  const [file, setFile] = useState<File | null>(null);
  const [result, setResult] = useState<C | null>(null);
  const checkM = useMutation({ mutationFn: (f: File) => check(f), onSuccess: setResult });
  const saveM = useMutation({ mutationFn: (f: File) => save(f), onSuccess: onSaved });
  const ok = !!file && !!result && result.errors.length === 0 && result.totalCnt > 0;
  return (
    <Dialog title={title} open onClose={onClose} wide
      actions={<>
        <button type="button" className={styles.cancel} onClick={onClose}>취소</button>
        <button type="button" className={styles.ok} disabled={!ok || saveM.isPending} onClick={() => file && saveM.mutate(file)}>
          {saveM.isPending ? "저장 중…" : "저장"}
        </button>
      </>}>
      <div className={styles.dialogForm}>
        <p className={form.small}>
          양식대로 채운 파일을 먼저 검사합니다. 한 줄이라도 틀리면 파일 전체를 받지 않으니, 틀린 줄을 고쳐 다시 검사하세요.{" "}
          <button type="button" className={form.textLink} onClick={() => void adminDownload(template)}>{templateName} 양식 받기</button>
        </p>
        <label className={form.field}>
          <span>엑셀 파일 (.xlsx)</span>
          <input className={form.control} type="file" accept=".xlsx"
            onChange={(e) => { setFile(e.target.files?.[0] ?? null); setResult(null); checkM.reset(); saveM.reset(); }} />
        </label>
        <div className={styles.tools}>
          <button type="button" className={styles.tool} disabled={!file || checkM.isPending} onClick={() => file && checkM.mutate(file)}>
            {checkM.isPending ? "검사 중…" : "검사"}
          </button>
        </div>
        {checkM.isError && <p className={form.alert} role="alert">{errorText(checkM.error)}</p>}
        {result && (
          <div role="status">
            <p className={result.errors.length ? form.alert : form.notice}>
              {result.totalCnt}줄 · 틀린 줄 {result.errors.length}개{summary ? " · " : ""}{summary?.(result)}
              {result.errors.length === 0 && result.totalCnt > 0 && " · 저장할 수 있습니다."}
            </p>
            {result.errors.length > 0 && (
              <div className={table.wrap}>
                <table className={table.table}>
                  <thead><tr><th className={table.num}>행</th><th>문제</th></tr></thead>
                  <tbody>
                    {result.errors.slice(0, 200).map((e, i) => <tr key={i}><td className={table.num}>{e.rowNo}</td><td>{e.message}</td></tr>)}
                  </tbody>
                </table>
              </div>
            )}
            {result.errors.length === 0 && preview?.(result)}
          </div>
        )}
        {saveM.isError && <p className={form.alert} role="alert">{errorText(saveM.error)}</p>}
      </div>
    </Dialog>
  );
}
