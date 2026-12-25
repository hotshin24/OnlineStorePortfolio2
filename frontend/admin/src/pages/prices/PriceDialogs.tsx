import { useState } from "react";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { DialogActions, MemoField, SelectField } from "../../components/ui/DialogParts";
import { errorText } from "../../lib/errors";
import { approvePriceRequest, rejectPriceRequest, withdrawPrice, type WithdrawKind } from "../../lib/prices";
import { columnCodes, type StyleOptions } from "../../lib/products";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

// 관리자 09 처리 창 (설계 관리자_가격_화면.pdf ⑦⑧): 결재(승인·반려)와 철회(요청 전체·가격 행·종료 변경 행).
// 성공이든 실패든 요청 상세·목록·스타일 가격 행을 다시 읽는다 (409면 최신 상태로 다시 판단).
const FORM = "price-dialog-form";
// 사람이 고를 수 있는 철회 사유 (자동·결재 사유는 서버가 쓴다, PC-279 A·PC-290 A)
const MANUAL_WITHDRAWAL = ["INPUT_ERROR", "PLAN_CHANGED", "DISCOUNT_BASIS_CHANGED", "OTHER"];

function useRefresh(requestNo: string) {
  const qc = useQueryClient();
  return () => {
    void qc.invalidateQueries({ queryKey: ["priceRequest", requestNo] });
    void qc.invalidateQueries({ queryKey: ["priceRequests"] });
    void qc.invalidateQueries({ queryKey: ["stylePrices"] });
    void qc.invalidateQueries({ queryKey: ["style"] });
  };
}

export function DecisionDialog({ requestNo, approve, overLimit, onClose, onDone }: {
  requestNo: string; approve: boolean; overLimit: number; onClose: () => void; onDone: (text: string) => void;
}) {
  const refresh = useRefresh(requestNo);
  const [comment, setComment] = useState("");
  const m = useMutation({
    mutationFn: () => (approve ? approvePriceRequest(requestNo, comment.trim() || null) : rejectPriceRequest(requestNo, comment.trim())),
    onSuccess: () => (refresh(), onDone(approve ? "승인했습니다. 적용 시작 시각에 반영 배치가 가격을 바꿉니다." : "반려했습니다. 반영 전 행은 결재 반려로 철회됐습니다.")),
    onError: refresh,
  });
  const ok = approve || comment.trim() !== "";
  return (
    <Dialog title={approve ? "가격 변경 승인" : "가격 변경 반려"} open onClose={onClose}
      actions={<DialogActions formId={FORM} busy={m.isPending} ok={ok} okText={approve ? "승인" : "반려"} onCancel={onClose} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={styles.lead}>
          {requestNo}
          {overLimit > 0 && ` · 특별 할인 스타일 ${overLimit}`}
        </p>
        <p className={form.small}>
          {approve
            ? "승인할 때 서버가 스타일을 잠그고 할인율을 다시 계산합니다. 그사이 정가 등이 바뀌어 할인율이 커졌거나 할인 한도를 넘으면 승인하지 않습니다. 이 상품의 한도를 올려 달라고 했거나 승인한 관리자는 승인할 수 없습니다."
            : "반려하면 반영 전 가격 행과 그 특가의 복귀 행이 함께 철회됩니다 (PC-293 A)."}
        </p>
        {m.error && (
          <p className={form.alert} role="alert">
            {errorText(m.error)}
          </p>
        )}
        <MemoField label={approve ? "결재 의견 (선택)" : "반려 의견 (필수)"} value={comment} onChange={setComment} maxLength={333} />
      </form>
    </Dialog>
  );
}

export function WithdrawDialog({ options: o, kind, id, requestNo, what, onClose, onDone }: {
  options: StyleOptions | undefined; kind: WithdrawKind; id: string | number; requestNo: string; what: string;
  onClose: () => void; onDone: (text: string) => void;
}) {
  const refresh = useRefresh(requestNo);
  const reasons = columnCodes(o, "PRD_PRICE_HIST.PRICE_REVOCATION_REASON_CD").filter(([c]) => MANUAL_WITHDRAWAL.includes(c));
  const [reason, setReason] = useState("PLAN_CHANGED");
  const [cn, setCn] = useState("");
  const m = useMutation({
    mutationFn: () => withdrawPrice(kind, id, reason, cn.trim() || null),
    onSuccess: (r) => {
      refresh();
      const rows = (r.withdrawnPriceHistIds as unknown as number[] | undefined) ?? [];
      onDone(kind === "endChange" ? `종료 변경 행을 철회했습니다.${r.requestClosed ? " 반영할 행이 남지 않아 요청이 닫혔습니다." : ""}`
        : `철회했습니다. 함께 철회된 가격 행 ${rows.length}개${rows.length ? ` (#${rows.join(", #")})` : ""}.`);
    },
    onError: refresh,
  });
  const ok = reason !== "" && (reason !== "OTHER" || cn.trim() !== "");
  return (
    <Dialog title={kind === "request" ? "요청 전체 철회" : kind === "row" ? "가격 행 철회" : "종료 변경 철회"} open onClose={onClose}
      actions={<DialogActions formId={FORM} busy={m.isPending} ok={ok} okText="철회" onCancel={onClose} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={styles.lead}>{what}</p>
        <p className={form.small}>
          반영된 행은 철회할 수 없습니다. 스타일 전체 특가를 철회하면 그 특가의 복귀 행도 함께 철회됩니다. 정가 행 철회로 판매가가 정가보다 높아지는 구간이 생기면 거부됩니다 (PC-287 A, PC-292 A).
        </p>
        {m.error && (
          <p className={form.alert} role="alert">
            {errorText(m.error)}
          </p>
        )}
        <SelectField label="철회 사유" value={reason} onChange={setReason} list={reasons} />
        <MemoField label={reason === "OTHER" ? "상세 사유 (필수)" : "상세 사유"} value={cn} onChange={setCn} maxLength={333} />
      </form>
    </Dialog>
  );
}
