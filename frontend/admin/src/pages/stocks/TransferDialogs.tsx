import { useState } from "react";
import { useMutation, useQuery } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { DialogActions, MemoField, SelectField } from "../../components/ui/DialogParts";
import { Loading } from "../../components/ui/Loading";
import { errorText } from "../../lib/errors";
import { can, useMe } from "../../lib/session";
import { useStockRefresh } from "../../lib/useStockRefresh";
import { fetchStockOptions, fetchStocks } from "../../lib/stocks";
import {
  arriveTransfer, closeTransfer, confirmShortage, correctArrival, countQty, dispatchTransfer, editTransfer, fetchShortagePreview, inScope, registerTransfer, settleTransferLoss,
  type ShortageItem,
} from "../../lib/stockMoves";
import type { Row } from "../../lib/orders";
import { date, daysAgo, num } from "../../lib/format";
import { DELAY_REASON, WAREHOUSE } from "../../config/codes";
import { RequesterField } from "./RequesterField";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 관리자 06 창고 이동 처리 창 (설계 관리자_재고_입고_화면.pdf 3쪽 ①~⑬, 구현 IM-587 A·IM-588 A). 성공·실패 모두 재고·이동을 다시 읽는다.
// 화면의 검사는 미리 알려 주는 것이고 최종 판단은 서버(잠근 뒤 다시 확인).
const FORM = "transfer-dialog-form";
const QTY_MAX = 100_000;

type DoneProps = { transfer: Row; onClose: () => void; onDone: (text: string) => void };

/** 숫자만. 빈칸은 null */
function parseQty(v: string): number | null {
  return /^\d{1,6}$/.test(v) ? Number(v) : null;
}

function QtyField({ label, value, onChange }: { label: string; value: string; onChange: (v: string) => void }) {
  return (
    <label className={form.field}>
      <span>{label}</span>
      <input className={form.control} inputMode="numeric" value={value} onChange={(e) => onChange(e.target.value.replace(/[^0-9]/g, ""))} />
    </label>
  );
}

function DateField({ label, value, onChange }: { label: string; value: string; onChange: (v: string) => void }) {
  return (
    <label className={form.field}>
      <span>{label}</span>
      <input type="date" className={form.control} value={value} onChange={(e) => onChange(e.target.value)} />
    </label>
  );
}

function Problem({ text }: { text: string | null }) {
  return text ? (
    <p className={form.alert} role="alert">
      {text}
    </p>
  ) : null;
}

function name(t: Row): string {
  return `${t.STYLE_NM} ${t.COLOR_DISPLAY_NM} / ${t.SIZE_CD}`;
}

/** 이동 등록 (①②, IM-588 A): 재고 상세에서 열면 그 재고가 출발, 이동 목록에서 열면 SKU 번호로 출발 재고를 찾는다 */
export function RegisterDialog({ stock, onClose, onDone }: { stock?: Row; onClose: () => void; onDone: (id: number) => void }) {
  const refresh = useStockRefresh();
  const { data: me } = useMe();
  const [skuNo, setSkuNo] = useState("");
  const [searched, setSearched] = useState("");
  const [picked, setPicked] = useState("");
  const [to, setTo] = useState("");
  const [qty, setQty] = useState("");
  const [planned, setPlanned] = useState(daysAgo(-2));
  const found = useQuery({
    queryKey: ["stocks", "transferSource", searched],
    queryFn: () => fetchStocks(new URLSearchParams({ skuNo: searched })),
    enabled: searched !== "",
  });
  // 찾은 재고가 한 창고뿐이면 바로 고른 것으로
  const rows = found.data?.items ?? [];
  const from = stock ?? (rows.length === 1 ? rows[0] : rows.find((r) => String(r.STOCK_ID) === picked));
  const targets = WAREHOUSE.filter(([id]) => id !== String(from?.WAREHOUSE_ID));
  const target = to && targets.some(([id]) => id === to) ? to : (targets[0]?.[0] ?? "");
  const n = parseQty(qty);
  let problem: string | null = null;
  if (from && !inScope(me, from.WAREHOUSE_ID)) problem = "출발 창고 담당만 등록할 수 있습니다.";
  else if (n !== null && (n < 1 || n > QTY_MAX)) problem = "예정 수량은 1~100,000입니다.";
  const m = useMutation({
    mutationFn: () => registerTransfer({ skuId: Number(from!.SKU_ID), fromWarehouseId: Number(from!.WAREHOUSE_ID), toWarehouseId: Number(target), plannedQty: n!, plannedDt: planned }),
    onSuccess: (t) => (refresh(), onDone(t.inboundPlanId)),
    onError: refresh,
  });
  const ok = !!from && n !== null && n >= 1 && planned !== "" && target !== "" && !problem;
  return (
    <Dialog title="창고 이동 등록" open onClose={onClose} actions={<DialogActions formId={FORM} busy={m.isPending} ok={ok} okText="등록" onCancel={onClose} />}>
      {!stock && (
        <form className={styles.zip} onSubmit={(e) => (e.preventDefault(), setPicked(""), setSearched(skuNo.trim()))}>
          <label className={form.field}>
            <span>SKU 번호</span>
            <input className={form.control} value={skuNo} onChange={(e) => setSkuNo(e.target.value)} placeholder="MW26FWKN101-BK-M" />
          </label>
          <button type="submit" className={styles.cancel} disabled={skuNo.trim() === "" || found.isFetching}>
            재고 찾기
          </button>
        </form>
      )}
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <Problem text={found.error ? errorText(found.error) : searched && found.data && rows.length === 0 ? "담당 창고에 이 SKU의 재고가 없습니다." : null} />
        {!stock && rows.length > 1 && (
          <SelectField label="출발 창고" value={picked} onChange={setPicked} list={rows.map((r) => [String(r.STOCK_ID), `${r.WAREHOUSE_NM} · 판매 가능 ${num(r.AVAILABLE_QTY)}`] as const)} empty="고르세요" />
        )}
        {from && (
          <p className={styles.lead}>
            {name(from)} · {from.WAREHOUSE_NM}에서 출발 · 판매 가능 {num(from.AVAILABLE_QTY)} · 주문에 할당 {num(from.ALLOCATED_QTY)}
          </p>
        )}
        <Problem text={m.error ? errorText(m.error) : problem} />
        {from && <SelectField label="도착 창고" value={target} onChange={setTo} list={targets} />}
        <div className={styles.pair}>
          <QtyField label="예정 수량" value={qty} onChange={setQty} />
          <DateField label="도착 예정일" value={planned} onChange={setPlanned} />
        </div>
        <p className={form.small}>등록만으로는 재고가 바뀌지 않습니다. 출발할 때 출발 창고에서 줄어듭니다.</p>
      </form>
    </Dialog>
  );
}

/** 수정 (출발 전만, IM-290 A). 처음 예정일보다 늦추면 지연 사유 필수 */
export function EditDialog({ transfer: t, onClose, onDone }: DoneProps) {
  const refresh = useStockRefresh();
  const [qty, setQty] = useState(String(t.PLANNED_QTY));
  const [planned, setPlanned] = useState(date(t.PLANNED_DT));
  const [delay, setDelay] = useState(String(t.DELAY_REASON_CD ?? ""));
  const n = parseQty(qty);
  const late = planned > date(t.INITIAL_PLANNED_DT);
  const m = useMutation({
    mutationFn: () => editTransfer(Number(t.INBOUND_PLAN_ID), { plannedQty: n!, plannedDt: planned, delayReasonCd: late ? delay : null, rowVer: Number(t.ROW_VER) }),
    onSuccess: () => (refresh(), onDone("이동 계획을 고쳤습니다.")),
    onError: refresh,
  });
  return (
    <Dialog title="이동 계획 수정" open onClose={onClose} actions={<DialogActions formId={FORM} busy={m.isPending} ok={n !== null && n >= 1 && planned !== "" && (!late || delay !== "")} okText="저장" onCancel={onClose} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <Problem text={m.error ? errorText(m.error) : null} />
        <div className={styles.pair}>
          <QtyField label="예정 수량" value={qty} onChange={setQty} />
          <DateField label={`도착 예정일 (처음 ${date(t.INITIAL_PLANNED_DT)})`} value={planned} onChange={setPlanned} />
        </div>
        {late && <SelectField label="늦춘 사유 (필수)" value={delay} onChange={setDelay} list={DELAY_REASON} empty="고르세요" />}
      </form>
    </Dialog>
  );
}

/** 출발 (③~⑥, IM-285 A·IM-292 A): 한 번만. 그 창고에 할당된 주문 확보가 출발 수량 안에서 함께 넘어간다 */
export function DispatchTransferDialog({ transfer: t, onClose, onDone }: DoneProps) {
  const refresh = useStockRefresh();
  const [qty, setQty] = useState(String(t.PLANNED_QTY));
  const n = parseQty(qty);
  const planned = Number(t.PLANNED_QTY);
  const free = Number(t.FROM_AVAILABLE_QTY);
  const movable = Number(t.FROM_MOVABLE_QTY);
  let problem: string | null = null;
  if (n !== null && n > planned) problem = `예정 수량 ${num(planned)}장을 넘을 수 없습니다. 더 보내려면 먼저 예정 수량을 고치세요.`;
  else if (n !== null && n > free + movable) problem = `출발 창고에서 보낼 수 있는 수량은 ${num(free + movable)}장까지입니다.`;
  const m = useMutation({
    mutationFn: () => dispatchTransfer(Number(t.INBOUND_PLAN_ID), n!),
    onSuccess: (r) => (refresh(), onDone(`${num(n)}장이 출발했습니다.${r.moved.length > 0 ? ` 주문 확보 ${countQty(r.moved)}이 함께 넘어갔습니다.` : ""}`)),
    onError: refresh,
  });
  return (
    <Dialog title="출발" open onClose={onClose} actions={<DialogActions formId={FORM} busy={m.isPending} ok={n !== null && n >= 1 && !problem} okText="출발 확정" onCancel={onClose} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={styles.lead}>
          {name(t)} · {t.FROM_WAREHOUSE_NM} 판매 가능 {num(free)} · 주문에 할당 {num(movable)}
        </p>
        <Problem text={m.error ? errorText(m.error) : problem} />
        <QtyField label={`출발 수량 (예정 ${num(planned)})`} value={qty} onChange={setQty} />
        <p className={form.small}>출발은 한 번만 할 수 있고 되돌릴 수 없습니다. 예정보다 적게 보낸 수량은 종료할 때 취소로 정리됩니다.</p>
      </form>
    </Dialog>
  );
}

/** 도착 검수 (⑦~⑩, IM-284 A): 여러 번 나눠 받을 수 있다. 같은 창에서 다시 보내도 요청 키가 같아 한 번만 반영된다 */
export function ArrivalDialog({ transfer: t, onClose, onDone }: DoneProps) {
  const refresh = useStockRefresh();
  const left = Number(t.IN_TRANSIT_QTY);
  const held = Number(t.COMMITTED_QTY);
  const [key] = useState(() => crypto.randomUUID());
  const [good, setGood] = useState(String(left));
  const [bad, setBad] = useState("0");
  const g = parseQty(good || "0") ?? 0;
  const b = parseQty(bad || "0") ?? 0;
  // 어림: 불량 때문에 더 와도 채울 수 없는 수량. 더 올 물건으로 채울 수 있으면 서버가 취소하지 않고 검수 대기로 둔다 (STB-109)
  const short = held - (left - b);
  const m = useMutation({
    mutationFn: () => arriveTransfer(Number(t.INBOUND_PLAN_ID), g, b, key),
    onSuccess: (r) => (
      refresh(),
      onDone(
        `양품 ${num(g)}장, 불량 ${num(b)}장을 받았습니다.${r.converted.length > 0 ? ` 주문 확보 ${countQty(r.converted)}이 출고할 수 있게 됐습니다.` : ""}${r.shortages.length > 0 ? ` 양품이 모자라 주문 확보 ${countQty(r.shortages)}을 풀고 결품으로 처리했습니다.` : ""}${r.transfer.inspectionPendingQty ? ` ${num(r.transfer.inspectionPendingQty)}장은 어느 주문에 쓸지 정해야 합니다. 나머지가 올 때까지 기다리거나 취소를 고르세요.` : ""}`,
      )
    ),
    onError: refresh,
  });
  const problem = g + b > left ? `이동 중 수량 ${num(left)}장을 넘을 수 없습니다.` : null;
  return (
    <Dialog title="도착 검수" open onClose={onClose} actions={<DialogActions formId={FORM} busy={m.isPending} ok={g + b >= 1 && !problem} okText="검수 반영" onCancel={onClose} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={styles.lead}>
          {name(t)} · 이동 중 {num(left)}장{held > 0 && ` · 기다리는 주문 확보 ${num(held)}장`}
        </p>
        <Problem text={m.error ? errorText(m.error) : problem} />
        <div className={styles.pair}>
          <QtyField label="양품" value={good} onChange={setGood} />
          <QtyField label="불량" value={bad} onChange={setBad} />
        </div>
        {!problem && short > 0 && (
          <Problem text={`불량을 빼면 나머지가 모두 와도 기다리는 주문보다 ${num(short)}장 모자랍니다. 채울 수 없는 만큼은 결품으로 취소되고 환불이 시작됩니다.`} />
        )}
        {!problem && short <= 0 && g < held && g + b < left && <p className={form.notice}>기다리는 주문보다 적게 받아도 주문은 취소되지 않습니다. 나눌 수 없는 수량이 남으면 반영한 뒤 기다릴지 취소할지 고릅니다.</p>}
        <p className={form.small}>이번에 도착한 만큼만 넣으세요. 나머지는 다음에 나눠 받을 수 있습니다.</p>
      </form>
    </Dialog>
  );
}

const orderNoOf = (list: Row[], x: ShortageItem) => String(list.find((c) => Number(c.STOCK_COMMITMENT_ID) === x.stockCommitmentId)?.ORDER_NO ?? `확보 #${x.stockCommitmentId}`);

/** 취소될 주문과 채워질 주문 (STB-109). 서버가 지금 상태로 계산한 값만 보인다 */
function ShortageList({ list, commitments, label }: { list: ShortageItem[]; commitments: Row[]; label: string }) {
  if (list.length === 0) return null;
  return (
    <div className={table.wrap} tabIndex={0} role="region" aria-label={label}>
      <table className={table.table}>
        <thead><tr><th scope="col">{label}</th><th scope="col" className={table.num}>수량</th></tr></thead>
        <tbody>{list.map((x) => <tr key={x.stockCommitmentId}><td className={table.nowrap}>{orderNoOf(commitments, x)}</td><td className={table.num}>{num(x.qty)}</td></tr>)}</tbody>
      </table>
    </div>
  );
}

/** 부족분 취소 확정 (대기-58 B, STB-109): 나머지를 기다리면 창만 닫는다. 취소하면 되돌릴 수 없어 취소될 주문을 먼저 보인다 */
export function ShortageDialog({ transfer: t, commitments, onClose, onDone }: DoneProps & { commitments: Row[] }) {
  const refresh = useStockRefresh();
  const id = Number(t.INBOUND_PLAN_ID);
  const [reason, setReason] = useState("");
  const p = useQuery({ queryKey: ["stockTransfer", String(id), "shortage", false], queryFn: () => fetchShortagePreview(id, false), gcTime: 0 });
  const m = useMutation({
    mutationFn: (cancelQty: number) => confirmShortage(id, cancelQty, reason.trim()),
    onSuccess: (r) => (refresh(), onDone(`${r.shortages.length > 0 ? `주문 ${countQty(r.shortages)}을 취소하고 환불을 시작했습니다.` : "취소된 주문은 없습니다."}${r.converted.length > 0 ? ` 주문 확보 ${countQty(r.converted)}이 출고할 수 있게 됐습니다.` : ""}`)),
    onError: () => (refresh(), void p.refetch()),
  });
  const v = p.data;
  return (
    <Dialog title="부족한 주문 정하기" open onClose={onClose}
      actions={<DialogActions formId={FORM} busy={m.isPending} ok={!!v && !p.isFetching && v.heldQty > 0 && reason.trim() !== ""} okText={v ? `${num(v.cancelQty)}장 취소 확정` : "취소 확정"} cancelText="나머지를 기다림" onCancel={onClose} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), v && m.mutate(v.cancelQty))}>
        <p className={styles.lead}>{name(t)} · 아직 오지 않은 수량 {num(t.IN_TRANSIT_QTY)}장</p>
        <Problem text={m.error ? errorText(m.error) : p.error ? errorText(p.error) : null} />
        {p.isLoading && <Loading />}
        {v && (
          <>
            <dl className={table.dl}>
              <dt>검수 대기로 둔 수량</dt>
              <dd>{num(v.heldQty)}장</dd>
              <dt>지금 정하면 취소될 수량</dt>
              <dd>{num(v.cancelQty)}장</dd>
            </dl>
            <ShortageList label="취소될 주문" list={v.cancels} commitments={commitments} />
            <ShortageList label="바로 출고할 주문" list={v.converts} commitments={commitments} />
            <p className={form.notice}>나머지가 오면 취소하지 않고 채울 수 있습니다. 취소하면 되돌릴 수 없고 고객에게 환불됩니다.</p>
          </>
        )}
        <MemoField label="취소하는 까닭 (필수)" value={reason} onChange={setReason} maxLength={334} />
      </form>
    </Dialog>
  );
}

/** 접수 종료·등록 취소 (⑬, IM-287 A). 출발 전이면 등록 취소. 취소될 주문이 있으면 그 수량을 확인해야 닫힌다 (STB-109) */
export function CloseTransferDialog({ transfer: t, commitments, onClose, onDone }: DoneProps & { commitments: Row[] }) {
  const refresh = useStockRefresh();
  const id = Number(t.INBOUND_PLAN_ID);
  const before = Number(t.TRANSFER_SHIPPED_QTY) === 0;
  const left = Number(t.IN_TRANSIT_QTY);
  const title = before ? "등록 취소" : "접수 종료";
  // 출발 전에는 걸린 주문이 없고, 미리 보기는 도착 창고 담당만 부를 수 있다
  const p = useQuery({ queryKey: ["stockTransfer", String(id), "shortage", true], queryFn: () => fetchShortagePreview(id, true), enabled: !before, gcTime: 0 });
  const [agreed, setAgreed] = useState<number | null>(null);
  const cancel = p.data?.cancelQty ?? 0;
  const m = useMutation({
    mutationFn: () => closeTransfer(id, cancel),
    onSuccess: (r) => (
      refresh(),
      onDone(
        before
          ? "이동 등록을 취소했습니다."
          : `접수를 닫았습니다.${left > 0 ? ` 도착하지 않은 ${num(left)}장은 분실 정리가 필요합니다.` : ""}${r.shortages.length > 0 ? ` 주문 확보 ${countQty(r.shortages)}을 풀고 결품으로 처리했습니다.` : ""}`,
      )
    ),
    onError: () => (refresh(), void (before || p.refetch())),
  });
  const ready = before || (!!p.data && !p.isFetching && (cancel === 0 || agreed === cancel));
  return (
    <Dialog title={title} open onClose={onClose} actions={<DialogActions formId={FORM} busy={m.isPending} ok={ready} okText={title} onCancel={onClose} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={styles.lead}>
          {name(t)} · {before ? `예정 ${num(t.PLANNED_QTY)}장, 아직 출발하지 않음` : `출발 ${num(t.TRANSFER_SHIPPED_QTY)}장, 도착 ${num(t.RECEIVED_QTY)}장`}
        </p>
        <Problem text={m.error ? errorText(m.error) : p.error ? errorText(p.error) : null} />
        {!before && left > 0 && <Problem text={`${num(left)}장이 아직 도착하지 않았습니다. 닫으면 더 받을 수 없고 분실 정리로 넘어갑니다.`} />}
        {p.isLoading && <Loading />}
        {p.data && (
          <>
            <ShortageList label="취소될 주문" list={p.data.cancels} commitments={commitments} />
            <ShortageList label="바로 출고할 주문" list={p.data.converts} commitments={commitments} />
          </>
        )}
        {cancel > 0 && (
          <label className={form.check}>
            <input type="checkbox" checked={agreed === cancel} onChange={(e) => setAgreed(e.target.checked ? cancel : null)} />
            위 주문의 {num(cancel)}장이 결품으로 취소되고 환불되는 것을 확인했습니다.
          </label>
        )}
        <p className={form.small}>{before ? "재고는 바뀌지 않습니다. 취소한 이동은 되살릴 수 없고 새로 등록해야 합니다." : "모두 도착했으면 수량 정리까지 한 번에 끝납니다."}</p>
      </form>
    </Dialog>
  );
}

/** 이동 중 분실 정리 (⑪⑫, IM-287 A, 승인 IM-310 A·IM-586 A와 같은 방식) */
export function LossDialog({ transfer: t, onClose, onDone }: DoneProps) {
  const refresh = useStockRefresh();
  const { data: me } = useMe();
  const opt = useQuery({ queryKey: ["stockOptions"], queryFn: fetchStockOptions, staleTime: 300_000 });
  const [memo, setMemo] = useState("");
  const [requester, setRequester] = useState("");
  const lost = Number(t.IN_TRANSIT_QTY);
  const limit = opt.data?.stocktakeApprovalQty;
  const canApprove = can(me, "INV_STOCK", "APPROVE");
  const needApproval = limit !== undefined && lost > limit;
  const m = useMutation({
    mutationFn: () => settleTransferLoss(Number(t.INBOUND_PLAN_ID), memo.trim(), requester ? Number(requester) : null),
    onSuccess: (r) => (refresh(), onDone(`분실 ${num(lost)}장을 정리했습니다 (재고 예외 #${r.stockExceptionId}).`)),
    onError: refresh,
  });
  const ok = memo.trim() !== "" && limit !== undefined && (!needApproval || (canApprove && requester !== ""));
  return (
    <Dialog title="분실 정리" open onClose={onClose} actions={<DialogActions formId={FORM} busy={m.isPending} ok={ok} okText={requester ? "승인하고 정리" : "분실로 정리"} onCancel={onClose} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={styles.lead}>
          {name(t)} · 출발 {num(t.TRANSFER_SHIPPED_QTY)}장 − 도착 {num(t.RECEIVED_QTY)}장 = 분실 {num(lost)}장
        </p>
        <Problem text={m.error ? errorText(m.error) : null} />
        <Problem text={needApproval && !canApprove ? `분실 수량이 승인 기준(${limit}장)을 넘습니다. 최고 관리자에게 요청하세요. 최고 관리자가 이 이동에서 요청 관리자로 나를 지정해 정리합니다.` : null} />
        {canApprove && <RequesterField value={requester} onChange={setRequester} required={needApproval} />}
        <MemoField value={memo} onChange={setMemo} label="확인 내용 (필수, 원장과 예외에 남음)" maxLength={300} />
        <p className={form.small}>되돌릴 수 없습니다. 도착 창고의 실물 수량은 그대로이고, 분실 기록만 원장에 남습니다.</p>
      </form>
    </Dialog>
  );
}

/** 도착 수량 정정 (재고 IC-474 A, 구현 IM-895 A): 잘못 넣은 도착 원장 1행을 올바른 양품·불량으로 되돌려 다시 씀. 수량 정리 전만 */
export function ArrivalCorrectionDialog({ transfer: t, ledger: l, onClose, onDone }: DoneProps & { ledger: Row }) {
  const refresh = useStockRefresh();
  const wasGood = Number(l.NORMAL_DELTA_QTY ?? 0) + Number(l.INSPECTION_PENDING_DELTA_QTY ?? 0);   // 검수 대기로 둔 양품도 도착한 양품 (STB-109)
  const [good, setGood] = useState(String(wasGood));
  const [bad, setBad] = useState(String(l.DEFECTIVE_DELTA_QTY ?? 0));
  const [reason, setReason] = useState("");
  const g = parseQty(good || "0") ?? 0;
  const b = parseQty(bad || "0") ?? 0;
  const same = g === wasGood && b === Number(l.DEFECTIVE_DELTA_QTY ?? 0);
  const m = useMutation({
    mutationFn: () => correctArrival(Number(t.INBOUND_PLAN_ID), Number(l.STOCK_LEDGER_ID), g, b, reason.trim()),
    onSuccess: (r) => (refresh(), onDone(`도착 원장 #${String(l.STOCK_LEDGER_ID)}을 양품 ${num(g)}장, 불량 ${num(b)}장으로 정정했습니다 (정상 ${r.normalDelta >= 0 ? "+" : ""}${r.normalDelta}, 불량 ${r.defectiveDelta >= 0 ? "+" : ""}${r.defectiveDelta}).`)),
    onError: refresh,
  });
  return (
    <Dialog title={`도착 원장 #${String(l.STOCK_LEDGER_ID)} 정정`} open onClose={onClose}
      actions={<DialogActions formId={FORM} busy={m.isPending} ok={!same && g + b >= 0 && reason.trim().length >= 1} okText="정정" onCancel={onClose} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={styles.lead}>{name(t)} · 지금 기록 양품 {num(wasGood)}장, 불량 {num(l.DEFECTIVE_DELTA_QTY)}장</p>
        <Problem text={m.error ? errorText(m.error) : same ? "바뀐 수량이 없습니다." : null} />
        <div className={styles.pair}>
          <QtyField label="올바른 양품" value={good} onChange={setGood} />
          <QtyField label="올바른 불량" value={bad} onChange={setBad} />
        </div>
        <p className={form.small}>이 행을 되돌리는 원장과 올바른 수량의 원장이 함께 남습니다. 이미 주문에 넘긴 양품보다 적게, 출발 수량보다 많게 고칠 수 없습니다. 수량 정리를 마친 뒤의 차이는 실사 조정으로 맞춥니다.</p>
        <MemoField label="정정 사유 (필수, 334자)" value={reason} onChange={setReason} maxLength={334} />
      </form>
    </Dialog>
  );
}
