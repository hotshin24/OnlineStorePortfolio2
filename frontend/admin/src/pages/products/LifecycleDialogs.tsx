import { useState } from "react";
import { useMutation } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { DialogActions, MemoField, SelectField } from "../../components/ui/DialogParts";
import { errorText } from "../../lib/errors";
import { useStyleRefresh } from "../../lib/useStyleRefresh";
import {
  approveRevision, changeSaleStatus, columnCodes, deleteStyle, dropStyle, groupCodes, rejectRevision, withdrawRevision, type SaleAction, type SaleTarget,
  type StyleOptions,
} from "../../lib/products";
import type { Row } from "../../lib/orders";
import { label } from "../../config/codes";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

// 관리자 08 판매 상태·출시 전 취소·삭제·수정 심사 결정 창 (설계 관리자_상품_화면.pdf ⑩·⑬~⑮, 구현 IM-265~IM-272, IM-192·IM-193, 화면 IM-614 A).
// 단종·삭제는 되돌릴 수 없어 품번을 따라 써야 실행 단추가 켜진다 (IM-614 A). 최종 판단은 서버.
const FORM = "lifecycle-dialog-form";

/** 비슷해 보이는 처리의 차이. 노출 칸 아래에는 HideNote, 판매 상태 창에는 StatusGuide (사용자 답 12-25 12:34 6번, 단종컬러-1 B) */
export function HideNote() {
  return (
    <p className={form.small}>
      숨김은 고객 화면에서만 내립니다. 새로 담거나 주문할 수 없지만, 이미 주문하고 결제를 기다리는 고객은 결제할 수 있습니다. 결제까지 막으려면 [판매 상태]에서
      판매 중지를 쓰세요.
    </p>
  );
}

function StatusGuide({ target }: { target: SaleTarget }) {
  return (
    <ul className={form.small}>
      <li>숨김: 화면에서만 내립니다. 결제를 기다리던 주문은 결제할 수 있습니다. 컬러·SKU [편집]의 노출 칸에서 바꿉니다.</li>
      <li>
        판매 중지: 새 주문과 결제를 막고, 나중에 재개할 수 있습니다. {target === "style" ? "상품이 고객 화면에서도 사라집니다." : "고객 화면에는 남고 살 수만 없습니다."}
      </li>
      <li>
        단종: 판매를 끝냅니다. 되돌릴 수 없습니다. {target === "style" ? "상품이 고객 화면에서 사라집니다." : target === "color" ? "컬러는 고객 화면에 “판매 종료”로 남고 살 수만 없습니다." : "사이즈는 고객 화면에 남고 살 수만 없습니다."}
      </li>
      <li>리콜·안전 문제: 먼저 판매 중지를 하고 사유를 품질 문제나 법적 문제·리콜로 고르세요. 이미 판 상품의 고객 안내와 회수는 이 단추가 하지 않습니다.</li>
    </ul>
  );
}

type Close = { onClose: () => void; onDone: (text: string) => void };

function Problem({ error, text }: { error?: unknown; text?: string | null }) {
  const t = error ? errorText(error) : text;
  return t ? (
    <p className={form.alert} role="alert">
      {t}
    </p>
  ) : null;
}

/** 품번 따라 쓰기 (단종·삭제) */
function TypeToConfirm({ styleNo, value, onChange }: { styleNo: string; value: string; onChange: (v: string) => void }) {
  return (
    <label className={form.field}>
      <span>되돌릴 수 없습니다. 확인하려면 품번 {styleNo}을(를) 그대로 쓰세요</span>
      <input className={form.control} value={value} onChange={(e) => onChange(e.target.value)} autoComplete="off" aria-label="품번 확인" />
    </label>
  );
}

/** 판매 중지·재개·단종 (스타일·컬러·SKU 같은 창). 재개는 판매 중지일 때만, 중지는 판매 중일 때만 (IM-266 A) */
export function SaleStatusDialog({ options: o, target, id, name, styleNo, status, cascade, canDiscontinue, onClose, onDone }: Close & {
  options: StyleOptions | undefined; target: SaleTarget; id: number; name: string; styleNo: string; status: string;
  cascade: { colors: number; skus: number }; canDiscontinue: boolean;
}) {
  const refresh = useStyleRefresh();
  const actions: [SaleAction, string][] = [
    ...(status === "ON_SALE" ? [["SUSPEND", "판매 중지"] as [SaleAction, string]] : []),
    ...(status === "SUSPENDED" ? [["RESUME", "판매 재개"] as [SaleAction, string]] : []),
    ...(canDiscontinue && status !== "DISCONTINUED" ? [["DISCONTINUE", "단종"] as [SaleAction, string]] : []),
  ];
  const [action, setAction] = useState<SaleAction | "">(actions[0]?.[0] ?? "");
  const [reason, setReason] = useState("");
  const [desc, setDesc] = useState("");
  const [typed, setTyped] = useState("");
  // 판매 중지 사유는 공통코드 SALE_SUSPENSION_REASON, 단종 사유는 컬럼 그룹 (후속 상품 대체 REPLACED는 연관 상품 2차라 뺌, IM-267 A)
  const reasons = action === "SUSPEND" ? groupCodes(o, "SALE_SUSPENSION_REASON")
    : action === "DISCONTINUE" ? columnCodes(o, "PRD_STYLE.DISCONTINUATION_REASON_CD").filter(([c]) => c !== "REPLACED") : [];
  const m = useMutation({
    mutationFn: () => changeSaleStatus(target, id, action as SaleAction, reason || null, desc.trim() || null),
    onSuccess: (r) =>
      (refresh(),
      onDone(
        action === "DISCONTINUE"
          ? `단종했습니다.${r.cascadedColorIds.length + r.cascadedSkuIds.length > 0 ? ` 함께 단종: 컬러 ${r.cascadedColorIds.length}개, SKU ${r.cascadedSkuIds.length}개.` : ""}`
          : action === "SUSPEND"
            ? "판매 중지했습니다. 진행 중인 주문은 그대로이고 새 결제는 막힙니다."
            : "판매를 재개했습니다.",
      )),
    onError: refresh,
  });
  let problem: string | null = null;
  if (actions.length === 0) problem = "지금 상태에서는 바꿀 수 있는 판매 상태가 없습니다.";
  const needReason = action === "SUSPEND" || action === "DISCONTINUE";
  const ok = action !== "" && (!needReason || reason !== "") && (reason !== "OTHER" || desc.trim() !== "") && (action !== "DISCONTINUE" || typed.trim() === styleNo);
  const what = target === "style" ? "스타일" : target === "color" ? "컬러" : "SKU";
  return (
    <Dialog title={`${what} 판매 상태 바꾸기`} open onClose={onClose}
      actions={<DialogActions formId={FORM} busy={m.isPending} ok={ok} okText={actions.find(([a]) => a === action)?.[1] ?? "바꾸기"} onCancel={onClose} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <Problem error={m.error} text={problem} />
        <p className={styles.lead}>
          {name} · 지금 {label(columnCodes(o, "PRD_STYLE.SALE_STATUS_CD"), status)}
        </p>
        <StatusGuide target={target} />
        {actions.length > 0 && (
          <SelectField label="바꿀 상태" value={action} onChange={(v) => (setAction(v as SaleAction), setReason(""), setTyped(""))} list={actions} />
        )}
        {needReason && <SelectField label="사유" value={reason} onChange={setReason} list={reasons} empty="고르세요" />}
        <MemoField label={reason === "OTHER" ? "상세 사유 (기타라 필수)" : "상세 사유 (선택)"} value={desc} onChange={setDesc} maxLength={334} />
        {action === "SUSPEND" && <p className={form.small}>진행 중인 주문·재고 확보는 그대로이고, 새 결제는 판매 중지 SKU면 막힙니다 (IM-268 A).</p>}
        {action === "DISCONTINUE" && (
          <>
            {target !== "sku" && (
              <p className={form.notice}>
                같은 사유로 함께 단종됩니다: {target === "style" ? `컬러 ${cascade.colors}개, ` : ""}SKU {cascade.skus}개 (이미 단종이거나 승인 전 컬러는 뺌).
              </p>
            )}
            <TypeToConfirm styleNo={styleNo} value={typed} onChange={setTyped} />
          </>
        )}
      </form>
    </Dialog>
  );
}

/** 출시 전 취소 (최초 승인 전 어느 단계든, 반영 전 가격 행도 철회, IM-269 A) */
export function DropDialog({ options: o, style: s, onClose, onDone }: Close & { options: StyleOptions | undefined; style: Row }) {
  const refresh = useStyleRefresh();
  const [reason, setReason] = useState("");
  const [desc, setDesc] = useState("");
  const m = useMutation({
    mutationFn: () => dropStyle(Number(s.STYLE_ID), reason, desc.trim() || null),
    onSuccess: (r) => (refresh(), onDone(`출시 전 취소했습니다.${r.withdrawnPriceHistIds.length ? ` 반영 전 가격 행 ${r.withdrawnPriceHistIds.length}개도 철회했습니다.` : ""}`)),
    onError: refresh,
  });
  return (
    <Dialog title="출시 전 취소" open onClose={onClose} actions={<DialogActions formId={FORM} busy={m.isPending} ok={reason !== ""} okText="출시 전 취소" onCancel={onClose} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <Problem error={m.error} />
        <p className={styles.lead}>
          {String(s.STYLE_NO)} {String(s.STYLE_NM)}을(를) 출시하지 않기로 합니다. 행은 남고 단계가 출시 전 취소가 됩니다. 행까지 지우려면 [삭제]를 씁니다.
        </p>
        <SelectField label="사유" value={reason} onChange={setReason} list={columnCodes(o, "PRD_STYLE.PRE_LAUNCH_CANCEL_REASON_CD")} empty="고르세요" />
        <MemoField label="상세 사유 (선택)" value={desc} onChange={setDesc} maxLength={334} />
      </form>
    </Dialog>
  );
}

/** 승인 전 삭제 (가격·재고·주문 기록이 없을 때만, 품번은 재사용 금지 값으로 남김, IM-271 A·IM-272 A) */
export function DeleteStyleDialog({ style: s, onClose, onDeleted }: { style: Row; onClose: () => void; onDeleted: (text: string) => void }) {
  const refresh = useStyleRefresh();
  const [typed, setTyped] = useState("");
  const styleNo = String(s.STYLE_NO);
  const m = useMutation({
    mutationFn: () => deleteStyle(Number(s.STYLE_ID)),
    onSuccess: (r) => (refresh(), onDeleted(`${r.reservedStyleNo}을(를) 삭제했습니다. 이 품번은 다시 발급하지 않습니다.`)),
    onError: refresh,
  });
  return (
    <Dialog title="스타일 삭제" open onClose={onClose}
      actions={<DialogActions formId={FORM} busy={m.isPending} ok={typed.trim() === styleNo} okText="삭제" onCancel={onClose} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <Problem error={m.error} />
        <p className={styles.lead}>
          {styleNo} {String(s.STYLE_NM)}와 컬러·SKU·미디어·상세 콘텐츠·판매 조건을 지웁니다. 가격·재고·주문 기록이 있으면 서버가 막습니다.
        </p>
        <TypeToConfirm styleNo={styleNo} value={typed} onChange={setTyped} />
      </form>
    </Dialog>
  );
}

/** 수정 심사 승인·반려·철회 (IM-193 A). 반려는 사유 필수 */
export function RevisionDecisionDialog({ style: s, kind, onClose, onDone }: Close & { style: Row; kind: "approve" | "reject" | "withdraw" }) {
  const refresh = useStyleRefresh();
  const [text, setText] = useState("");
  const id = Number(s.STYLE_ID);
  const m = useMutation({
    mutationFn: () => (kind === "approve" ? approveRevision(id, text.trim()) : kind === "reject" ? rejectRevision(id, text.trim()) : withdrawRevision(id, text.trim())),
    onSuccess: () =>
      (refresh(),
      onDone(kind === "approve" ? "수정안을 승인했습니다. 바뀐 표시 내용은 새 표시 버전으로 고객 화면에 나옵니다." : kind === "reject" ? "수정안을 반려했습니다." : "수정안을 철회했습니다.")),
    onError: refresh,
  });
  const title = kind === "approve" ? "수정안 승인" : kind === "reject" ? "수정안 반려" : "수정안 철회";
  return (
    <Dialog title={title} open onClose={onClose}
      actions={<DialogActions formId={FORM} busy={m.isPending} ok={kind !== "reject" || text.trim() !== ""} okText={title.slice(4)} onCancel={onClose} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <Problem error={m.error} />
        <p className={styles.lead}>
          {String(s.STYLE_NO)} {String(s.STYLE_NM)}
        </p>
        <MemoField label={kind === "reject" ? "반려 사유 (필수)" : kind === "approve" ? "의견 (선택)" : "철회 사유 (선택)"} value={text} onChange={setText} maxLength={334} />
      </form>
    </Dialog>
  );
}
