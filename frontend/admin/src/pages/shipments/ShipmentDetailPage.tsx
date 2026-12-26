
import { OrderFreebies } from "../../components/OrderFreebies";
import { useState, type ReactNode } from "react";
import { Link, useParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { AccessReasonBar } from "../../components/ui/AccessReasonBar";
import { reasonReady, useAccessReason } from "../../lib/accessReason";
import { can, useMe } from "../../lib/session";
import { isApiError } from "../../lib/api";
import { errorText } from "../../lib/errors";
import { carrierCancelOpen, fetchShipment, foundLeft, itemName, shortageLeft, toPack, type CancelResult, type ShipmentUnmasked } from "../../lib/shipments";
import { RETURNABLE, type Row } from "../../lib/orders";
import { date, dateTime, num, phone, shortDateTime } from "../../lib/format";
import {
  BOX_SIZE, DELIVERY_SERVICE_TYPE, DLV_STATUS_CHANGE_REASON, HISTORY_EVENT_TYPE, label, NON_ORDER_TYPE, REQUEST_REASON, SHIPMENT_HOLD_REASON, SHIPMENT_MANUAL_CHECK_REASON,
  ORDER_ITEM_STATUS, SHIPMENT_CANCEL_REASON, SHIPMENT_REQUEST_STATUS, SHIPMENT_STATUS, SHORTAGE_CAUSE, WAREHOUSE, WAYBILL_MANUAL_CHECK_REASON, WAYBILL_STATUS,
} from "../../config/codes";
import {
  BoxDialog, CancelConfirmDialog, CancelRequestDialog, CancelWithdrawDialog, CreateShipmentDialog, DelayNoticeDialog, DeliverDialog, DispatchDialog, NonOrderCancelDialog, PackDialog,
  PickShortageDialog, ReissueDialog, ReleaseDialog, ReshipDialog, RevertDialog, ShipmentUnmaskDialog, ShortageDialog, WorkCancelDialog,
  FoundItemDialog, ManualCheckDialog, DispatchVoidDialog, ShippedAtDialog,
} from "./ShipmentDialogs";
import { MissingRefundDialog } from "./MissingRefundDialog";
import { ReturnDialog } from "../orders/ReturnDialog";
import table from "../../components/ui/Table.module.css";
import { RegisterAccidentButton } from "../accidents/RegisterAccident";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import { Loading } from "../../components/ui/Loading";

// 관리자 04 출고 요청 상세 (설계 관리자_배송_화면.pdf 2쪽 + 관리자_출고작업_화면.pdf ①~⑫ 중 1차, 구현 IM-576~IM-580).
// 출고 작업은 이 쪽의 "출고 작업" 구역에서 지금 단계 단추만 켜진다 (IM-577 A). 처리 단추는 (DLV_SHIPMENT, WRITE)일 때만, 창고 범위는 서버가 본다.
// 출발 전 되돌리기(관리자 24): 단계 아래 "되돌리기" 줄과 운송장 행의 [송장 재발번] (IM-807 A), 택배사 송장 취소가 끝나지 않으면 안내 (IM-809 A).
type Open =
  | { k: "release" | "create" | "unmask" | "workCancel" | "nonOrderCancel" | "delay" }
  | { k: "box" | "dispatch" | "cancelRequest" | "cancelConfirm" | "cancelWithdraw"; shipment: Row }
  | { k: "pack" | "revert" | "reissue"; waybill: Row }
  | { k: "deliver"; waybill: Row; shippedAt: unknown }
  | { k: "shortage" | "reship" | "missingRefund"; waybill: Row; lines: Row[] }
  | { k: "pick"; item: Row }
  | { k: "checkShipment"; shipment: Row }
  | { k: "void" | "shippedAt"; shipment: Row }
  | { k: "checkWaybill"; waybill: Row }
  | { k: "found"; waybill: Row; line: Row }
  | { k: "return"; orderItemId: number }
  | null;

/** 피킹 결품을 받는 요청 상태. 주문 출고와 출고 누락 재발송만 (IM-81 A, STB-78, 그 밖은 서버가 409) */
const PICKABLE = ["READY", "WAREHOUSE_WORKING", "PARTIALLY_SHIPPED"];
/** 배송 완료를 넣을 수 있는 박스. 추적으로 집화·이동까지 반영된 박스도 받는다 (서버 WaybillStep.isOnTheWay와 같음). 반송·분실·취소는 받지 않는다 */
const ON_THE_WAY = ["WAYBILL_ISSUED", "PICKED_UP", "IN_TRANSIT", "OUT_FOR_DELIVERY", "DELIVERY_FAILED"];
/** 떠난 출고: 배송 완료 입력, 출고 확정 무효(남은 박스만, DC-119 A), 출고 일시 정정을 받는 상태 */
const DEPARTED = ["SHIPPED", "IN_TRANSIT", "PARTIALLY_DELIVERED"];

/** 반품할 수 있는 남은 수량: 주문 − 취소 − 이미 반품 (주문 상품 기준, 분할 출고여도 주문 상품 전체, IM-728 A) */
const returnLeft = (i: Row) => Number(i.ORDER_QTY ?? 0) - Number(i.ORDER_CANCELED_QTY ?? 0) - Number(i.ORDER_RETURNED_QTY ?? 0);

export function ShipmentDetailPage() {
  const { id = "" } = useParams();
  const reason = useAccessReason();
  const { data: me } = useMe();
  const ready = reasonReady(reason);
  const [open, setOpen] = useState<Open>(null);
  const [unmasked, setUnmasked] = useState<ShipmentUnmasked | null>(null);
  const [cancelDone, setCancelDone] = useState<CancelResult | null>(null);
  const [notice, setNotice] = useState("");
  const { data, error } = useQuery({ queryKey: ["shipment", id], queryFn: () => fetchShipment(id, reason!), enabled: ready });

  const head = (title: ReactNode, sub?: ReactNode) => (
    <>
      <Link to="/shipments" className={styles.back}>
        ← 출고 목록
      </Link>
      <div className={`${styles.head} ${styles.pageHead}`}>
        <div>
          <h1 className={styles.title}>{title}</h1>
          {sub && <p className={styles.sub}>{sub}</p>}
        </div>
        <AccessReasonBar />
      </div>
    </>
  );
  if (!ready) return (<>{head(`출고 요청 #${id}`)}<p className={form.small}>오른쪽 위 열람 사유를 고르면 출고 요청을 불러옵니다.</p></>);
  if (error)
    return (
      <>
        {head(`출고 요청 #${id}`)}
        <p className={form.alert} role="alert">
          {isApiError(error) && error.code === "SHIPMENT_REQUEST_NOT_FOUND" ? "출고 요청을 찾을 수 없습니다." : errorText(error)}
        </p>
      </>
    );
  if (!data) return (<>{head(`출고 요청 #${id}`)}<Loading /></>);

  const r = data.request;
  const status = String(r.SHIPMENT_REQUEST_STATUS_CD);
  const canWrite = can(me, "DLV_SHIPMENT", "WRITE");
  const canUnmask = can(me, "DLV_SHIPMENT", "PII_UNMASK");
  const itemById = new Map(data.items.map((i) => [Number(i.SHIPMENT_REQUEST_ITEM_ID), i]));
  // 출발 전 취소된 출고와 송장 취소된 운송장은 단계 판정에서 뺀다 (다시 작업 지시 → 출고 생성으로 이어지게, 관리자 24 반영 해석)
  const liveShipments = data.shipments.filter((s) => s.SHIPMENT_STATUS_CD !== "CANCELED_BEFORE_DISPATCH");
  const liveWaybills = data.waybills.filter((w) => w.SHIPMENT_WAYBILL_STATUS_CD !== "WAYBILL_CANCELED" && liveShipments.some((s) => s.SHIPMENT_ID === w.SHIPMENT_ID));
  const pending = data.shipments.find((s) => s.SHIPMENT_STATUS_CD === "AWAITING_DISPATCH");
  const pendingWaybills = pending ? liveWaybills.filter((w) => w.SHIPMENT_ID === pending.SHIPMENT_ID) : [];
  const cancelRequested = !!pending?.CANCEL_REQUESTED_AT;
  const carrierOpen = pending ? data.waybills.some((w) => w.SHIPMENT_ID === pending.SHIPMENT_ID && carrierCancelOpen(w)) : false;
  const workCancelable = status === "WAREHOUSE_WORKING" && !pending && data.items.every((i) => Number(i.SHIPPED_QTY ?? 0) === 0);
  const nonOrder = r.SHIPMENT_REQUEST_REASON_CD === "NON_ORDER";
  // 지연 안내: 아직 다 나가지 않은 회원 주문 출고 요청만 (DC-232 B)
  const delayable = r.SHIPMENT_REQUEST_REASON_CD === "ORDER" && r.MEMBER_ID != null && ["WAITING_STOCK", "READY", "WAREHOUSE_WORKING", "PARTIALLY_SHIPPED"].includes(status);
  const packLeft = data.items.some((i) => toPack(i) > 0);
  const held = Number(r.ACTIVE_HOLD_CNT ?? 0) > 0;
  const close = () => setOpen(null);
  const returning = open?.k === "return" ? data.items.find((i) => Number(i.ORDER_ITEM_ID) === open.orderItemId) : undefined;

  // 출고 작업 단계 (IM-577 A): 지금 할 수 있는 단계만 단추를 켠다
  const steps: { no: string; text: string; on: boolean; done: boolean; act?: () => void; note?: string }[] = [
    {
      no: "①", text: "작업 지시", on: status === "READY" && !held, note: status === "READY" && held ? "보류 중이라 보류가 풀린 뒤 작업 지시" : undefined,
      done: !["READY", "WAITING_AVAILABLE_DATE", "WAITING_PICKUP_ARRIVAL", "WAITING_STOCK"].includes(status), act: () => setOpen({ k: "release" }) },
    { no: "②", text: "출고 생성·첫 박스", on: status === "WAREHOUSE_WORKING" && !pending && packLeft, done: liveShipments.length > 0, act: () => setOpen({ k: "create" }) },
    {
      no: "③", text: "다음 박스 송장", on: !!pending && packLeft && !cancelRequested, done: liveWaybills.length > 0 && !packLeft,
      act: () => pending && setOpen({ k: "box", shipment: pending }),
    },
    {
      no: "④", text: "포장 확인", on: pendingWaybills.some((w) => !w.PACK_VERIFIED_AT), done: liveWaybills.length > 0 && liveWaybills.every((w) => !!w.PACK_VERIFIED_AT),
      note: pendingWaybills.some((w) => !w.PACK_VERIFIED_AT) ? "박스마다 아래 운송장 표에서" : undefined,
    },
    {
      no: "⑤", text: "출발 확정", on: !!pending && pendingWaybills.length > 0 && !cancelRequested, done: data.shipments.some((s) => !!s.SHIPPED_AT),
      act: () => pending && setOpen({ k: "dispatch", shipment: pending }), note: cancelRequested ? "출발 전 취소 요청 중이라 막힘" : undefined,
    },
  ];

  return (
    <>
      {head(
        <>
          출고 요청 #{String(r.SHIPMENT_REQUEST_ID)} <span className={table.badgeStrong}>{label(SHIPMENT_REQUEST_STATUS, status)}</span>
          {Number(r.ACTIVE_HOLD_CNT ?? 0) > 0 && <span className={table.badgeStrong}>{label(SHIPMENT_HOLD_REASON, r.SHIPMENT_HOLD_REASON_CD)}</span>}
        </>,
        <>
          {r.ORDER_NO ? (
            <>
              주문 {can(me, "ORD_ORDER") ? <Link to={`/orders/${r.ORDER_NO}`}>{String(r.ORDER_NO)}</Link> : String(r.ORDER_NO)} ·{" "}
            </>
          ) : null}
          {label(REQUEST_REASON, r.SHIPMENT_REQUEST_REASON_CD)} · {label(WAREHOUSE, String(r.WAREHOUSE_ID))} · 요청 {dateTime(r.REQUESTED_AT)} · 받는 사람 {String(r.RECIPIENT_NM ?? "-")}
        </>,
      )}
      {(canUnmask || canWrite) && (
        <div className={styles.tools}>
          {canUnmask && (
            <button type="button" className={styles.tool} onClick={() => setOpen({ k: "unmask" })}>
              가림 해제
            </button>
          )}
          {canWrite && delayable && (
            <button type="button" className={styles.tool} onClick={() => setOpen({ k: "delay" })}>
              배송 지연 안내
            </button>
          )}
          {canWrite && nonOrder && status === "READY" && (
            <button type="button" className={styles.tool} onClick={() => setOpen({ k: "nonOrderCancel" })}>
              비주문 출고 취소
            </button>
          )}
        </div>
      )}
      {unmasked && (
        <div className={`${form.notice} ${styles.gapTop}`}>
          <strong>가림 해제</strong>
          {unmasked.recipients.length === 0 && <div>남아 있는 받는 사람 정보가 없습니다.</div>}
          {unmasked.recipients.map((x, i) => (
            <div key={i}>
              {x.shipmentNo ? `출고 ${x.shipmentNo}: ` : nonOrder ? "받는 사람: " : "주문 배송지: "}
              {x.recipientContact && `${x.recipientContact.recipientNm} ${phone(x.recipientContact.recipientMobilePhone)} `}
              {x.deliveryAddress && `(${x.deliveryAddress.postalCode}) ${x.deliveryAddress.roadAddr} ${x.deliveryAddress.detailAddress ?? ""}${x.deliveryAddress.entranceAccess ? ` · 공동현관 ${x.deliveryAddress.entranceAccess}` : ""}${x.deliveryAddress.deliveryRequest ? ` · ${x.deliveryAddress.deliveryRequest}` : ""}`}
            </div>
          ))}
        </div>
      )}

      <div className={`${styles.grid} ${styles.gapTop}`}>
        {/* 요청·기한 (배송 2쪽 ①②) */}
        <section className={styles.card} aria-labelledby="sec-req">
          <h2 id="sec-req">요청·기한</h2>
          <dl className={table.dl}>
            {nonOrder ? (
              <>
                <dt>비주문 유형</dt>
                <dd>
                  {label(NON_ORDER_TYPE, r.NON_ORDER_TYPE_CD)}
                  {r.MEMBER_NO ? ` · 받는 회원 ${r.MEMBER_NO}` : ""}
                </dd>
                <dt>사유</dt>
                <dd>{String(r.NON_ORDER_REASON_CN ?? "-")}</dd>
              </>
            ) : (
              <>
                <dt>기산일 → 법정 기한</dt>
                <dd>
                  {date(r.LEGAL_SHIP_DUE_BASE_DT)} → {date(r.LEGAL_SHIP_DUE_DT)}
                </dd>
              </>
            )}
            <dt>적용 기한</dt>
            <dd>
              <b>{date(r.SHIP_DUE_DT)}</b>
              {r.CURRENT_PROMISED_SUPPLY_DT ? ` (약정 ${date(r.CURRENT_PROMISED_SUPPLY_DT)})` : ""}
              {r.INTERNAL_SHIP_TARGET_DT ? ` (내부 목표 ${date(r.INTERNAL_SHIP_TARGET_DT)})` : ""}
            </dd>
            <dt>서비스 유형</dt>
            <dd>{label(DELIVERY_SERVICE_TYPE, r.DELIVERY_SERVICE_TYPE_CD)}</dd>
            <dt>작업 지시 · 완료</dt>
            <dd>
              {dateTime(r.WAREHOUSE_RELEASED_AT)} · {dateTime(r.REQUEST_COMPLETED_AT)}
            </dd>
            <dt>보류</dt>
            <dd>{Number(r.ACTIVE_HOLD_CNT ?? 0) > 0 ? `${label(SHIPMENT_HOLD_REASON, r.SHIPMENT_HOLD_REASON_CD)} (${dateTime(r.HELD_AT)}부터, 남은 보류 ${r.ACTIVE_HOLD_CNT})` : "-"}</dd>
            {r.LAST_DELAY_NOTIFIED_AT && (
              <>
                <dt>지연 안내</dt>
                <dd>{dateTime(r.LAST_DELAY_NOTIFIED_AT)}</dd>
              </>
            )}
            {r.SOURCE_SHIPMENT_WAYBILL_ID && (
              <>
                <dt>재발송 원래 운송장</dt>
                <dd>{String(r.SOURCE_SHIPMENT_WAYBILL_ID)}</dd>
              </>
            )}
            {r.CANCELED_AT && (
              <>
                <dt>취소</dt>
                <dd>{dateTime(r.CANCELED_AT)}</dd>
              </>
            )}
          </dl>
        </section>

        {/* 출고 작업 (출고 작업 ①~⑤, IM-577 A) */}
        <section className={styles.card} aria-labelledby="sec-work">
          <h2 id="sec-work">출고 작업</h2>
          <ol className={styles.steps}>
            {steps.map((s) => (
              <li key={s.no} className={s.done ? styles.stepDone : s.on ? styles.stepOn : undefined}>
                <span>
                  {s.no} {s.text}
                  {s.done && " ✓"}
                </span>
                {s.act && canWrite && s.on && (
                  <button type="button" className={styles.toolSmall} onClick={s.act}>
                    {s.text}
                  </button>
                )}
                {s.note && <span className={styles.muted}>{s.note}</span>}
              </li>
            ))}
          </ol>
          {/* 되돌리기 (관리자 24 IM-807 A): 창고 작업 취소·출발 전 취소 요청·확정·철회 */}
          {canWrite && (workCancelable || pending) && (
            <div className={styles.gapTop}>
              <p className={styles.lead}>되돌리기</p>
              <span className={styles.rowTools}>
                {workCancelable && (
                  <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "workCancel" })}>
                    창고 작업 취소
                  </button>
                )}
                {pending && !cancelRequested && (
                  <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "cancelRequest", shipment: pending })}>
                    출발 전 취소 요청
                  </button>
                )}
                {pending && cancelRequested && (
                  <>
                    <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "cancelConfirm", shipment: pending })}>
                      취소 확정
                    </button>
                    <button type="button" className={styles.toolSmall} disabled={carrierOpen} onClick={() => setOpen({ k: "cancelWithdraw", shipment: pending })}>
                      요청 철회
                    </button>
                  </>
                )}
              </span>
            </div>
          )}
          {pending && cancelRequested && (
            <p className={form.alert}>
              출발 전 취소 요청 중 · {label(SHIPMENT_CANCEL_REASON, pending.SHIPMENT_CANCEL_REASON_CD)} · {dateTime(pending.CANCEL_REQUESTED_AT)} — 창고가 박스를 푼 뒤 취소 확정
            </p>
          )}
          {carrierOpen && (
            <p className={form.alert} role="alert">
              택배사 송장 취소가 끝나지 않았습니다 — [취소 확정]을 다시 하세요. 끝날 때까지 요청 철회와 출발 확정이 막힙니다.
            </p>
          )}
          {cancelDone && (
            <p className={form.notice} role="status">
              출발 전 취소 확정: 송장 {cancelDone.canceledWaybillCnt}개 취소
              {cancelDone.readyRequestIds.length > 0 && ` · 출고 대기로 ${cancelDone.readyRequestIds.map((x) => `#${x}`).join(", ")}`}
              {cancelDone.keptRequestIds.length > 0 && ` · 창고 작업에 둠 ${cancelDone.keptRequestIds.map((x) => `#${x}`).join(", ")}`}
            </p>
          )}
          {pending?.SHIPMENT_MANUAL_CHECK_REASON_CD && (
            <p className={form.alert}>출발이 막힌 사유: {label(SHIPMENT_MANUAL_CHECK_REASON, pending.SHIPMENT_MANUAL_CHECK_REASON_CD)}</p>
          )}
          {!canWrite && <p className={form.small}>출고 처리 권한(쓰기)이 없어 보기만 합니다.</p>}
        </section>
      </div>

      {/* 요청 상품 (배송 2쪽 ③, IM-579 A) */}
      <OrderFreebies item={data.freebie} />
      <section className={styles.block} aria-labelledby="sec-items">
        <h2 id="sec-items">요청 상품</h2>
        <div className={table.wrap}>
          <table className={table.table}>
            <thead>
              <tr>
                <th>상품</th>
                <th className={table.num}>요청</th>
                <th className={table.num}>담음</th>
                <th className={table.num}>출고</th>
                <th className={table.num}>결품</th>
                <th className={table.num}>취소</th>
                <th className={table.num}>남음</th>
                <th>처리</th>
              </tr>
            </thead>
            <tbody>
              {data.items.map((i) => (
                <tr key={String(i.SHIPMENT_REQUEST_ITEM_ID)}>
                  <td>
                    {itemName(i)}
                    <div className={styles.muted}>
                      {i.STYLE_NO ?? ""} {i.SKU_NO ? `· ${i.SKU_NO}` : ""}
                      {i.BUNDLE_DELIVERY_YN === "N" && " · 묶음 배송 불가"}
                      {i.LAST_OUT_OF_STOCK_CONFIRMED_AT && ` · 마지막 결품 ${dateTime(i.LAST_OUT_OF_STOCK_CONFIRMED_AT)}`}
                      {i.ORDER_ITEM_STATUS_CD && ` · 주문 상품 ${label(ORDER_ITEM_STATUS, i.ORDER_ITEM_STATUS_CD)}`}
                      {Number(i.ORDER_RETURNED_QTY ?? 0) > 0 && ` · 반품 ${num(i.ORDER_RETURNED_QTY)}`}
                    </div>
                  </td>
                  <td className={table.num}>{num(i.REQUEST_QTY)}</td>
                  <td className={table.num}>{num(i.PACKED_TOTAL_QTY)}</td>
                  <td className={table.num}>{num(i.SHIPPED_QTY)}</td>
                  <td className={table.num}>{num(i.OUT_OF_STOCK_QTY)}</td>
                  <td className={table.num}>{num(i.CANCELED_QTY)}</td>
                  <td className={table.num}>{num(i.REMAINING_SHIP_QTY)}</td>
                  <td>
                    {canWrite && ["ORDER", "MISSING_ITEM_RESHIPMENT"].includes(String(r.SHIPMENT_REQUEST_REASON_CD)) && PICKABLE.includes(status) && Number(i.REMAINING_SHIP_QTY ?? 0) > 0 && (
                      <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "pick", item: i })}>
                        피킹 결품
                      </button>
                    )}
                    {canWrite && Number(i.SHIPPED_QTY ?? 0) > 0 && RETURNABLE.includes(String(i.ORDER_ITEM_STATUS_CD)) && returnLeft(i) > 0 && (
                      <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "return", orderItemId: Number(i.ORDER_ITEM_ID) })}>
                        반품 확인
                      </button>
                    )}
                    {i.RETURN_REQUESTED_AT != null && <div className={styles.muted}>반품 신청 {shortDateTime(i.RETURN_REQUESTED_AT)}</div>}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </section>

      {/* 출고·운송장 (배송 2쪽 ⑤⑫, 출고 작업 ⑧~⑪) */}
      <section className={styles.block} aria-labelledby="sec-ship">
        <h2 id="sec-ship">출고·운송장</h2>
        {notice && <p className={form.notice} role="status">{notice}</p>}
        {data.shipments.length === 0 && <p className={form.small}>아직 출고가 없습니다. 작업 지시 뒤 출고를 만드세요.</p>}
        {data.shipments.map((s) => {
          const wbs = data.waybills.filter((w) => w.SHIPMENT_ID === s.SHIPMENT_ID);
          const shipped = !!s.SHIPPED_AT;
          return (
            <div key={String(s.SHIPMENT_ID)} className={styles.gapTop}>
              <p className={styles.lead}>
                출고 <b>{String(s.SHIPMENT_NO)}</b> · {label(SHIPMENT_STATUS, s.SHIPMENT_STATUS_CD)} · 출고 {dateTime(s.SHIPPED_AT)} · 배송 완료 {dateTime(s.DELIVERED_AT)} · 운송장{" "}
                {num(s.VALID_WAYBILL_CNT)}개 (배송 완료 {num(s.DELIVERED_WAYBILL_CNT)}) · {String(s.RECIPIENT_NM ?? "")} {String(s.ROAD_ADDR ?? "")}
                {s.CANCEL_REQUESTED_AT && s.SHIPMENT_STATUS_CD === "AWAITING_DISPATCH" && <span className={table.badgeStrong}>취소 요청 중</span>}
              </p>
              {canWrite && DEPARTED.includes(String(s.SHIPMENT_STATUS_CD)) && (
                <div className={styles.buttons}>
                  <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "void", shipment: s })}>출고 확정 무효</button>
                  {Number(s.DELIVERED_WAYBILL_CNT ?? 0) === 0 && (
                    <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "shippedAt", shipment: s })}>출고 일시 정정</button>
                  )}
                </div>
              )}
              {s.SHIPMENT_MANUAL_CHECK_REASON_CD && (
                <p className={s.MANUAL_CHECK_RESOLVED_AT ? form.small : form.alert}>
                  출고 예외: {label(SHIPMENT_MANUAL_CHECK_REASON, s.SHIPMENT_MANUAL_CHECK_REASON_CD)} ({dateTime(s.MANUAL_CHECK_FLAGGED_AT)})
                  {s.MANUAL_CHECK_RESOLVED_AT ? ` · 처리 완료 ${dateTime(s.MANUAL_CHECK_RESOLVED_AT)}` : ""}
                  {canWrite && !s.MANUAL_CHECK_RESOLVED_AT && (
                    <> <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "checkShipment", shipment: s })}>예외 처리 완료</button></>
                  )}
                </p>
              )}
              <div className={table.wrap}>
                <table className={table.table}>
                  <thead>
                    <tr>
                      <th>송장번호</th>
                      <th>상태</th>
                      <th>박스</th>
                      <th>포장 확인</th>
                      <th>배송 완료</th>
                      <th>담긴 상품 (담음 · 미수령 · 재발송 · 실제 인도)</th>
                      <th>처리</th>
                    </tr>
                  </thead>
                  <tbody>
                    {wbs.length === 0 && (
                      <tr>
                        <td colSpan={7} className={table.empty}>
                          박스(운송장)가 없습니다.
                        </td>
                      </tr>
                    )}
                    {wbs.map((w) => {
                      const lines = data.waybillItems.filter((l) => l.SHIPMENT_WAYBILL_ID === w.SHIPMENT_WAYBILL_ID);
                      const delivered = w.SHIPMENT_WAYBILL_STATUS_CD === "DELIVERED";
                      return (
                        <tr key={String(w.SHIPMENT_WAYBILL_ID)}>
                          <td className={table.nowrap}>
                            {String(w.TRACKING_NO ?? "-")}
                            {w.REISSUED_FROM_SHIPMENT_WAYBILL_ID != null && (
                              <div className={`${styles.muted} ${table.nowrap}`}>
                                재발번 ← {String(data.waybills.find((x) => x.SHIPMENT_WAYBILL_ID === w.REISSUED_FROM_SHIPMENT_WAYBILL_ID)?.TRACKING_NO ?? `운송장 ${w.REISSUED_FROM_SHIPMENT_WAYBILL_ID}`)}
                              </div>
                            )}
                          </td>
                          <td>
                            {label(WAYBILL_STATUS, w.SHIPMENT_WAYBILL_STATUS_CD)}
                            {w.SHIPMENT_WAYBILL_MANUAL_CHECK_REASON_CD && (
                              <div className={styles.muted}>
                                예외: {label(WAYBILL_MANUAL_CHECK_REASON, w.SHIPMENT_WAYBILL_MANUAL_CHECK_REASON_CD)}
                                {w.MANUAL_CHECK_RESOLVED_AT ? ` · 처리 완료 ${dateTime(w.MANUAL_CHECK_RESOLVED_AT)}` : ""}
                                {canWrite && !w.MANUAL_CHECK_RESOLVED_AT && (carrierCancelOpen(w)
                                  ? <div>택배사 송장 취소가 끝나야 닫힙니다</div>
                                  : <div><button type="button" className={form.textLink} onClick={() => setOpen({ k: "checkWaybill", waybill: w })}>예외 처리 완료</button></div>)}
                              </div>
                            )}
                          </td>
                          <td>
                            {label(BOX_SIZE, w.BOX_SIZE_CD)}
                            {w.DECLARED_VALUE_AMT != null && <div className={`${styles.muted} ${table.nowrap}`}>신고 {num(w.DECLARED_VALUE_AMT)}원</div>}
                          </td>
                          <td className={table.nowrap}>{w.PACK_VERIFIED_AT ? dateTime(w.PACK_VERIFIED_AT) : "-"}</td>
                          <td className={table.nowrap}>{dateTime(w.DELIVERED_AT)}</td>
                          <td>
                            {lines.map((l) => (
                              <div key={String(l.SHIPMENT_REQUEST_ITEM_ID)}>
                                {itemName(itemById.get(Number(l.SHIPMENT_REQUEST_ITEM_ID)))} · {num(l.PACKED_QTY)} · {num(l.CONFIRMED_SHORTAGE_QTY)}
                                {l.SHORTAGE_CAUSE_CD && Number(l.CONFIRMED_SHORTAGE_QTY ?? 0) > 0 ? ` (${label(SHORTAGE_CAUSE, l.SHORTAGE_CAUSE_CD)})` : ""} · {num(l.SHORTAGE_RESHIPMENT_REQUEST_QTY)} ·{" "}
                                {num(l.NET_DELIVERED_QTY)}
                                {Number(l.CANCELED_INSTEAD_OF_RESHIPMENT_QTY ?? 0) > 0 && <span className={styles.muted}> (환불 {num(l.CANCELED_INSTEAD_OF_RESHIPMENT_QTY)})</span>}
                                {Number(l.SHIPMENT_REVERSED_QTY ?? 0) > 0 && <span className={styles.muted}> (찾아서 되돌림 {num(l.SHIPMENT_REVERSED_QTY)})</span>}
                                {canWrite && foundLeft(l) > 0 && (
                                  <> <button type="button" className={form.textLink} onClick={() => setOpen({ k: "found", waybill: w, line: l })}>찾은 상품 되돌리기</button></>
                                )}
                              </div>
                            ))}
                          </td>
                          <td>
                            {canWrite && (
                              <span className={styles.rowTools}>
                                {!shipped && !w.PACK_VERIFIED_AT && w.SHIPMENT_WAYBILL_STATUS_CD === "WAYBILL_ISSUED" && (
                                  <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "pack", waybill: w })}>
                                    포장 확인
                                  </button>
                                )}
                                {s.SHIPMENT_STATUS_CD === "AWAITING_DISPATCH" && !s.CANCEL_REQUESTED_AT && w.SHIPMENT_WAYBILL_STATUS_CD === "WAYBILL_ISSUED" && (
                                  <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "reissue", waybill: w })}>
                                    송장 재발번
                                  </button>
                                )}
                                {shipped && ON_THE_WAY.includes(String(w.SHIPMENT_WAYBILL_STATUS_CD)) && DEPARTED.includes(String(s.SHIPMENT_STATUS_CD)) && (
                                  <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "deliver", waybill: w, shippedAt: s.SHIPPED_AT })}>
                                    배송 완료 입력
                                  </button>
                                )}
                                {delivered && (
                                  <>
                                    <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "shortage", waybill: w, lines })}>
                                      미수령 확정
                                    </button>
                                    {!nonOrder && (
                                      <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "reship", waybill: w, lines })}>
                                        출고 누락 재발송
                                      </button>
                                    )}
                                    {!nonOrder && lines.some((l) => shortageLeft(l) > 0) && (
                                      <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "missingRefund", waybill: w, lines })}>
                                        못 받은 수량 환불
                                      </button>
                                    )}
                                    <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "revert", waybill: w })}>
                                      되돌림
                                    </button>
                                  </>
                                )}
                                {/* 배송 사고 (13번): 창고를 떠났고 송장을 취소하지 않은 박스만 */}
                                {shipped && w.SHIPMENT_WAYBILL_STATUS_CD !== "WAYBILL_CANCELED" && <RegisterAccidentButton kind="shipment" waybillId={Number(w.SHIPMENT_WAYBILL_ID)} />}
                              </span>
                            )}
                          </td>
                        </tr>
                      );
                    })}
                  </tbody>
                </table>
              </div>
            </div>
          );
        })}
      </section>

      {/* 상태 이력 (출고 작업 ⑦) */}
      <section className={styles.block} aria-labelledby="sec-hist">
        <h2 id="sec-hist">상태 이력</h2>
        <div className={table.wrap}>
          <table className={table.table}>
            <thead>
              <tr>
                <th>일시</th>
                <th>대상</th>
                <th>사건</th>
                <th>이전 → 다음</th>
                <th>사유</th>
                <th>행위자</th>
              </tr>
            </thead>
            <tbody>
              {data.statusHists.map((h) => {
                const isShipment = h.SHIPMENT_ID != null;
                const list = isShipment ? SHIPMENT_STATUS : SHIPMENT_REQUEST_STATUS;
                return (
                  <tr key={String(h.SHIPMENT_STATUS_HIST_ID)}>
                    <td className={table.nowrap}>{dateTime(h.CHANGED_AT)}</td>
                    <td>{isShipment ? `출고 ${h.SHIPMENT_ID}` : "요청"}</td>
                    <td>{label(HISTORY_EVENT_TYPE, h.HISTORY_EVENT_TYPE_CD)}</td>
                    <td>
                      {h.BEFORE_STATUS_CD ? label(list, h.BEFORE_STATUS_CD) : "-"} → {h.AFTER_STATUS_CD ? label(list, h.AFTER_STATUS_CD) : "-"}
                    </td>
                    <td>
                      {label(DLV_STATUS_CHANGE_REASON, h.STATUS_CHANGE_REASON_CD)}
                      {h.STATUS_CHANGE_REASON_CN && <div className={styles.muted}>{String(h.STATUS_CHANGE_REASON_CN)}</div>}
                    </td>
                    <td className={table.nowrap}>
                      {String(h.CREATED_BY_TYPE_CD)} {String(h.CREATED_BY ?? "")}
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      </section>

      {open?.k === "release" && <ReleaseDialog request={r} onClose={close} />}
      {open?.k === "create" && <CreateShipmentDialog request={r} items={data.items} onClose={close} />}
      {open?.k === "box" && <BoxDialog shipment={open.shipment} items={data.items} onClose={close} />}
      {open?.k === "pack" && <PackDialog waybill={open.waybill} onClose={close} />}
      {open?.k === "dispatch" && <DispatchDialog shipment={open.shipment} waybillCnt={pendingWaybills.length} onClose={close} />}
      {open?.k === "pick" && <PickShortageDialog item={open.item} reship={r.SHIPMENT_REQUEST_REASON_CD === "MISSING_ITEM_RESHIPMENT"} onClose={close} />}
      {returning && (
        <ReturnDialog
          target={{
            orderItemId: Number(returning.ORDER_ITEM_ID), name: itemName(returning), remain: returnLeft(returning),
            rowVersion: Number(returning.ORDER_ITEM_ROW_VERSION_NO), deliveredAt: returning.ORDER_DELIVERED_AT,
            // 고객이 신청한 반품이면 접수 일시를 신청 일시로 미리 채움 (클레임 CL-115 A)
            requestedAt: returning.RETURN_REQUESTED_AT ? String(returning.RETURN_REQUESTED_AT) : null,
          }}
          onClose={close}
        />
      )}
      {open?.k === "deliver" && <DeliverDialog waybill={open.waybill} shippedAt={open.shippedAt} onClose={close} />}
      {open?.k === "revert" && <RevertDialog waybill={open.waybill} onClose={close} />}
      {open?.k === "shortage" && <ShortageDialog waybill={open.waybill} lines={open.lines} items={data.items} onClose={close} />}
      {open?.k === "missingRefund" && <MissingRefundDialog waybill={open.waybill} lines={open.lines} items={data.items} onClose={close} />}
      {open?.k === "reship" && <ReshipDialog waybill={open.waybill} lines={open.lines} items={data.items} onClose={close} />}
      {open?.k === "nonOrderCancel" && <NonOrderCancelDialog request={r} onClose={close} />}
      {open?.k === "delay" && <DelayNoticeDialog request={r} onClose={close} />}
      {open?.k === "workCancel" && <WorkCancelDialog request={r} onClose={close} />}
      {open?.k === "cancelRequest" && <CancelRequestDialog shipment={open.shipment} onClose={close} />}
      {open?.k === "cancelConfirm" && (
        <CancelConfirmDialog shipment={open.shipment} waybills={data.waybills.filter((w) => w.SHIPMENT_ID === open.shipment.SHIPMENT_ID)} onClose={close} onDone={setCancelDone} />
      )}
      {open?.k === "cancelWithdraw" && <CancelWithdrawDialog shipment={open.shipment} onClose={close} />}
      {open?.k === "reissue" && <ReissueDialog waybill={open.waybill} onClose={close} />}
      {open?.k === "void" && (
        <DispatchVoidDialog shipment={open.shipment} waybills={data.waybills.filter((w) => w.SHIPMENT_ID === open.shipment.SHIPMENT_ID)}
          lines={data.waybillItems} items={data.items} onClose={close}
          onDone={(r) => setNotice(`출고 확정을 무효로 했습니다: 송장 ${r.voidedWaybillIds.length}개 취소${r.workCanceledRequestIds.length ? `, 출고 대기로 ${r.workCanceledRequestIds.map((x) => `#${x}`).join(", ")}` : ""}. 출고 상태 ${label(SHIPMENT_STATUS, r.shipmentStatusCd)}.`)} />
      )}
      {open?.k === "shippedAt" && <ShippedAtDialog shipment={open.shipment} onClose={close} onDone={setNotice} />}
      {open?.k === "checkShipment" && <ManualCheckDialog target="shipment" row={open.shipment} onClose={close} />}
      {open?.k === "checkWaybill" && <ManualCheckDialog target="waybill" row={open.waybill} onClose={close} />}
      {open?.k === "found" && (
        <FoundItemDialog waybill={open.waybill} line={open.line} item={itemById.get(Number(open.line.SHIPMENT_REQUEST_ITEM_ID))} onClose={close} />
      )}
      {open?.k === "unmask" && <ShipmentUnmaskDialog id={id} onClose={close} onDone={setUnmasked} />}
    </>
  );
}
