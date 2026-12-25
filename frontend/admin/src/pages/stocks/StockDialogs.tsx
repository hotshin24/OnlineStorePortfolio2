import { useRef, useState } from "react";
import { useMutation, useQuery } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { DialogActions, MemoField, SelectField } from "../../components/ui/DialogParts";
import { errorText } from "../../lib/errors";
import { can, useMe } from "../../lib/session";
import { useStockRefresh } from "../../lib/useStockRefresh";
import {
  adjustStock, closeException, closePickShortage, correctCommitment, fetchCommitments, fetchStockOptions, registerDiscovery, signed, type StockException,
} from "../../lib/stocks";
import type { Row } from "../../lib/orders";
import { RequesterField } from "./RequesterField";
import { dateTime, num } from "../../lib/format";
import { label, RECON_BUCKET, STOCK_COMMITMENT_STATUS, STOCKTAKE_REASON } from "../../config/codes";
import table from "../../components/ui/Table.module.css";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import { Loading } from "../../components/ui/Loading";

// 관리자 05 재고 처리 창 (설계 관리자_재고_화면.pdf ⑱~㉑, 구현 IM-581 B·IM-586 A). 요약 + 메모(필수, 서버 1~300자), 성공·실패 모두 재고·예외를 다시 읽는다.
// 승인: 서버는 승인 관리자가 요청 관리자를 지정해 한 번에 넣는다(IM-303 A). 승인 권한자에게만 "요청 관리자" 칸을 보이고, 없는 사람이 기준을 넘기면 단추를 끈다.
const FORM = "stock-dialog-form";
const MEMO_MAX = 300;

function productName(e: StockException): string {
  return `${e.styleNm ?? ""} ${e.colorDisplayNm ?? ""} / ${e.sizeCd ?? ""} · ${e.warehouseNm ?? ""}`;
}

/** 현장 발견 등록 (⑱, IM-311 A): 확인 중 행이 이미 있으면 내용만 덧붙는다 */
export function DiscoveryDialog({ stock, onClose, onDone }: { stock: Row; onClose: () => void; onDone: (exceptionId: number) => void }) {
  const refresh = useStockRefresh();
  const [memo, setMemo] = useState("");
  const m = useMutation({
    mutationFn: () => registerDiscovery(Number(stock.STOCK_ID), Number(stock.WAREHOUSE_ID), memo.trim()),
    onSuccess: (e) => (refresh(), onDone(e.stockExceptionId)),
    onError: refresh,
  });
  return (
    <Dialog title="현장 발견 등록" open onClose={onClose} actions={<DialogActions formId={FORM} busy={m.isPending} ok={memo.trim() !== ""} okText="등록" onCancel={onClose} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={styles.lead}>
          {stock.STYLE_NM} {stock.COLOR_DISPLAY_NM} / {stock.SIZE_CD} · {stock.WAREHOUSE_NM} · 정상 {num(stock.NORMAL_QTY)} · 불량 {num(stock.DEFECTIVE_QTY)}
        </p>
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
        <MemoField value={memo} onChange={setMemo} label="발견 내용 (필수)" maxLength={MEMO_MAX} />
        <p className={form.small}>수량은 아직 바뀌지 않습니다. 다시 센 뒤 예외 상세에서 실사 조정을 합니다. 같은 재고에 확인 중 예외가 있으면 내용만 덧붙습니다.</p>
      </form>
    </Dialog>
  );
}

const INT = /^[+-]?\d{1,6}$/;

/** 실사 조정 (⑲, IM-305~IM-308 A, 승인 IM-586 A) */
export function StocktakeDialog({ exception: e, onClose, onDone }: { exception: StockException; onClose: () => void; onDone: (text: string) => void }) {
  const refresh = useStockRefresh();
  const { data: me } = useMe();
  const opt = useQuery({ queryKey: ["stockOptions"], queryFn: fetchStockOptions, staleTime: 300_000 });
  const [reason, setReason] = useState("LOSS");
  const [normal, setNormal] = useState("");
  const [defective, setDefective] = useState("");
  const [memo, setMemo] = useState("");
  const [requester, setRequester] = useState("");
  const canApprove = can(me, "INV_STOCK", "APPROVE");
  const parsed = [normal, defective].every((v) => v === "" || INT.test(v));
  const n = parsed ? Number(normal || 0) : 0;
  const d = parsed ? Number(defective || 0) : 0;
  const nowN = e.normalQty ?? 0;
  const nowD = e.defectiveQty ?? 0;
  const held = (e.reservedQty ?? 0) + (e.allocatedQty ?? 0);
  // 서버와 같은 크기 계산: 늘어난 합과 줄어든 합 중 큰 쪽 (StocktakeService.adjust)
  const size = Math.max(Math.max(n, 0) + Math.max(d, 0), -(Math.min(n, 0) + Math.min(d, 0)));
  const limit = opt.data?.stocktakeApprovalQty;
  const needApproval = limit !== undefined && size > limit;
  let problem: string | null = null;
  if (!parsed) problem = "증감은 정수로 넣으세요. 줄이면 −를 붙입니다 (예: -1).";
  else if (n === 0 && d === 0) problem = null;
  else if ((reason === "LOSS" || reason === "DAMAGE") && n + d >= 0) problem = "분실·파손은 합계가 줄어야 합니다.";
  else if (reason === "FOUND" && n + d <= 0) problem = "초과 발견은 합계가 늘어야 합니다.";
  else if (n + d < 0 && (e.pickShortageQty ?? 0) > 0) problem = "피킹 결품으로 이미 재고를 뺀 예외라 더 줄일 수 없습니다. 못 찾았으면 못 찾음으로 닫고, 다른 분실이나 파손이면 현장 발견을 새로 등록하세요.";
  else if (nowN + n < 0 || nowD + d < 0) problem = "조정 뒤 수량이 0보다 작습니다.";
  else if (nowN + n < held) problem = `조정 뒤 정상 수량이 예약 + 할당(${held})보다 적습니다. 확보를 먼저 정리하세요.`;
  else if (needApproval && !canApprove) problem = `조정 수량이 승인 기준(${limit}장)을 넘습니다. 최고 관리자에게 요청하세요. 최고 관리자가 이 예외에서 요청 관리자로 나를 지정해 넣습니다.`;
  const m = useMutation({
    mutationFn: () =>
      adjustStock(e.stockExceptionId, {
        normalDelta: n, defectiveDelta: d, reasonCd: reason, expectedNormalQty: nowN, expectedDefectiveQty: nowD, noteCn: memo.trim(),
        requestedByAdminUserId: requester ? Number(requester) : null,
      }),
    onSuccess: (r) => (refresh(), onDone(`실사 조정을 반영했습니다 (원장 #${r.stockLedgerId}${r.approved ? ", 승인 기록" : ""}).`)),
    onError: refresh,
  });
  const ok = parsed && (n !== 0 || d !== 0) && !problem && memo.trim() !== "" && limit !== undefined && (!needApproval || requester !== "");
  return (
    <Dialog title="실사 조정" open onClose={onClose} actions={<DialogActions formId={FORM} busy={m.isPending} ok={ok} okText={requester ? "승인하고 조정" : "조정"} onCancel={onClose} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(ev) => (ev.preventDefault(), m.mutate())}>
        <p className={styles.lead}>{productName(e)}</p>
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
        <SelectField label="세부 사유" value={reason} onChange={setReason} list={STOCKTAKE_REASON} />
        <div className={styles.pair}>
          <label className={form.field}>
            <span>정상 증감 (지금 {num(nowN)} → {num(nowN + n)})</span>
            <input className={form.control} value={normal} onChange={(ev) => setNormal(ev.target.value.trim())} placeholder="-1" />
          </label>
          <label className={form.field}>
            <span>불량 증감 (지금 {num(nowD)} → {num(nowD + d)})</span>
            <input className={form.control} value={defective} onChange={(ev) => setDefective(ev.target.value.trim())} placeholder="0" />
          </label>
        </div>
        {problem && <p className={form.alert} role="alert">{problem}</p>}
        {canApprove && <RequesterField value={requester} onChange={setRequester} required={needApproval} />}
        <MemoField value={memo} onChange={setMemo} label="확인 내용 (필수, 원장과 예외에 남음)" maxLength={MEMO_MAX} />
        <p className={form.small}>그 사이 수량이 바뀌었으면 저장되지 않고 최신 수량을 다시 불러옵니다. 조정하면 이 예외는 조정 완료가 됩니다.</p>
      </form>
    </Dialog>
  );
}

/** 관리자 정정 해제 (⑳, IM-309 A): 대사 ②③ 예외의 대상 확보 1행 */
export function CorrectionDialog({ exception: e, onClose, onDone }: { exception: StockException; onClose: () => void; onDone: (text: string) => void }) {
  const refresh = useStockRefresh();
  const { data: me } = useMe();
  const byStock = e.stockExceptionTypeCd === "INTERNAL_RECONCILIATION_COMMITMENT";
  const [picked, setPicked] = useState<number | null>(null);
  const [memo, setMemo] = useState("");
  const [requester, setRequester] = useState("");
  const canApprove = can(me, "INV_STOCK", "APPROVE");
  const status = byStock ? (e.reconciliationBucketCd ?? "") : "";
  const q = useQuery({ queryKey: ["stockCommitments", String(e.targetStockId), "correction", status], queryFn: () => fetchCommitments(e.targetStockId!, status, null), enabled: e.targetStockId !== null });
  const rows = (q.data?.items ?? []).filter((c) => byStock || (c.INBOUND_PLAN_ID === e.inboundPlanId && ["RESERVED_INBOUND", "WAITING_INBOUND"].includes(String(c.STOCK_COMMITMENT_STATUS_CD))));
  // ② 예약·할당은 화면이 먼저 판정해 보여 준다 (서버가 잠근 뒤 다시 판정). 확보가 100행을 넘으면 합계를 다 모르므로 서버에 맡긴다
  const book = byStock ? (e.reconciliationBucketCd === "RESERVED" ? e.reservedQty : e.allocatedQty) : null;
  const sum = rows.reduce((a, c) => a + Number(c.REMAINING_COMMITTED_QTY), 0);
  const pick = rows.find((c) => c.STOCK_COMMITMENT_ID === picked);
  const judge = !pick || book === null || q.data?.nextBefore ? null : book === sum ? "Y" : book === sum - Number(pick.REMAINING_COMMITTED_QTY) ? "N" : "X";
  const blocked = judge === "X" || (judge === "Y" && (!canApprove || requester === ""));
  const m = useMutation({
    mutationFn: () => correctCommitment(e.stockExceptionId, { stockCommitmentId: picked!, noteCn: memo.trim(), requestedByAdminUserId: requester ? Number(requester) : null }),
    onSuccess: (r) => (refresh(), onDone(`확보 #${picked} 해제를 마쳤습니다 (${r.bucketQtyReducedYn === "Y" ? "재고 수량도 줄임" : "재고 수량은 그대로"}${r.exceptionClosed ? ", 예외 조정 완료" : ", 아직 차이가 남음"}).`)),
    onError: refresh,
  });
  return (
    <Dialog title="관리자 정정 해제" open wide onClose={onClose} actions={<DialogActions formId={FORM} busy={m.isPending} ok={picked !== null && memo.trim() !== "" && !blocked} okText="확보 풀기" onCancel={onClose} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(ev) => (ev.preventDefault(), m.mutate())}>
        <p className={styles.lead}>
          {productName(e)}
          {byStock && ` · 장부 ${label(RECON_BUCKET, e.reconciliationBucketCd)} ${num(book)} · 확보 남은 수량 합계 ${num(sum)}`}
        </p>
        {(m.error ?? q.error) && <p className={form.alert} role="alert">{errorText(m.error ?? q.error)}</p>}
        <div className={table.wrap}>
          <table className={table.table}>
            <thead>
              <tr>
                <th>확보</th>
                <th>주문</th>
                <th>상태</th>
                <th>확보 일시</th>
                <th className={table.num}>남음</th>
              </tr>
            </thead>
            <tbody>
              {rows.length === 0 && (
                <tr>
                  <td colSpan={5} className={table.empty}>
                    {q.isFetching ? <Loading inline /> : "풀 수 있는 확보가 없습니다."}
                  </td>
                </tr>
              )}
              {rows.map((c) => (
                <tr key={String(c.STOCK_COMMITMENT_ID)}>
                  <td>
                    <label className={form.check}>
                      <input type="radio" name="commitment" checked={picked === c.STOCK_COMMITMENT_ID} onChange={() => setPicked(Number(c.STOCK_COMMITMENT_ID))} />#{c.STOCK_COMMITMENT_ID}
                    </label>
                  </td>
                  <td>{c.ORDER_NO ?? "비주문"}</td>
                  <td>{label(STOCK_COMMITMENT_STATUS, c.STOCK_COMMITMENT_STATUS_CD)}</td>
                  <td className={table.nowrap}>{dateTime(c.COMMITTED_AT)}</td>
                  <td className={table.num}>{num(c.REMAINING_COMMITTED_QTY)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        {judge === "N" && <p className={form.notice}>이 확보를 빼면 장부와 맞습니다. 확보만 풀고 재고 수량은 그대로 둡니다.</p>}
        {judge === "Y" && (
          <p className={form.notice}>
            이 확보까지 더해야 장부와 맞습니다. 풀면 재고의 {label(RECON_BUCKET, e.reconciliationBucketCd)} 수량도 줄어 승인이 필요합니다.
            {!canApprove && " 최고 관리자에게 요청하세요."}
          </p>
        )}
        {judge === "X" && <p className={form.alert} role="alert">이 확보를 빼거나 더해도 장부와 맞지 않아 정정할 수 없습니다.</p>}
        {canApprove && judge !== "N" && judge !== "X" && picked !== null && <RequesterField value={requester} onChange={setRequester} required={judge === "Y"} />}
        <MemoField value={memo} onChange={setMemo} label="판단 내용 (필수)" maxLength={MEMO_MAX} />
        <p className={form.small}>그 확보의 주문이 정말 취소·출고됐는지 먼저 확인하세요. 살아 있는 주문의 확보를 풀면 출고할 때 재고가 모자랍니다. 차이 {signed(e.lastDifferenceQty)}.</p>
      </form>
    </Dialog>
  );
}

/** 조정 없음(대사·현장 발견)·처리 완료(감시 신호) (㉑, IM-300 A). 화면에서 본 행 버전과 다르면 409 */
export function CloseDialog({ exception: e, kind, onClose, onDone }: { exception: StockException; kind: "no-adjustment" | "resolve"; onClose: () => void; onDone: (text: string) => void }) {
  const refresh = useStockRefresh();
  const [memo, setMemo] = useState("");
  const name = kind === "resolve" ? "처리 완료" : "조정 없음";
  const m = useMutation({
    mutationFn: () => closeException(e.stockExceptionId, kind, memo.trim(), e.rowVer),
    onSuccess: () => (refresh(), onDone(`${name}으로 끝냈습니다.`)),
    onError: refresh,
  });
  return (
    <Dialog title={name} open onClose={onClose} actions={<DialogActions formId={FORM} busy={m.isPending} ok={memo.trim() !== ""} okText={name} onCancel={onClose} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(ev) => (ev.preventDefault(), m.mutate())}>
        <p className={styles.lead}>{productName(e)}</p>
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
        <MemoField value={memo} onChange={setMemo} label="확인 내용 (필수)" maxLength={MEMO_MAX} />
        <p className={form.small}>재고 수량은 바뀌지 않습니다.</p>
      </form>
    </Dialog>
  );
}

/** 다시 찾아도 없는 피킹 결품을 닫기 (STB-121, IM-1601 A). 재고는 결품 때 이미 빠졌으므로 바꾸지 않는다. 찾아본 곳과 까닭은 처리 내용에 남는다 */
export function PickShortageCloseDialog({ exception: e, onClose, onDone }: { exception: StockException; onClose: () => void; onDone: (text: string) => void }) {
  const refresh = useStockRefresh();
  const [place, setPlace] = useState("");
  const [why, setWhy] = useState("");
  const locations = [...new Set(place.split(",").map((x) => x.trim()).filter(Boolean))];
  const wrong = locations.length > 10 ? "위치는 10곳까지 적습니다." : locations.some((x) => x.length > 20 || /[[\]]/.test(x)) ? "한 곳은 20자까지이고 대괄호는 쓸 수 없습니다. 여러 곳은 쉼표로 나누세요." : "";
  const sent = useRef(false);   // 빠르게 두 번 눌러도 한 번만
  const qty = num(e.pickShortageQty);
  const m = useMutation({
    mutationFn: () => closePickShortage(e.stockExceptionId, { locations, handlingCn: why.trim(), rowVer: e.rowVer }),
    onSuccess: () => (refresh(), onDone(`못 찾은 결품 ${qty}장을 닫았습니다. 재고는 바뀌지 않았습니다.`)),
    onError: refresh,
    onSettled: () => { sent.current = false; },
  });
  const ok = locations.length > 0 && !wrong && why.trim() !== "";
  const submit = () => {
    if (!ok || sent.current) return;
    sent.current = true;
    m.mutate();
  };
  return (
    <Dialog title="못 찾은 결품 닫기" open onClose={onClose} actions={<DialogActions formId={FORM} busy={m.isPending} ok={ok} okText={`결품 ${qty}장 닫기`} onCancel={onClose} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(ev) => (ev.preventDefault(), submit())}>
        <p className={styles.lead}>{productName(e)} · {e.warehouseNm ?? "-"} · 지금 정상 {num(e.normalQty)} · 할당 {num(e.allocatedQty)}</p>
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
        <p className={form.notice}>재고는 결품을 등록할 때 {qty}장을 이미 뺐습니다. 닫아도 더 줄지 않습니다.</p>
        <label className={form.field}>
          <span>확인한 위치 (필수, 여러 곳은 쉼표로)</span>
          <input className={form.control} maxLength={220} value={place} aria-invalid={!!wrong || undefined} onChange={(ev) => setPlace(ev.target.value)} placeholder="A-01-02, A-01-03, 반품 대기 구역" />
        </label>
        {wrong && <p className={form.alert} role="alert">{wrong}</p>}
        <MemoField value={why} onChange={setWhy} label="어떻게 찾아봤고 왜 닫나 (필수)" maxLength={MEMO_MAX} />
        <p className={form.small}>담당자와 시각은 저절로 남습니다. 뒤에 물건을 찾으면 재고 상세에서 현장 발견을 새로 등록해 되돌립니다.</p>
      </form>
    </Dialog>
  );
}
