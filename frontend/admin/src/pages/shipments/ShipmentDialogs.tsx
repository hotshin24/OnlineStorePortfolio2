import { useState, type ReactNode } from "react";
import { Link } from "react-router";
import { useMutation, useQueries, useQuery, useQueryClient } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { DialogActions, MemoField, SelectField } from "../../components/ui/DialogParts";
import { isApiError } from "../../lib/api";
import { errorText } from "../../lib/errors";
import { reasonReady, useAccessReason } from "../../lib/accessReason";
import type { Row } from "../../lib/orders";
import {
  cancelNonOrder, cancelWarehouseWork, confirmDispatchCancel, confirmShortage, createShipment, dispatchShipment, fetchShipment, fetchShipments, issueWaybill, markDelivered,
  reissueWaybill, releaseRequest, reportPickShortage, requestDispatchCancel, requestMissingReship, revertDelivered, unmaskShipment, verifyPack,
  sendDelayNotice, withdrawDispatchCancel, itemName, toPack, resolveShipmentCheck, resolveWaybillCheck, returnFoundItem, foundLeft, voidDispatch, correctShippedAt, type VoidResult, type CancelResult, type ShipmentUnmasked, type WorkResult,
} from "../../lib/shipments";
import {
  ACCESS_REASON, BOX_SIZE, DAMAGE_CAUSE, label, PACK_VERIFICATION_METHOD, SHIPMENT_CANCEL_REASON, SHIPMENT_MANUAL_CHECK_REASON, SHIPMENT_REQUEST_STATUS,
  SHORTAGE_CAUSE, WAYBILL_MANUAL_CHECK_REASON, DISPATCH_VOID_REASON, WAYBILL_STATUS,
} from "../../config/codes";
import { dateTime, num } from "../../lib/format";
import form from "../../components/ui/Form.module.css";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import { Select } from "../../components/ui/Select";

// 관리자 04 출고 작업·배송 처리 창 (IM-576 A·IM-577 A·IM-580 A). 관리자 03 처리 창(IM-574 A)과 같은 모양:
// 첫 줄 요약 + API가 요구하는 근거·사유 칸, 성공·실패 모두 출고 상세·목록을 다시 읽는다. 막힌 처리(done = false)는 사유를 보이고 닫지 않는다.
const FORM = "shipment-dialog-form";

function useRefresh() {
  const qc = useQueryClient();
  return () => {
    for (const k of ["shipment", "shipments", "order", "orders", "payments", "refunds", "paymentExceptions"]) qc.invalidateQueries({ queryKey: [k] });
  };
}

function Blocked({ r }: { r: WorkResult | null }) {
  if (!r || r.done) return null;
  return (
    <p className={form.alert} role="alert">
      처리하지 못했습니다: {r.message ?? label(SHIPMENT_MANUAL_CHECK_REASON, r.blockedReasonCd)}
    </p>
  );
}

function Shell({ title, onClose, busy, ok, okText, children, wide }: { title: string; onClose: () => void; busy: boolean; ok: boolean; okText: string; children: ReactNode; wide?: boolean }) {
  return (
    <Dialog title={title} open onClose={onClose} wide={wide} actions={<DialogActions formId={FORM} busy={busy} ok={ok} okText={okText} onCancel={onClose} />}>
      {children}
    </Dialog>
  );
}

/** ① 작업 지시 (출고 대기 → 창고 작업 중). 계약 서면 교부 전이면 409, 주문 보류면 요청을 보류하고 done = false */
export function ReleaseDialog({ request, onClose }: { request: Row; onClose: () => void }) {
  const refresh = useRefresh();
  const [res, setRes] = useState<WorkResult | null>(null);
  const m = useMutation({
    mutationFn: () => releaseRequest(Number(request.SHIPMENT_REQUEST_ID)),
    onSuccess: (r) => (refresh(), r.done ? onClose() : setRes(r)),
    onError: refresh,
  });
  return (
    <Shell title="작업 지시" onClose={onClose} busy={m.isPending} ok okText="작업 지시">
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={styles.lead}>
          출고 요청 #{String(request.SHIPMENT_REQUEST_ID)} · {label(SHIPMENT_REQUEST_STATUS, request.SHIPMENT_REQUEST_STATUS_CD)} → 창고 작업 중
        </p>
        <p className={form.small}>계약 서면을 아직 보내지 않은 주문은 막힙니다. 주문이 보류 중이면 이 요청도 보류됩니다.</p>
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
        <Blocked r={res} />
      </form>
    </Shell>
  );
}

/** 박스에 담을 줄 표 (②·③ 창이 함께 씀). qty는 줄 ID → 입력 값 */
function BoxLines({ items, qty, setQty }: { items: Row[]; qty: Record<number, string>; setQty: (f: (q: Record<number, string>) => Record<number, string>) => void }) {
  return (
    <table className={table.table}>
      <thead>
        <tr>
          <th>상품</th>
          <th className={table.num}>담을 수 있는 수량</th>
          <th className={table.num}>이 박스에</th>
        </tr>
      </thead>
      <tbody>
        {items.map((i) => {
          const id = Number(i.SHIPMENT_REQUEST_ITEM_ID);
          return (
            <tr key={id}>
              <td>
                {itemName(i)}
                <span className={styles.muted}> · 요청 #{String(i.SHIPMENT_REQUEST_ID ?? "")}</span>
                {i.BUNDLE_DELIVERY_YN === "N" && <span className={table.badge}>묶음 불가</span>}
              </td>
              <td className={table.num}>{toPack(i)}</td>
              <td className={table.num}>
                <input
                  className={`${form.control} ${styles.qty}`}
                  inputMode="numeric"
                  aria-label={`${itemName(i)} 담을 수량`}
                  value={qty[id] ?? "0"}
                  onChange={(e) => setQty((q) => ({ ...q, [id]: e.target.value.replace(/[^0-9]/g, "") }))}
                />
              </td>
            </tr>
          );
        })}
      </tbody>
    </table>
  );
}

/** 처음 값: 담을 수 있는 수량 전부, 묶음 배송 불가 줄이 있으면 그 줄 하나만 (DC-175 A) */
function firstQty(items: Row[]): Record<number, string> {
  const solo = items.find((i) => i.BUNDLE_DELIVERY_YN === "N");
  return Object.fromEntries(items.map((i) => [Number(i.SHIPMENT_REQUEST_ITEM_ID), solo ? (i === solo ? String(toPack(i)) : "0") : String(toPack(i))]));
}

/**
 * 창에서 처음 본 요청 상품을 그대로 쓴다 (STB-94). 답이 끊기면 상세를 다시 읽는데, 그때 새 행 버전을 받아 다시 누르면 같은 박스가 한 번 더 생긴다.
 * 처음 본 행 버전으로 보내야 서버가 "이미 처리됨"으로 거절한다.
 */
function useFirstSeen(items: Row[]): Row[] {
  const [seen] = useState(() => new Map<number, Row>());
  return items.map((i) => {
    const id = Number(i.SHIPMENT_REQUEST_ITEM_ID);
    if (!seen.has(id)) seen.set(id, i);
    return seen.get(id)!;
  });
}

/** 처음 본 값으로만 보내는 창의 오류 문구: 같은 창에서 다시 눌러도 받지 않으므로 서버가 준 안내(닫고 확인)를 그대로 보인다 */
function seenErrorText(e: unknown): string {
  return isApiError(e) && e.code === "ROW_VERSION_CONFLICT" ? `${e.detail ?? "이미 처리됐을 수 있습니다."} 이 창을 닫고 확인한 뒤 다시 여세요.` : errorText(e);
}

function linesOf(items: Row[], qty: Record<number, string>) {
  return items.map((i) => ({ shipmentRequestItemId: Number(i.SHIPMENT_REQUEST_ITEM_ID), qty: Number(qty[Number(i.SHIPMENT_REQUEST_ITEM_ID)] || 0), rowVer: Number(i.ROW_VER) })).filter((l) => l.qty > 0);
}

/**
 * ② 출고 생성 + 첫 박스 송장 발번 (IM-577 A·IM-580 A 반영 해석): 출고 행은 출고 요청을 가리키지 않고 운송장 줄로만 이어지므로(설계),
 * 출고만 만들고 닫으면 화면에서 다시 찾을 수 없다. 그래서 한 창에서 출고를 만들고 바로 첫 박스를 발번한다.
 * 합포장(DC-24 B): 같은 주문의 창고 작업 중 요청을 고르면 그 요청 상품도 첫 박스 줄에 나오고, 고른 요청마다 한 줄 이상 담아야 한다.
 * 택배사 발번이 실패하면 만든 출고 번호를 기억해 같은 출고로 다시 발번한다(빈 출고가 또 생기지 않게).
 */
export function CreateShipmentDialog({ request, items, onClose }: { request: Row; items: Row[]; onClose: () => void }) {
  const refresh = useRefresh();
  const reason = useAccessReason();
  const self = Number(request.SHIPMENT_REQUEST_ID);
  const orderNo = request.ORDER_NO ? String(request.ORDER_NO) : "";
  const others = useQuery({
    queryKey: ["shipments", "merge", orderNo],
    queryFn: () => fetchShipments(new URLSearchParams({ orderNo, status: "WAREHOUSE_WORKING", size: "50" }), reason!),
    enabled: orderNo !== "" && reasonReady(reason),
  });
  const candidates = (others.data?.items ?? []).filter((r) => Number(r.SHIPMENT_REQUEST_ID) !== self);
  const [picked, setPicked] = useState<number[]>([]);
  const pickedDetails = useQueries({
    queries: picked.map((id) => ({ queryKey: ["shipment", String(id)], queryFn: () => fetchShipment(String(id), reason!), enabled: reasonReady(reason) })),
  });
  const all = useFirstSeen([...items, ...pickedDetails.flatMap((q) => q.data?.items ?? [])]).filter((i) => toPack(i) > 0);
  const [qty, setQty] = useState<Record<number, string>>(() => firstQty(items.filter((i) => toPack(i) > 0)));
  const [box, setBox] = useState("MEDIUM");
  const [created, setCreated] = useState<{ shipmentId: number; shipmentNo: string } | null>(null);
  const lines = linesOf(all, qty);
  const tooMany = all.some((i) => Number(qty[Number(i.SHIPMENT_REQUEST_ITEM_ID)] || 0) > toPack(i));
  const missing = [self, ...picked].filter((rid) => !all.some((i) => Number(i.SHIPMENT_REQUEST_ID) === rid && Number(qty[Number(i.SHIPMENT_REQUEST_ITEM_ID)] || 0) > 0));
  const loading = pickedDetails.some((q) => q.isPending);
  const m = useMutation({
    mutationFn: async () => {
      let s = created;
      if (!s) {
        const r = await createShipment([self, ...picked]);
        s = { shipmentId: r.shipmentId, shipmentNo: r.shipmentNo };
        setCreated(s);
      }
      return issueWaybill(s.shipmentId, lines, box);
    },
    onSuccess: () => (refresh(), onClose()),
    onError: refresh,
  });
  const toggle = (id: number, on: boolean) => {
    setPicked((s) => (on ? [...s, id] : s.filter((x) => x !== id)));
    if (!on) setQty((q) => Object.fromEntries(Object.entries(q).filter(([k]) => !all.some((i) => Number(i.SHIPMENT_REQUEST_ITEM_ID) === Number(k) && Number(i.SHIPMENT_REQUEST_ID) === id))));
  };
  return (
    <Shell title={created ? `출고 ${created.shipmentNo} 첫 박스 다시 발번` : "출고 생성 · 첫 박스 송장 발번"} onClose={onClose} busy={m.isPending || loading}
      ok={lines.length > 0 && !tooMany && missing.length === 0} okText={created ? "다시 발번" : "출고 생성 · 송장 발번"} wide>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={styles.lead}>출고 요청 #{self}로 출고(출발 대기)를 만들고 첫 박스 송장을 발번합니다. 출고 번호는 서버가 매깁니다.</p>
        {created && <p className={form.notice}>출고 {created.shipmentNo}는 만들어졌고 송장 발번은 끝난 것을 확인하지 못했습니다. 같은 출고로 다시 발번합니다. 박스가 이미 생겼으면 거절되니, 창을 닫고 확인하세요.</p>}
        {m.error && <p className={form.alert} role="alert">{seenErrorText(m.error)}</p>}
        {candidates.length > 0 && !created && (
          <fieldset className={form.fieldset}>
            <legend className={form.legend}>같은 주문의 창고 작업 중 요청을 한 출고로 (합포장)</legend>
            <div className={styles.checkList}>
              {candidates.map((r) => {
                const id = Number(r.SHIPMENT_REQUEST_ID);
                return (
                  <label key={id} className={form.check}>
                    <input type="checkbox" checked={picked.includes(id)} onChange={(e) => toggle(id, e.target.checked)} />
                    요청 #{id} · 요청 {dateTime(r.REQUESTED_AT)}
                  </label>
                );
              })}
            </div>
          </fieldset>
        )}
        {all.find((i) => i.BUNDLE_DELIVERY_YN === "N") && <p className={form.notice}>묶음 배송 불가 상품은 그 줄 하나만 한 박스에 담습니다. 나머지는 다음 박스로 발번하세요.</p>}
        <BoxLines items={all} qty={qty} setQty={setQty} />
        {tooMany && <p className={form.alert}>담을 수 있는 수량보다 많습니다.</p>}
        {missing.length > 0 && !tooMany && <p className={form.alert}>고른 요청마다 첫 박스에 한 줄 이상 담아야 합니다 (요청 #{missing.join(", #")}).</p>}
        <SelectField label="박스 크기 (실제 쓴 박스)" value={box} onChange={setBox} list={BOX_SIZE} />
        <p className={form.small}>받는 사람·주소·서비스 유형·창고가 다른 요청은 서버가 거절합니다.</p>
      </form>
    </Shell>
  );
}

/** ③ 다음 박스 송장 발번 (IM-580 A): 박스 하나씩, 이미 이어진 출고(출발 대기)에 */
export function BoxDialog({ shipment, items, onClose }: { shipment: Row; items: Row[]; onClose: () => void }) {
  const refresh = useRefresh();
  const open = useFirstSeen(items).filter((i) => toPack(i) > 0);
  const [qty, setQty] = useState<Record<number, string>>(() => firstQty(open));
  const [box, setBox] = useState("MEDIUM");
  const lines = linesOf(open, qty);
  const tooMany = open.some((i) => Number(qty[Number(i.SHIPMENT_REQUEST_ITEM_ID)] || 0) > toPack(i));
  const m = useMutation({ mutationFn: () => issueWaybill(Number(shipment.SHIPMENT_ID), lines, box), onSuccess: () => (refresh(), onClose()), onError: refresh });
  return (
    <Shell title="박스·송장 발번" onClose={onClose} busy={m.isPending} ok={lines.length > 0 && !tooMany} okText="송장 발번" wide>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={styles.lead}>출고 {String(shipment.SHIPMENT_NO)} · 다음 박스에 담을 줄과 수량</p>
        {open.find((i) => i.BUNDLE_DELIVERY_YN === "N") && <p className={form.notice}>묶음 배송 불가 상품은 그 줄 하나만 한 박스에 담습니다.</p>}
        {m.error && <p className={form.alert} role="alert">{seenErrorText(m.error)}</p>}
        <BoxLines items={open} qty={qty} setQty={setQty} />
        {tooMany && <p className={form.alert}>담을 수 있는 수량보다 많습니다.</p>}
        <SelectField label="박스 크기 (실제 쓴 박스)" value={box} onChange={setBox} list={BOX_SIZE} />
        <p className={form.small}>택배사 송장 발번은 박스마다 한 번 부릅니다. 택배사 발번에 실패했으면 다시 눌러도 같은 송장을 받습니다. 답을 받지 못했으면 창을 닫고 박스가 생겼는지 먼저 확인하세요.</p>
      </form>
    </Shell>
  );
}

/** ④ 포장 확인 (운송장마다, DC-155 A) */
export function PackDialog({ waybill, onClose }: { waybill: Row; onClose: () => void }) {
  const refresh = useRefresh();
  const [method, setMethod] = useState("BARCODE_SCAN");
  const m = useMutation({ mutationFn: () => verifyPack(Number(waybill.SHIPMENT_WAYBILL_ID), method), onSuccess: () => (refresh(), onClose()), onError: refresh });
  return (
    <Shell title="포장 확인" onClose={onClose} busy={m.isPending} ok okText="포장 확인">
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={styles.lead}>송장 {String(waybill.TRACKING_NO)} · 박스 {label(BOX_SIZE, waybill.BOX_SIZE_CD)}</p>
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
        <SelectField label="확인 방법" value={method} onChange={setMethod} list={PACK_VERIFICATION_METHOD} />
      </form>
    </Shell>
  );
}

/** ⑤ 출발 확정: 재고 출고·주문 상품 출고를 한 번에. 막히면 출고 예외 사유를 보임 (IM-62 B) */
export function DispatchDialog({ shipment, waybillCnt, onClose }: { shipment: Row; waybillCnt: number; onClose: () => void }) {
  const refresh = useRefresh();
  const [res, setRes] = useState<WorkResult | null>(null);
  const m = useMutation({ mutationFn: () => dispatchShipment(Number(shipment.SHIPMENT_ID)), onSuccess: (r) => (refresh(), r.done ? onClose() : setRes(r)), onError: refresh });
  return (
    <Shell title="출발 확정" onClose={onClose} busy={m.isPending} ok okText="출발 확정">
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={styles.lead}>
          출고 {String(shipment.SHIPMENT_NO)} · 박스 {waybillCnt}개가 창고를 떠납니다
        </p>
        <p className={form.small}>재고가 출고되고 주문 상품이 출고로 바뀌며, 고객에게 출고 안내가 갑니다. 되돌리려면 이 화면의 [출고 확정 무효]를 씁니다(배송 완료 전).</p>
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
        <Blocked r={res} />
      </form>
    </Shell>
  );
}

/** ⑥ 피킹 결품 (IM-81 A~IM-84 A): 결품 수량만 주문 취소·부분 환불 */
export function PickShortageDialog({ item, onClose }: { item: Row; onClose: () => void }) {
  const refresh = useRefresh();
  const [qty, setQty] = useState("1");
  const [notice, setNotice] = useState("");
  const left = Number(item.REMAINING_SHIP_QTY ?? 0);
  const valid = /^[A-Za-z0-9]{8,40}$/.test(notice.trim());
  const m = useMutation({ mutationFn: () => reportPickShortage(Number(item.SHIPMENT_REQUEST_ITEM_ID), Number(qty), notice.trim()), onSuccess: () => (refresh(), onClose()), onError: refresh });
  return (
    <Shell title="피킹 결품" onClose={onClose} busy={m.isPending} ok={Number(qty) >= 1 && Number(qty) <= left && valid} okText="결품 처리">
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={styles.lead}>
          {itemName(item)} · 남은 출고 {left}개
        </p>
        <p className={form.small}>결품 수량만큼 재고 확보를 풀고 실사 조정·현장 발견 예외를 남기며, 주문 상품을 그만큼 취소하고 부분 환불을 요청합니다.</p>
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
        <div className={styles.pair}>
          <label className={form.field}>
            <span>결품 수량</span>
            <input className={form.control} inputMode="numeric" value={qty} onChange={(e) => setQty(e.target.value.replace(/[^0-9]/g, ""))} />
          </label>
          <label className={form.field}>
            <span>결품 통지 번호 (영문·숫자 8~40자)</span>
            <input className={form.control} maxLength={40} value={notice} onChange={(e) => setNotice(e.target.value)} placeholder="PS20261216A1" />
          </label>
        </div>
        <p className={form.small}>같은 통지 번호로 다시 보내면 한 번만 처리됩니다.</p>
      </form>
    </Shell>
  );
}

/** 지금(초까지). 분으로 자르면 같은 분에 출발한 출고보다 앞서 서버가 거절한다 */
function nowLocal(): string {
  const d = new Date();
  return new Date(d.getTime() - d.getTimezoneOffset() * 60000).toISOString().slice(0, 19);
}

/** ⑧ 배송 완료 입력 (IM-101 A~IM-105 A): 출고 일시 ~ 지금 사이, 확인 근거 필수 */
export function DeliverDialog({ waybill, shippedAt, onClose }: { waybill: Row; shippedAt: unknown; onClose: () => void }) {
  const refresh = useRefresh();
  const [at, setAt] = useState(nowLocal);
  const [basis, setBasis] = useState("택배사 조회 화면에서 배송 완료 확인");
  const m = useMutation({ mutationFn: () => markDelivered(Number(waybill.SHIPMENT_WAYBILL_ID), at.length === 16 ? `${at}:00` : at, basis.trim()), onSuccess: () => (refresh(), onClose()), onError: refresh });
  return (
    <Shell title="배송 완료 입력" onClose={onClose} busy={m.isPending} ok={at !== "" && basis.trim() !== ""} okText="배송 완료">
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={styles.lead}>
          송장 {String(waybill.TRACKING_NO)} · 출고 {dateTime(shippedAt)}
        </p>
        <p className={form.small}>주문 상품은 받은 수량이 필요 수량에 닿으면 배송 완료가 되고, 고객에게 배송 완료 안내가 갑니다. 7일 뒤 자동 구매 확정됩니다.</p>
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
        <label className={form.field}>
          <span>배송 완료 일시 (출고 일시 ~ 지금)</span>
          <input type="datetime-local" step={1} className={form.control} value={at} onChange={(e) => setAt(e.target.value)} />
        </label>
        <MemoField label="확인 근거 (필수)" value={basis} onChange={setBasis} maxLength={167} />
      </form>
    </Shell>
  );
}

/** ⑨ 배송 완료 되돌림 (DC-188 A, IM-109 A): 구매 확정 뒤면 운송장 예외로 넘어감 */
export function RevertDialog({ waybill, onClose }: { waybill: Row; onClose: () => void }) {
  const refresh = useRefresh();
  const [reason, setReason] = useState("");
  const [res, setRes] = useState<string | null>(null);
  const m = useMutation({
    mutationFn: () => revertDelivered(Number(waybill.SHIPMENT_WAYBILL_ID), reason.trim()),
    onSuccess: (r) => (refresh(), r.done ? onClose() : setRes(r.blockedReasonCd === "PURCHASE_CONFIRMED" ? "구매 확정된 상품이 있어 되돌리지 않고 운송장 예외로 올렸습니다." : String(r.blockedReasonCd))),
    onError: refresh,
  });
  return (
    <Shell title="배송 완료 되돌림" onClose={onClose} busy={m.isPending} ok={reason.trim() !== "" && !res} okText="되돌림">
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={styles.lead}>
          송장 {String(waybill.TRACKING_NO)} · 배송 완료 {dateTime(waybill.DELIVERED_AT)}
        </p>
        <p className={form.small}>운송장을 직전 상태로 돌리고, 주문 상품이 필요 수량에 못 미치면 배송 완료 → 출고로 정정합니다.</p>
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
        {res && <p className={form.notice}>{res}</p>}
        <MemoField label="되돌리는 사유 (필수)" value={reason} onChange={setReason} maxLength={167} />
      </form>
    </Shell>
  );
}

/** ⑩ 미수령 확정 (IM-126 A~IM-132 A): 줄마다 미수령·훼손과 원인, 근거 필수 */
export function ShortageDialog({ waybill, lines, items, onClose }: { waybill: Row; lines: Row[]; items: Row[]; onClose: () => void }) {
  const refresh = useRefresh();
  type L = { shortage: string; cause: string; damaged: string; damageCause: string };
  const [v, setV] = useState<Record<number, L>>(() =>
    Object.fromEntries(
      lines.map((l) => {
        const q = Number(l.CONFIRMED_SHORTAGE_QTY ?? 0);
        return [Number(l.SHIPMENT_REQUEST_ITEM_ID), { shortage: String(q), cause: q > 0 ? String(l.SHORTAGE_CAUSE_CD ?? "WAREHOUSE_OMISSION") : "NO_SHORTAGE", damaged: "0", damageCause: "" }];
      }),
    ),
  );
  const [basis, setBasis] = useState("");
  const set = (id: number, k: keyof L, val: string) => setV((s) => ({ ...s, [id]: { ...s[id], [k]: val } }));
  const m = useMutation({
    mutationFn: () =>
      confirmShortage(
        Number(waybill.SHIPMENT_WAYBILL_ID),
        lines.map((l) => {
          const x = v[Number(l.SHIPMENT_REQUEST_ITEM_ID)];
          return { shipmentRequestItemId: Number(l.SHIPMENT_REQUEST_ITEM_ID), shortageQty: Number(x.shortage || 0), shortageCauseCd: x.cause, confirmedDamagedQty: Number(x.damaged || 0), damageCauseCd: Number(x.damaged || 0) > 0 ? x.damageCause || null : null };
        }),
        basis.trim(),
      ),
    onSuccess: () => (refresh(), onClose()),
    onError: refresh,
  });
  const byId = new Map(items.map((i) => [Number(i.SHIPMENT_REQUEST_ITEM_ID), i]));
  return (
    <Shell title="미수령 확정" onClose={onClose} busy={m.isPending} ok={basis.trim() !== ""} okText="확정" wide>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={styles.lead}>송장 {String(waybill.TRACKING_NO)} · 배송 완료 운송장의 줄마다 받지 못한 수량</p>
        <p className={form.small}>늘리면 주문 상품이 배송 완료 → 출고로 돌아가고, 줄이면 다시 판정합니다. 이미 재발송한 수량보다 작게 줄일 수 없습니다. 구매 확정 뒤면 운송장 예외로 올라갑니다.</p>
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
        <table className={table.table}>
          <thead>
            <tr>
              <th>상품</th>
              <th className={table.num}>담음</th>
              <th className={table.num}>미수령</th>
              <th>원인</th>
              <th className={table.num}>훼손</th>
              <th>훼손 원인</th>
            </tr>
          </thead>
          <tbody>
            {lines.map((l) => {
              const id = Number(l.SHIPMENT_REQUEST_ITEM_ID);
              const x = v[id];
              return (
                <tr key={id}>
                  <td>{itemName(byId.get(id))}</td>
                  <td className={table.num}>{num(l.PACKED_QTY)}</td>
                  <td className={table.num}>
                    <input className={`${form.control} ${styles.qty}`} inputMode="numeric" aria-label="미수령 수량" value={x.shortage} onChange={(e) => set(id, "shortage", e.target.value.replace(/[^0-9]/g, ""))} />
                  </td>
                  <td>
                    <Select size="small" ariaLabel="미수령 원인" value={x.cause} onChange={(v) => set(id, "cause", v)} options={SHORTAGE_CAUSE} />
                  </td>
                  <td className={table.num}>
                    <input className={`${form.control} ${styles.qty}`} inputMode="numeric" aria-label="훼손 수량" value={x.damaged} onChange={(e) => set(id, "damaged", e.target.value.replace(/[^0-9]/g, ""))} />
                  </td>
                  <td>
                    <Select size="small" ariaLabel="훼손 원인" value={x.damageCause} onChange={(v) => set(id, "damageCause", v)} disabled={Number(x.damaged || 0) === 0} options={DAMAGE_CAUSE} empty="-" />
                  </td>
                </tr>
              );
            })}
          </tbody>
        </table>
        <MemoField label="확인 근거 (필수, 예: 고객 사진·창고 CCTV)" value={basis} onChange={setBasis} maxLength={167} />
      </form>
    </Shell>
  );
}

/** ⑪ 출고 누락 재발송 (IM-133 A~IM-136 A): 확정 미수령 − 이미 재발송한 수량까지, 새 출고 요청(출고 센터에서 바로 할당) */
export function ReshipDialog({ waybill, lines, items, onClose }: { waybill: Row; lines: Row[]; items: Row[]; onClose: () => void }) {
  const refresh = useRefresh();
  const avail = (l: Row) => Math.max(0, Number(l.CONFIRMED_SHORTAGE_QTY ?? 0) - Number(l.SHORTAGE_RESHIPMENT_REQUEST_QTY ?? 0));
  const open = lines.filter((l) => avail(l) > 0);
  const [qty, setQty] = useState<Record<number, string>>(() => Object.fromEntries(open.map((l) => [Number(l.SHIPMENT_REQUEST_ITEM_ID), String(avail(l))])));
  const body = open.map((l) => ({ shipmentRequestItemId: Number(l.SHIPMENT_REQUEST_ITEM_ID), qty: Number(qty[Number(l.SHIPMENT_REQUEST_ITEM_ID)] || 0), rowVer: Number(l.ROW_VER) })).filter((x) => x.qty > 0);
  const over = open.some((l) => Number(qty[Number(l.SHIPMENT_REQUEST_ITEM_ID)] || 0) > avail(l));
  const [done, setDone] = useState<number | null>(null);
  const m = useMutation({ mutationFn: () => requestMissingReship(Number(waybill.SHIPMENT_WAYBILL_ID), body), onSuccess: (r) => (refresh(), setDone(r.shipmentRequestId)), onError: refresh });
  const byId = new Map(items.map((i) => [Number(i.SHIPMENT_REQUEST_ITEM_ID), i]));
  return (
    <Dialog
      title="출고 누락 재발송"
      open
      onClose={onClose}
      wide
      actions={done ? <button type="button" className={styles.ok} onClick={onClose}>닫기</button> : <DialogActions formId={FORM} busy={m.isPending} ok={body.length > 0 && !over} okText="재발송 요청" onCancel={onClose} />}
    >
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={styles.lead}>송장 {String(waybill.TRACKING_NO)} · 창고 포장 누락으로 확정한 수량을 다시 보냅니다</p>
        {m.error && <p className={form.alert} role="alert">{seenErrorText(m.error)}</p>}
        {done ? (
          <p className={form.notice}>
            새 출고 요청 #{done}을 만들었습니다. <Link to={`/shipments/${done}`} onClick={onClose}>새 요청 열기</Link>
          </p>
        ) : open.length === 0 ? (
          <p className={form.small}>재발송할 수 있는 미수령 수량이 없습니다. 먼저 미수령을 확정하세요.</p>
        ) : (
          <table className={table.table}>
            <thead>
              <tr>
                <th>상품</th>
                <th className={table.num}>재발송 가능</th>
                <th className={table.num}>보낼 수량</th>
              </tr>
            </thead>
            <tbody>
              {open.map((l) => {
                const id = Number(l.SHIPMENT_REQUEST_ITEM_ID);
                return (
                  <tr key={id}>
                    <td>{itemName(byId.get(id))}</td>
                    <td className={table.num}>{avail(l)}</td>
                    <td className={table.num}>
                      <input className={`${form.control} ${styles.qty}`} inputMode="numeric" aria-label="보낼 수량" value={qty[id] ?? "0"} onChange={(e) => setQty((q) => ({ ...q, [id]: e.target.value.replace(/[^0-9]/g, "") }))} />
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        )}
      </form>
    </Dialog>
  );
}

const GROUPS: [string, string][] = [
  ["RECIPIENT_CONTACT", "받는 사람 (이름·휴대폰)"],
  ["DELIVERY_ADDRESS", "배송지 (상세 주소·공동현관·배송 요청)"],
];

/** 가림 해제 (권한 DLV_SHIPMENT PII_UNMASK, 구현 IM-316 A): 출고가 있으면 출고 행마다 송장 수령인, 출고 전이면 주문 배송지 */
export function ShipmentUnmaskDialog({ id, onClose, onDone }: { id: string; onClose: () => void; onDone: (u: ShipmentUnmasked) => void }) {
  const reason = useAccessReason();
  const [groups, setGroups] = useState<string[]>([]);
  const m = useMutation({ mutationFn: () => unmaskShipment(id, groups, reason!), onSuccess: (u) => (onDone(u), onClose()) });
  return (
    <Dialog title="개인정보 가림 해제" open onClose={onClose} actions={<DialogActions formId={FORM} busy={m.isPending} ok={groups.length > 0 && reasonReady(reason)} okText="가림 해제" onCancel={onClose} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={form.small}>고른 항목만 원문을 보입니다. 열람 사유 "{reason ? label(ACCESS_REASON, reason.code) : "없음"}"로 개인정보 접속 기록(가림 해제)에 남습니다.</p>
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
        <fieldset className={form.fieldset}>
          <legend className={form.legend}>볼 항목</legend>
          <div className={styles.checkList}>
            {GROUPS.map(([g, n]) => (
              <label key={g} className={form.check}>
                <input type="checkbox" checked={groups.includes(g)} onChange={(e) => setGroups((s) => (e.target.checked ? [...s, g] : s.filter((x) => x !== g)))} />
                {n}
              </label>
            ))}
          </div>
        </fieldset>
      </form>
    </Dialog>
  );
}

// ── 출발 전 되돌리기 (관리자 24, IM-807 A~IM-810 A, 백엔드 IM-795~IM-802) ──
// 사유 1~167자 필수(작업 로그에 남음). 409(상태가 바뀜)·502(택배사 오류)는 창 안에 서버 문구를 보이고 상세를 다시 읽는다.

const reasonOk = (v: string) => v.trim().length >= 1 && v.trim().length <= 167;

/** 창고 작업 취소: 창고 작업 중 → 출고 대기 (송장 받은 박스·출고 수량이 없을 때만, DC-184 A) */
export function WorkCancelDialog({ request, onClose }: { request: Row; onClose: () => void }) {
  const refresh = useRefresh();
  const [reason, setReason] = useState("");
  const m = useMutation({ mutationFn: () => cancelWarehouseWork(Number(request.SHIPMENT_REQUEST_ID), reason.trim()), onSuccess: () => (refresh(), onClose()), onError: refresh });
  return (
    <Shell title="창고 작업 취소" onClose={onClose} busy={m.isPending} ok={reasonOk(reason)} okText="창고 작업 취소">
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={styles.lead}>
          출고 요청 #{String(request.SHIPMENT_REQUEST_ID)} · {label(SHIPMENT_REQUEST_STATUS, request.SHIPMENT_REQUEST_STATUS_CD)} → 출고 대기
        </p>
        <p className={form.small}>창고 작업 지시를 거둡니다. 송장을 받은 박스가 있으면 막히므로 먼저 출고를 출발 전 취소하세요. 출고 대기가 되면 배송지 변경·고객 취소를 할 수 있습니다.</p>
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
        <MemoField label="사유 (필수, 167자까지)" value={reason} onChange={setReason} maxLength={167} />
      </form>
    </Shell>
  );
}

/** 비주문 출고 취소: 작업 지시 전(출고 대기)일 때만. 잡은 재고를 풀고 받는 사람 정보를 지운다 (배송 DC-234 A) */
export function NonOrderCancelDialog({ request, onClose }: { request: Row; onClose: () => void }) {
  const refresh = useRefresh();
  const [reason, setReason] = useState("");
  const m = useMutation({ mutationFn: () => cancelNonOrder(Number(request.SHIPMENT_REQUEST_ID), reason.trim()), onSuccess: () => (refresh(), onClose()), onError: refresh });
  return (
    <Shell title="비주문 출고 취소" onClose={onClose} busy={m.isPending} ok={reasonOk(reason)} okText="요청 취소">
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={styles.lead}>출고 요청 #{String(request.SHIPMENT_REQUEST_ID)}을 취소합니다.</p>
        <p className={form.small}>잡아 둔 재고가 풀리고 받는 사람 정보가 지워집니다. 되돌릴 수 없으니 다시 보내려면 새로 등록하세요.</p>
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
        <MemoField label="사유 (필수, 167자까지)" value={reason} onChange={setReason} maxLength={167} />
      </form>
    </Shell>
  );
}

/** 배송 지연 안내 보내기 (배송 DC-232 B, 문구 IM-870 A): 자동 안내는 기한 당일 09:00에 한 번, 여기서는 몇 번이든 */
export function DelayNoticeDialog({ request, onClose }: { request: Row; onClose: () => void }) {
  const refresh = useRefresh();
  const m = useMutation({ mutationFn: () => sendDelayNotice(Number(request.SHIPMENT_REQUEST_ID)), onSuccess: () => (refresh(), onClose()), onError: refresh });
  return (
    <Shell title="배송 지연 안내" onClose={onClose} busy={m.isPending} ok okText="보내기">
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={styles.lead}>
          주문 {String(request.ORDER_NO)}의 고객에게 알림톡(안 되면 문자)을 보냅니다.
        </p>
        <p className={form.notice}>출고가 늦어지고 있다는 것과 출고 기한 {String(request.SHIP_DUE_DT).slice(0, 10)}만 적습니다. 새 예정일과 보류 이유는 적지 않습니다.</p>
        <p className={form.small}>마지막 안내: {request.LAST_DELAY_NOTIFIED_AT ? dateTime(request.LAST_DELAY_NOTIFIED_AT) : "아직 없음"}</p>
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Shell>
  );
}

/** 출발 전 취소 요청: 요청한 때부터 출발 확정·다음 박스·재발번을 막는다 (DC-115 A) */
export function CancelRequestDialog({ shipment, onClose }: { shipment: Row; onClose: () => void }) {
  const refresh = useRefresh();
  const [code, setCode] = useState("ADDRESS_CHANGED");
  const [reason, setReason] = useState("");
  const m = useMutation({ mutationFn: () => requestDispatchCancel(Number(shipment.SHIPMENT_ID), code, reason.trim()), onSuccess: () => (refresh(), onClose()), onError: refresh });
  return (
    <Shell title="출발 전 취소 요청" onClose={onClose} busy={m.isPending} ok={reasonOk(reason)} okText="취소 요청">
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={styles.lead}>
          출고 {String(shipment.SHIPMENT_NO)} · 박스 {num(shipment.VALID_WAYBILL_CNT)}개
        </p>
        <p className={form.small}>창고가 박스를 풀 때까지 출발을 막습니다. 박스를 푼 뒤 [취소 확정]하면 택배사 송장을 모두 취소하고 출고를 닫습니다.</p>
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
        <SelectField label="취소 사유" value={code} onChange={setCode} list={SHIPMENT_CANCEL_REASON} />
        <MemoField label="사유 설명 (필수, 167자까지)" value={reason} onChange={setReason} maxLength={167} />
      </form>
    </Shell>
  );
}

/**
 * 출발 전 취소 확정: 유효 송장을 모두 택배사에서 취소하고 출고를 출발 전 취소로. "창고 작업도 취소"면 손대지 않은 요청을 출고 대기로 (IM-808 A:
 * 처음 값은 켜짐, 요청 사유가 출고 재구성이면 꺼짐). 택배사 오류(502)면 다시 확정하면 남은 송장부터 이어서 한다 (IM-809 A).
 */
export function CancelConfirmDialog({ shipment, waybills, onClose, onDone }: { shipment: Row; waybills: Row[]; onClose: () => void; onDone: (r: CancelResult) => void }) {
  const refresh = useRefresh();
  const [cancelWork, setCancelWork] = useState(shipment.SHIPMENT_CANCEL_REASON_CD !== "SHIPMENT_REBUILT");
  const [reason, setReason] = useState("");
  const valid = waybills.filter((w) => w.SHIPMENT_WAYBILL_STATUS_CD !== "WAYBILL_CANCELED");
  const m = useMutation({
    mutationFn: () => confirmDispatchCancel(Number(shipment.SHIPMENT_ID), cancelWork, reason.trim()),
    onSuccess: (r) => (refresh(), onDone(r), onClose()),
    onError: refresh,
  });
  return (
    <Shell title="출발 전 취소 확정" onClose={onClose} busy={m.isPending} ok={reasonOk(reason)} okText="취소 확정">
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={styles.lead}>
          출고 {String(shipment.SHIPMENT_NO)} · {label(SHIPMENT_CANCEL_REASON, shipment.SHIPMENT_CANCEL_REASON_CD)} · 요청 {dateTime(shipment.CANCEL_REQUESTED_AT)}
        </p>
        <p className={form.small}>
          택배사에서 취소할 송장 {valid.length}개: {valid.map((w) => String(w.TRACKING_NO)).join(", ") || "-"}
        </p>
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
        <label className={form.check}>
          <input type="checkbox" checked={cancelWork} onChange={(e) => setCancelWork(e.target.checked)} />
          창고 작업도 취소 (출고 요청을 출고 대기로 되돌림)
        </label>
        <p className={form.small}>끄면 출고 요청은 창고 작업 중으로 남아 새 출고를 만들 수 있습니다. 출고 재구성이면 보통 끕니다.</p>
        <MemoField label="사유 (필수, 167자까지)" value={reason} onChange={setReason} maxLength={167} />
      </form>
    </Shell>
  );
}

/** 출발 전 취소 요청 철회: 택배사 송장 취소가 진행 중이면 서버가 막는다 */
export function CancelWithdrawDialog({ shipment, onClose }: { shipment: Row; onClose: () => void }) {
  const refresh = useRefresh();
  const [reason, setReason] = useState("");
  const m = useMutation({ mutationFn: () => withdrawDispatchCancel(Number(shipment.SHIPMENT_ID), reason.trim()), onSuccess: () => (refresh(), onClose()), onError: refresh });
  return (
    <Shell title="출발 전 취소 요청 철회" onClose={onClose} busy={m.isPending} ok={reasonOk(reason)} okText="요청 철회">
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={styles.lead}>
          출고 {String(shipment.SHIPMENT_NO)} · {label(SHIPMENT_CANCEL_REASON, shipment.SHIPMENT_CANCEL_REASON_CD)} 요청 {dateTime(shipment.CANCEL_REQUESTED_AT)}
        </p>
        <p className={form.small}>요청을 거두면 다시 출발 확정을 할 수 있습니다.</p>
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
        <MemoField label="사유 (필수, 167자까지)" value={reason} onChange={setReason} maxLength={167} />
      </form>
    </Shell>
  );
}

/** 송장 재발번 (IM-810 A): 새 운송장으로 줄을 옮기고 이전 송장을 택배사에서 취소. 상자 규격을 바꾸면 포장 확인을 다시 해야 한다 */
export function ReissueDialog({ waybill, onClose }: { waybill: Row; onClose: () => void }) {
  const refresh = useRefresh();
  const now = String(waybill.BOX_SIZE_CD ?? "MEDIUM");
  const [box, setBox] = useState(now);
  const [reason, setReason] = useState("");
  const m = useMutation({ mutationFn: () => reissueWaybill(Number(waybill.SHIPMENT_WAYBILL_ID), box, reason.trim()), onSuccess: () => (refresh(), onClose()), onError: refresh });
  return (
    <Shell title="송장 재발번" onClose={onClose} busy={m.isPending} ok={reasonOk(reason)} okText="송장 재발번">
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={styles.lead}>
          송장 {String(waybill.TRACKING_NO)} · 박스 {label(BOX_SIZE, waybill.BOX_SIZE_CD)} · 포장 확인 {waybill.PACK_VERIFIED_AT ? dateTime(waybill.PACK_VERIFIED_AT) : "-"}
        </p>
        <p className={form.small}>새 송장을 받고 담긴 상품을 옮긴 뒤 이전 송장을 택배사에서 취소합니다.</p>
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
        <SelectField label="상자 규격" value={box} onChange={setBox} list={BOX_SIZE} />
        {box !== now && <p className={form.notice}>상자 규격을 바꾸면 새 송장의 포장 확인을 다시 해야 합니다.</p>}
        <MemoField label="사유 (필수, 167자까지)" value={reason} onChange={setReason} maxLength={167} />
      </form>
    </Shell>
  );
}

// ── 예외 처리 완료·찾은 상품 되돌리기 (백엔드 IM-894 A·IM-896 A) ──

/** 출고·운송장 예외 처리 완료: 완료 일시만 채우고 사유는 남는다. 같은 사유가 다시 생기면 자동 흐름이 다시 연다 */
export function ManualCheckDialog({ target, row, onClose }: { target: "shipment" | "waybill"; row: Row; onClose: () => void }) {
  const refresh = useRefresh();
  const [reason, setReason] = useState("");
  const code = String(target === "shipment" ? row.SHIPMENT_MANUAL_CHECK_REASON_CD : row.SHIPMENT_WAYBILL_MANUAL_CHECK_REASON_CD);
  const name = target === "shipment" ? label(SHIPMENT_MANUAL_CHECK_REASON, code) : label(WAYBILL_MANUAL_CHECK_REASON, code);
  const m = useMutation({
    mutationFn: () => (target === "shipment"
      ? resolveShipmentCheck(Number(row.SHIPMENT_ID), code, reason.trim())
      : resolveWaybillCheck(Number(row.SHIPMENT_WAYBILL_ID), code, reason.trim())),
    onSuccess: () => (refresh(), onClose()), onError: refresh,
  });
  return (
    <Shell title={target === "shipment" ? "출고 예외 처리 완료" : "운송장 예외 처리 완료"} onClose={onClose} busy={m.isPending} ok={reasonOk(reason)} okText="처리 완료">
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={styles.lead}>{target === "shipment" ? `출고 ${String(row.SHIPMENT_NO)}` : `송장 ${String(row.TRACKING_NO ?? row.SHIPMENT_WAYBILL_ID)}`} · 예외 사유: {name}</p>
        <p className={form.small}>무엇을 확인하고 어떻게 처리했는지 남깁니다(작업 로그). 같은 문제가 다시 생기면 자동으로 다시 열립니다.</p>
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
        <MemoField label="처리 내용 (필수, 167자까지)" value={reason} onChange={setReason} maxLength={167} />
      </form>
    </Shell>
  );
}

/** 창고에서 찾은 상품 되돌리기 (DC-126 A): 출고 원장을 되돌려 바로 팔 수 있는 정상 재고로. 이미 만든 재발송·확정 미수령은 그대로 */
export function FoundItemDialog({ waybill, line, item, onClose }: { waybill: Row; line: Row; item: Row | undefined; onClose: () => void }) {
  const refresh = useRefresh();
  const left = foundLeft(line);
  const [qty, setQty] = useState(String(left));
  const [note, setNote] = useState("");
  const n = Number(qty);
  const m = useMutation({
    mutationFn: () => returnFoundItem(Number(waybill.SHIPMENT_WAYBILL_ID), Number(line.SHIPMENT_REQUEST_ITEM_ID), n, note.trim(), Number(line.ROW_VER)),
    onSuccess: () => (refresh(), onClose()), onError: refresh,
  });
  return (
    <Shell title="창고에서 찾은 상품 되돌리기" onClose={onClose} busy={m.isPending} ok={Number.isInteger(n) && n >= 1 && n <= left && reasonOk(note)} okText="재고로 되돌리기">
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={styles.lead}>송장 {String(waybill.TRACKING_NO ?? waybill.SHIPMENT_WAYBILL_ID)} · {itemName(item)} · 창고 포장 누락 미수령 {num(line.CONFIRMED_SHORTAGE_QTY)}개 중 되돌린 {num(line.SHIPMENT_REVERSED_QTY)}개</p>
        <p className={form.small}>빠뜨렸던 상품을 창고에서 찾았을 때 씁니다. 출고 기록을 되돌려 이 창고의 판매 가능 재고로 돌리고, 이미 보낸 재발송과 확정 미수령은 바꾸지 않습니다.</p>
        <label className={form.field}><span>찾은 수량 (1~{left})</span>
          <input type="number" className={form.control} min={1} max={left} value={qty} onChange={(e) => setQty(e.target.value)} /></label>
        <MemoField label="찾은 내용 (필수, 167자까지, 위치·확인자 등)" value={note} onChange={setNote} maxLength={167} />
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Shell>
  );
}

// ── 출고 확정 무효·출고 일시 정정 (관리자 27, IM-907~IM-909, 백엔드 IM-821~IM-828) ──

/** 박스를 되돌릴 수 있는지: 송장 발번 상태이고 미수령 확정·훼손·재발송이 없음 (서버 DispatchVoidService.targets와 같은 조건) */
function voidBlock(w: Row, lines: Row[]): string | null {
  if (w.SHIPMENT_WAYBILL_STATUS_CD !== "WAYBILL_ISSUED") return `${label(WAYBILL_STATUS, w.SHIPMENT_WAYBILL_STATUS_CD)}라 되돌릴 수 없음`;
  if (lines.some((l) => Number(l.CONFIRMED_SHORTAGE_QTY ?? 0) > 0 || Number(l.SHORTAGE_RESHIPMENT_REQUEST_QTY ?? 0) > 0)) return "미수령 확정·재발송이 있어 되돌릴 수 없음";
  return null;
}

/** 출고 확정 무효 (배송 DC-119 A): 출발로 확정했지만 떠나지 않은 박스. 일부·전부 (IM-908 A), 창고 작업 취소는 "잘못 확정"이면 처음 켜짐 (IM-909 B) */
export function DispatchVoidDialog({ shipment, waybills, lines, items, onClose, onDone }: {
  shipment: Row; waybills: Row[]; lines: Row[]; items: Row[]; onClose: () => void; onDone: (r: VoidResult) => void;
}) {
  const refresh = useRefresh();
  const boxes = waybills.filter((w) => w.SHIPMENT_WAYBILL_STATUS_CD !== "WAYBILL_CANCELED").map((w) => {
    const ls = lines.filter((l) => l.SHIPMENT_WAYBILL_ID === w.SHIPMENT_WAYBILL_ID);
    return { w, ls, block: voidBlock(w, ls) };
  });
  const [chosen, setChosen] = useState<number[]>(() => boxes.filter((b) => !b.block).map((b) => Number(b.w.SHIPMENT_WAYBILL_ID)));
  const [reasonCd, setReasonCd] = useState("");
  const [cancelWork, setCancelWork] = useState(false);
  const [touched, setTouched] = useState(false);
  const [checked, setChecked] = useState(false);
  const [reason, setReason] = useState("");
  const pickReason = (v: string) => { setReasonCd(v); if (!touched) setCancelWork(v === "WRONG_CONFIRM"); };
  const name = (id: unknown) => itemName(items.find((i) => i.SHIPMENT_REQUEST_ITEM_ID === id));
  const m = useMutation({
    mutationFn: () => voidDispatch(Number(shipment.SHIPMENT_ID), { waybillIds: chosen, reasonCd, reasonDesc: reason.trim(), notPickedUpConfirmed: checked, cancelWork }),
    onSuccess: (r) => (refresh(), onDone(r), onClose()),
    onError: refresh,
  });
  const ok = chosen.length > 0 && reasonCd !== "" && checked && reasonOk(reason);
  return (
    <Shell title="출고 확정 무효" onClose={onClose} busy={m.isPending} ok={ok} okText="무효로" wide>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={styles.lead}>출고 {String(shipment.SHIPMENT_NO)} · 출고 {dateTime(shipment.SHIPPED_AT)}</p>
        <p className={form.small}>떠나지 않은 박스의 송장을 택배사에서 취소하고, 재고를 정상으로 되돌려 같은 주문에 다시 잡습니다. 주문 상품은 출고 요청으로 돌아가고, 출고 안내를 받은 회원에게는 출고 취소 안내가 나갑니다.</p>
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
        <fieldset className={form.fieldset}>
          <legend className={form.legend}>되돌릴 박스</legend>
          <div className={table.wrap}>
            <table className={table.table}>
              <thead><tr><th /><th>송장번호</th><th>상태</th><th>담긴 상품</th></tr></thead>
              <tbody>
                {boxes.map(({ w, ls, block }) => {
                  const id = Number(w.SHIPMENT_WAYBILL_ID);
                  return (
                    <tr key={id}>
                      <td><input type="checkbox" aria-label={`송장 ${String(w.TRACKING_NO)}`} disabled={!!block} checked={chosen.includes(id)}
                        onChange={(e) => setChosen((c) => (e.target.checked ? [...c, id] : c.filter((x) => x !== id)))} /></td>
                      <td className={table.nowrap}>{String(w.TRACKING_NO ?? "-")}</td>
                      <td>{label(WAYBILL_STATUS, w.SHIPMENT_WAYBILL_STATUS_CD)}{block && <div className={styles.muted}>{block}</div>}</td>
                      <td>{ls.map((l) => <div key={String(l.SHIPMENT_REQUEST_ITEM_ID)}>{name(l.SHIPMENT_REQUEST_ITEM_ID)} · {num(l.PACKED_QTY)}</div>)}</td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        </fieldset>
        <SelectField label="무효 사유" value={reasonCd} onChange={pickReason} list={DISPATCH_VOID_REASON} empty="고르세요" />
        <label className={form.check}>
          <input type="checkbox" checked={checked} onChange={(e) => setChecked(e.target.checked)} />
          택배사 조회에서 아직 집화 전인 것을 확인했습니다 (필수)
        </label>
        <label className={form.check}>
          <input type="checkbox" checked={cancelWork} onChange={(e) => (setTouched(true), setCancelWork(e.target.checked))} />
          창고 작업도 취소 (출고 수량·송장이 모두 없어진 요청을 출고 대기로)
        </label>
        <p className={form.small}>끄면 출고 요청은 창고 작업 중으로 남아 다시 실어 보낼 수 있습니다. 상차 누락이면 보통 끄고, 잘못 확정이면 켭니다.</p>
        <MemoField label="사유 (필수, 167자까지)" value={reason} onChange={setReason} maxLength={167} />
      </form>
    </Shell>
  );
}

/** 출고 일시 정정 (IM-828 A): 다음 집화에 떠난 출고의 실제 출발 시각. 송장 발급 ~ 지금, 배송 완료 박스가 없을 때만 */
export function ShippedAtDialog({ shipment, onClose, onDone }: { shipment: Row; onClose: () => void; onDone: (t: string) => void }) {
  const refresh = useRefresh();
  const [at, setAt] = useState(String(shipment.SHIPPED_AT ?? "").replace(" ", "T").slice(0, 19));
  const [reason, setReason] = useState("");
  const same = at === String(shipment.SHIPPED_AT ?? "").replace(" ", "T").slice(0, 19);
  const m = useMutation({
    mutationFn: () => correctShippedAt(Number(shipment.SHIPMENT_ID), at.length === 16 ? `${at}:00` : at, reason.trim()),
    onSuccess: () => (refresh(), onDone(`출고 ${String(shipment.SHIPMENT_NO)}의 출고 일시를 ${at.replace("T", " ")}로 고쳤습니다.`), onClose()),
    onError: refresh,
  });
  return (
    <Shell title="출고 일시 정정" onClose={onClose} busy={m.isPending} ok={!!at && !same && reasonOk(reason)} okText="정정">
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={styles.lead}>출고 {String(shipment.SHIPMENT_NO)} · 지금 출고 일시 {dateTime(shipment.SHIPPED_AT)}</p>
        <p className={form.small}>출발 확정 뒤 다음 집화에 실제로 떠났을 때 씁니다. 송장 발급 뒤부터 지금까지만 넣을 수 있고(택배사의 첫 기록이 있으면 그때까지), 주문 상품의 첫 출고 일시도 함께 고칩니다(주문 처리 기록).</p>
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
        <label className={form.field}><span>실제 출고 일시</span>
          <input type="datetime-local" step={1} className={form.control} value={at} onChange={(e) => setAt(e.target.value)} /></label>
        <MemoField label="사유 (필수, 167자까지)" value={reason} onChange={setReason} maxLength={167} />
      </form>
    </Shell>
  );
}
