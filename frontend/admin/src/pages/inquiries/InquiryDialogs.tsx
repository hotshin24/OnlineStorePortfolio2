import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { MemoField, SelectField } from "../../components/ui/DialogParts";
import { FormDialog } from "../../components/ui/FormDialog";
import { INQUIRY_ABUSE_REASON, INQUIRY_CLOSE_REASON } from "../../config/codes";
import type { AccessReason } from "../../lib/accessReason";
import { errorText } from "../../lib/errors";
import { dateTime } from "../../lib/format";
import { deleteInquiryFile, fetchAssignees, fetchInquiryPhoto, inquiryCall, useDetailAction, type InquiryDetail, type InquiryMessage } from "../../lib/inquiries";
import { useMe } from "../../lib/session";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import own from "./Inquiries.module.css";

// 문의 처리 창 (22번, 태그 트리 09 2-3). 행 버전은 늘 지금 읽은 문의의 것
type View = { d: InquiryDetail; queryKey: unknown[]; reason: AccessReason; onClose: () => void };
type Props = View & { onDone: (r: InquiryDetail) => void };
const LISTS = ["inquiries", "inquiryCounts"];
const useCall = ({ d, queryKey, reason, onDone }: Props, path: string, body: Record<string, unknown>) => useDetailAction(queryKey, LISTS, () => inquiryCall(d.inquiryId, path, { ...body, rowVersion: d.rowVersion }, reason), onDone);

export function AssignDialog(p: Props) {
  const { data: me } = useMe();
  const { data, error } = useQuery({ queryKey: ["inquiryAssignees"], queryFn: fetchAssignees, staleTime: 60_000 });
  const [to, setTo] = useState("");
  const m = useCall(p, "assign", { adminUserId: Number(to) });
  const now = p.d.assignedAdminUserId;
  return (
    <FormDialog id="inquiry-assign" title="담당 정하기" okText="담당으로 정하기" ok={to !== "" && Number(to) !== now} busy={m.isPending} error={m.error ?? error} onClose={p.onClose} onSubmit={() => m.mutate(undefined)}>
      <p className={styles.lead}>지금 담당: {p.d.assignedAdminName ?? "없음"}. 접수 상태면 처리 중으로 바뀝니다.</p>
      <SelectField label="담당 (필수)" value={to} onChange={setTo} empty="고르세요" list={(data ?? []).map((a) => [String(a.adminUserId), a.adminUserId === me?.adminUserId ? `${a.name} (나)` : a.name] as const)} />
    </FormDialog>
  );
}

export function CloseDialog(p: Props) {
  const [why, setWhy] = useState("");
  const m = useCall(p, "close", { reason: why });
  return (
    <FormDialog id="inquiry-close" title="문의 끝내기" okText="끝내기" ok={why !== ""} busy={m.isPending} error={m.error} onClose={p.onClose} onSubmit={() => m.mutate(undefined)}>
      <p className={styles.lead}>끝낸 문의는 다시 열 수 없습니다. 고객은 새 문의로 이어서 물을 수 있고, 이 문의에는 내부 메모만 남길 수 있습니다.</p>
      {!p.d.firstRespondedAt && <p className={form.alert}>아직 답변하지 않은 문의입니다.</p>}
      <SelectField label="까닭 (필수)" value={why} onChange={setWhy} empty="고르세요" list={INQUIRY_CLOSE_REASON.slice(0, 2)} />
    </FormDialog>
  );
}

export function HoldDialog(p: Props) {
  const [why, setWhy] = useState("");
  const m = useCall(p, "auto-close-hold", { reason: why.trim() });
  return (
    <FormDialog id="inquiry-hold" title="자동 종료 보류" okText="보류" ok={why.trim() !== ""} busy={m.isPending} error={m.error} onClose={p.onClose} onSubmit={() => m.mutate(undefined)}>
      <p className={styles.lead}>처리가 남았거나 다투고 있는 문의가 기간이 지났다고 저절로 끝나지 않게 합니다. 일이 끝나면 풀어 주세요.</p>
      <MemoField label="까닭 (필수)" value={why} onChange={setWhy} maxLength={167} />
    </FormDialog>
  );
}

export function HideMessageDialog(p: Props & { m: InquiryMessage }) {
  const [why, setWhy] = useState("");
  const m = useCall(p, `messages/${p.m.messageId}/hide`, { reason: why.trim() });
  return (
    <FormDialog id="inquiry-hide" title="고객 화면에서 숨기기" okText="숨기기" ok={why.trim() !== ""} busy={m.isPending} error={m.error} onClose={p.onClose} onSubmit={() => m.mutate(undefined)}>
      <blockquote className={own.quote}>{p.m.body}</blockquote>
      {p.m.customerReadAt && <p className={form.alert}>고객이 {dateTime(p.m.customerReadAt)}에 이미 읽은 글입니다.</p>}
      <p className={styles.lead}>글은 관리자 화면에 남습니다. 다시 보이게 할 수는 없습니다.</p>
      <MemoField label="까닭 (필수)" value={why} onChange={setWhy} maxLength={167} />
    </FormDialog>
  );
}

/** 사진 한 장. 열 때마다 접속 기록이 남으므로 눌렀을 때만 읽고, 닫으면 버린다 */
export function PhotoDialog({ d, reason, onClose, id, no }: View & { id: number; no: number }) {
  const { data, error, refetch, isFetching } = useQuery({ queryKey: ["inquiryPhoto", id, reason.code, reason.desc], queryFn: () => fetchInquiryPhoto(d.inquiryId, id, reason), staleTime: Infinity, gcTime: 0, retry: false });
  return (
    <Dialog title={`사진 ${no}`} open onClose={onClose} wide>
      {data ? <img className={own.big} src={data} alt={`고객이 보낸 사진 ${no}`} /> : error && !isFetching ? <p className={form.alert} role="alert">{errorText(error)} <button type="button" className={form.textLink} onClick={() => void refetch()}>다시 시도</button></p> : <p className={form.small}>사진을 읽는 중…</p>}
      <p className={form.small}>이 사진을 본 기록이 남습니다.</p>
    </Dialog>
  );
}

export function DeleteFileDialog(p: Props & { id: number; no: number }) {
  const [sure, setSure] = useState(false);
  const m = useDetailAction(p.queryKey, LISTS, () => deleteInquiryFile(p.d.inquiryId, p.id, p.d.rowVersion, p.reason), p.onDone);
  return (
    <FormDialog id="inquiry-delete-file" title={`사진 ${p.no} 지우기`} okText="되돌릴 수 없게 지우기" ok={sure} busy={m.isPending} error={m.error} onClose={p.onClose} onSubmit={() => m.mutate(undefined)}>
      <p className={styles.lead}>신분증처럼 받지 않는 서류만 지웁니다. 지웠다는 안내가 고객에게 보입니다.</p>
      <label className={form.check}><input type="checkbox" checked={sure} onChange={(e) => setSure(e.target.checked)} />파일을 되돌릴 수 없다는 것을 확인했습니다</label>
    </FormDialog>
  );
}

/** 악성 표시: 고객이 쓴 글 하나를 고른다. 만족도는 이 창에 보이지 않는다 (낮은 만족도로 표시하지 않게) */
export function AbuseMarkDialog(p: Props) {
  const list = p.d.messages.filter((m) => m.writer === "CUSTOMER" && !m.hiddenAt);
  const [message, setMessage] = useState<number | null>(null);
  const [why, setWhy] = useState("");
  const [detail, setDetail] = useState("");
  const m = useCall(p, "abuse", { messageId: message, reason: why, detail: detail.trim() || null });
  return (
    <FormDialog id="inquiry-abuse" title="악성 표시" okText="표시" ok={message !== null && why !== "" && (why !== "OTHER" || detail.trim() !== "")} busy={m.isPending} error={m.error} onClose={p.onClose} onSubmit={() => m.mutate(undefined)}>
      <fieldset className={form.fieldset}>
        <legend className={form.legend}>어느 글 때문인가요</legend>
        <div className={styles.checkList}>{list.map((x) => <label key={x.messageId} className={form.check}><input type="radio" name="abuse-message" checked={message === x.messageId} onChange={() => setMessage(x.messageId)} />{dateTime(x.sentAt)} · {(x.body ?? "사진만 보냄").slice(0, 60)}</label>)}</div>
      </fieldset>
      <SelectField label="까닭 (필수)" value={why} onChange={setWhy} empty="고르세요" list={INQUIRY_ABUSE_REASON} />
      <MemoField label={why === "OTHER" ? "자세한 글 (필수)" : "자세한 글"} value={detail} onChange={setDetail} maxLength={167} />
      <p className={form.small}>이 문의에만 남는 표시입니다. 고객에게 보이지 않고, 회원의 이용을 막지 않습니다. 불만을 말한 것은 까닭이 되지 않습니다.</p>
    </FormDialog>
  );
}

export function AbuseUnmarkDialog(p: Props) {
  const [why, setWhy] = useState("");
  const m = useCall(p, "abuse/remove", { reason: why.trim() });
  return (
    <FormDialog id="inquiry-abuse-remove" title="악성 표시 거두기" okText="거두기" ok={why.trim() !== ""} busy={m.isPending} error={m.error} onClose={p.onClose} onSubmit={() => m.mutate(undefined)}>
      <MemoField label="까닭 (필수)" value={why} onChange={setWhy} maxLength={167} />
      <p className={form.small}>표시했던 것과 거둔 것이 모두 기록에 남습니다.</p>
    </FormDialog>
  );
}
