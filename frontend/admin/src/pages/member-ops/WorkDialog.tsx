import { useState, type ReactNode } from "react";
import { Dialog } from "../../components/ui/Dialog";
import { DialogActions } from "../../components/ui/DialogParts";
import { errorText } from "../../lib/errors";
import { isApiError } from "../../lib/api";
import form from "../../components/ui/Form.module.css";

export function WorkDialog({ title, children, onClose, onSave, refresh }: {
  title: string; children: ReactNode; onClose: () => void; onSave: () => Promise<unknown>; refresh: () => Promise<unknown>;
}) {
  const [busy, setBusy] = useState(false), [confirmed, setConfirmed] = useState(false), [error, setError] = useState("");
  const [stale, setStale] = useState(false);
  return <Dialog title={title} open onClose={() => { if (!busy) onClose(); }} actions={<DialogActions busy={busy} ok={confirmed && !stale} okText="확인 처리" onCancel={() => { if (!busy) onClose(); }} formId="member-work" />}>
    <form id="member-work" onSubmit={async e => {
      e.preventDefault(); if (!confirmed || busy || stale) return; setBusy(true); setError("");
      try { await onSave(); await refresh(); onClose(); }
      catch (x) { const conflict = isApiError(x) && x.status === 409; setError(isApiError(x) && x.status === 403 ? "처리 권한이 없습니다." : conflict ? `${errorText(x)} 창을 닫고 최신 내용을 확인해 주세요.` : errorText(x)); if (conflict) { setStale(true); await refresh(); } }
      finally { setBusy(false); }
    }}>
      {children}
      <label className={form.check}><input type="checkbox" checked={confirmed} disabled={busy || stale} onChange={e => setConfirmed(e.target.checked)} />대상과 처리 내용을 확인했습니다</label>
      {error && <p role="alert" className={form.alert}>{error}</p>}
    </form>
  </Dialog>;
}
export function Field({ label, value, set, type = "text", required = true, maxLength = 167, disabled = false }: {
  label: string; value: string; set: (s: string) => void; type?: string; required?: boolean; maxLength?: number; disabled?: boolean;
}) { return <label className={form.field}><span>{label}</span><input className={form.control} type={type} value={value} disabled={disabled} required={required} maxLength={maxLength} onChange={e => set(e.target.value)} /></label>; }
