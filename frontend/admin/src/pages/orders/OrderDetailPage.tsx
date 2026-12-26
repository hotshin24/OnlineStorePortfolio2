
import { OrderFreebies } from "../../components/OrderFreebies";
import { useState } from "react";
import { Link, useParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { AccessReasonBar } from "../../components/ui/AccessReasonBar";
import { reasonReady, useAccessReason } from "../../lib/accessReason";
import { can, useMe } from "../../lib/session";
import { isApiError } from "../../lib/api";
import { fetchNotifications, fetchOrder, RETURNABLE, type OrderDetail, type Unmasked } from "../../lib/orders";
import { date, dateTime, num, phone, won } from "../../lib/format";
import {
  DELIVERY_FEE_DISCOUNT_REASON, DELIVERY_PLACE, ENTRANCE_ACCESS_METHOD, HOLD_REASON, HOLD_RELEASE_REASON, ITEM_STATUS_REASON, label, ORDER_ITEM_STATUS,
  ORDER_STATUS, PAYMENT_DISPLAY_STATUS, PAYMENT_METHOD, PAYMENT_REFUND_REASON, REFUND_REQUEST_STATUS, REMOTE_AREA, SALES_CHANNEL, SHIPMENT_REQUEST_STATUS,
  SHIPMENT_STATUS, WAYBILL_STATUS, NOTIFICATION_CHANNEL, NOTIFICATION_FAILURE_REASON, NOTIFICATION_SEND_STATUS, NOTIFICATION_TYPE,
} from "../../config/codes";
import { errorText } from "../../lib/errors";
import { AddressDialog, HoldDialog, ReleaseDialog, ResendDialog, UnmaskDialog } from "./OrderDialogs";
import { ReturnDialog } from "./ReturnDialog";
import { NotArrivedDialog, ProxyReturnDialog, ReturnRequestsSection } from "./ReturnRequests";
import { fetchClaims, openClaimFor, type Claim } from "../../lib/returns";
import table from "../../components/ui/Table.module.css";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import { Loading } from "../../components/ui/Loading";

// 관리자 02 주문 상세 (설계 관리자_주문_화면.pdf 상세 ①~⑮ 중 1차, 구현 IM-552 A~IM-557 A).
// 상세를 여는 것도 개인정보 조회라 조회 사유가 있어야 읽는다 (VIEW 1행). 처리 단추는 권한이 있을 때만 보인다.
type Open = "hold" | "release" | "unmask" | "address" | "resend" | "proxy" | { returnItemId: number } | null;

/** 보류를 걸 수 있는 주문 상태 (결제 완료 뒤 출고 전 상품이 남음, IM-401 A). 서버가 최종 판단 */
const HOLDABLE = ["PAID", "SHIPMENT_REQUESTED", "PARTIALLY_SHIPPED"];
/** 배송지를 바꿀 수 있는 주문 상태 (출고 전, 작업 지시 여부는 서버가 판단, IM-404 A) */
const ADDRESS_EDITABLE = ["PAID", "SHIPMENT_REQUESTED"];

export function OrderDetailPage() {
  const { orderNo = "" } = useParams();
  const reason = useAccessReason();
  const { data: me } = useMe();
  const ready = reasonReady(reason);
  const [open, setOpen] = useState<Open>(null);
  const [notArrived, setNotArrived] = useState<Claim | null>(null);
  const [claimNotice, setClaimNotice] = useState("");
  const [unmasked, setUnmasked] = useState<Unmasked | null>(null);
  const { data, error, isPending } = useQuery({
    queryKey: ["order", orderNo],
    queryFn: () => fetchOrder(orderNo, reason!),
    enabled: ready,
  });
  const canNotice = can(me, "SYS_NOTIFICATION");
  const notices = useQuery({ queryKey: ["orderNotifications", orderNo], queryFn: () => fetchNotifications(orderNo), enabled: canNotice && !!data });
  // 반품 신청 (클레임 CL-114 A·CL-115 A, 2026-12-20)
  const claims = useQuery({ queryKey: ["orderClaims", orderNo], queryFn: () => fetchClaims(orderNo), enabled: !!data });

  const back = (
    <Link to=".." relative="path" className={styles.back}>
      ← 주문 목록
    </Link>
  );
  if (!ready)
    return (
      <>
        {back}
        <div className={styles.pageHead}>
          <h1 className={styles.title}>주문 {orderNo}</h1>
          <AccessReasonBar />
        </div>
        <p className={form.small}>오른쪽 위 열람 사유를 고르면 주문 상세를 불러옵니다.</p>
      </>
    );
  if (error)
    return (
      <>
        {back}
        <div className={styles.pageHead}>
          <h1 className={styles.title}>주문 {orderNo}</h1>
          <AccessReasonBar />
        </div>
        <p className={form.alert} role="alert">
          {isApiError(error) && error.code === "ORDER_NOT_FOUND" ? "주문을 찾을 수 없습니다." : errorText(error)}
        </p>
      </>
    );
  if (isPending || !data) return <Loading />;

  const o = data.order;
  const guest = o.GUEST_ORDER_YN === "Y";
  const held = o.HOLD_YN === "Y";
  const canWrite = can(me, "ORD_ORDER", "WRITE");
  const canUnmask = can(me, "ORD_ORDER", "PII_UNMASK");
  const canReturn = can(me, "DLV_SHIPMENT", "WRITE");
  // 결제·환불 요청은 결제 화면 상세로 (관리자 03, IM-565 A)
  const canPay = can(me, "PAY_PAYMENT");
  const close = () => setOpen(null);
  const returning = open && typeof open === "object" ? data.items.find((i) => Number(i.ORDER_ITEM_ID) === open.returnItemId) : undefined;
  // 대리 신청할 수 있는 상품: 배송 완료·구매 확정이고 진행 중 신청을 뺀 남은 수량이 있는 것 (기한은 서버가 본다)
  const proxyItems = data.items
    .filter((i) => RETURNABLE.includes(String(i.ORDER_ITEM_STATUS_CD)))
    .map((i) => ({
      orderItemNo: String(i.ORDER_ITEM_NO),
      name: `${i.STYLE_NM} ${i.COLOR_DISPLAY_NM}/${i.SIZE_NM}`,
      max: Number(i.ORDER_QTY) - Number(i.CANCELED_QTY ?? 0) - Number(i.RETURNED_QTY ?? 0) - openClaimFor(claims.data, Number(i.ORDER_ITEM_ID)).qty,
    }))
    .filter((i) => i.max > 0);
  const u = unmasked;
  // 탈퇴 회원 주문은 원문이 분리 보관에 있다 (IM-864 B)
  const archived = o.PII_ARCHIVED_YN === "Y" ? `분리 보관 중 (파기 예정 ${o.PII_ARCHIVE_END_DT})` : null;

  return (
    <>
      {back}
      <div className={`${styles.head} ${styles.pageHead}`}>
        <div>
        <h1 className={styles.title}>
          주문 {o.ORDER_NO} <span className={table.badgeStrong}>{label(ORDER_STATUS, o.ORDER_STATUS_CD)}</span>
          {held && <span className={table.badgeStrong}>보류</span>}
        </h1>
        <p className={styles.sub}>
          {dateTime(o.ORDERED_AT)} · {guest ? "비회원" : `회원 ${o.MEMBER_NO ?? ""}`} · {label(SALES_CHANNEL, o.SALES_CHANNEL_CD)}
        </p>
        </div>
        <AccessReasonBar />
      </div>

      {data.freebie && <section className={styles.card} aria-label="사은품 지급·발송">
        <h2>사은품 지급·발송</h2>
        <p>{data.freebie.name} × {data.freebie.qty} · {({ RESERVED: "예약", PREPARING: "출고 준비", SHIPPED: "발송", RELEASED: "해제", FOLLOW_UP_WAITING: "후속 발송 대기" } as Record<string, string>)[data.freebie.statusCd] ?? data.freebie.statusCd}</p>
        <ul>{data.freebie.waybills.map((w) => <li key={w.trackingNo}>{w.trackingNo} · {label(WAYBILL_STATUS, w.statusCd) || w.statusCd} · {dateTime(w.shippedAt)}</li>)}</ul>
      </section>}
      <div className={styles.grid}>
        {/* ① 주문 머리: 법정 확인·고지 */}
        <section className={styles.card} aria-labelledby="sec-head">
          <h2 id="sec-head">주문 진행</h2>
          <dl className={table.dl}>
            <dt>결제 완료</dt>
            <dd>{dateTime(o.PAYMENT_COMPLETED_AT)}</dd>
            <dt>주문 확인</dt>
            <dd>
              {dateTime(o.ORDER_CONTENT_VERIFIED_AT)} (약관 {o.APPLIED_TERMS_VER ?? "-"})
            </dd>
            <dt>청약 수신 통지</dt>
            <dd>{dateTime(o.ORDER_RECEIPT_NOTIFIED_AT)}</dd>
            <dt>계약 서면 교부</dt>
            <dd>
              {dateTime(o.CONTRACT_DOCUMENT_ISSUED_AT)}
              {o.CONTRACT_DOCUMENT_CHANNEL_CD ? ` (${o.CONTRACT_DOCUMENT_CHANNEL_CD})` : ""}
            </dd>
            {!guest && (
              <>
                <dt>주문 당시 등급</dt>
                <dd>
                  {o.ORDER_GRADE_CD ?? "-"} (할인 {o.ORDER_GRADE_DISCOUNT_RT ?? 0}%)
                </dd>
              </>
            )}
          </dl>
          {can(me, "SYS_NOTIFICATION", "WRITE") && !guest && o.PAYMENT_COMPLETED_AT && (
            <button type="button" className={styles.tool} onClick={() => setOpen("resend")}>
              계약 서면 다시 보내기
            </button>
          )}
        </section>

        {/* ②④ 보류 */}
        <section className={styles.card} aria-labelledby="sec-hold">
          <h2 id="sec-hold">보류</h2>
          {held ? (
            <p className={styles.lead}>
              보류 중: <b>{label(HOLD_REASON, o.HOLD_REASON_CD)}</b> ({dateTime(o.HELD_AT)})
            </p>
          ) : (
            <p className={styles.lead}>
              {o.HOLD_RELEASED_AT
                ? `마지막 보류 ${label(HOLD_REASON, o.HOLD_REASON_CD)} → 해제 ${dateTime(o.HOLD_RELEASED_AT)} (${label(HOLD_RELEASE_REASON, o.HOLD_RELEASE_REASON_CD)})`
                : "보류한 적 없음"}
            </p>
          )}
          {(data.resale?.styles.length ?? 0) > 0 && <ResaleBasis r={data.resale!} />}
          {canWrite && (held || HOLDABLE.includes(String(o.ORDER_STATUS_CD))) && (
            <button type="button" className={styles.tool} onClick={() => setOpen(held ? "release" : "hold")}>
              {held ? "보류 해제" : "보류 걸기"}
            </button>
          )}
        </section>
      </div>

      {/* ⑤⑥ 주문 상품 */}
      <OrderFreebies item={data.freebie} />
      <section className={styles.block} aria-labelledby="sec-items">
        <h2 id="sec-items">주문 상품</h2>
        <div className={table.wrap}>
          <table className={table.table}>
            <thead>
              <tr>
                <th>번호</th>
                <th>상품 (주문 당시)</th>
                <th className={table.num}>수량</th>
                <th className={table.num}>결제 분담</th>
                <th>상태</th>
                <th className={table.num}>취소·반품</th>
                <th>공급 기한</th>
                <th>출고·배송</th>
                {canReturn && <th />}
              </tr>
            </thead>
            <tbody>
              {data.items.map((i) => {
                const remain = Number(i.ORDER_QTY) - Number(i.CANCELED_QTY ?? 0) - Number(i.RETURNED_QTY ?? 0);
                return (
                  <tr key={String(i.ORDER_ITEM_ID)}>
                    <td className={table.nowrap}>-{String(i.ORDER_ITEM_SN).padStart(2, "0")}</td>
                    <td>
                      {i.STYLE_NM} <span className={styles.muted}>{i.COLOR_DISPLAY_NM}/{i.SIZE_NM} · {i.SKU_NO}</span>
                    </td>
                    <td className={table.num}>{num(i.ORDER_QTY)}</td>
                    <td className={table.num}>{num(i.ITEM_PAYMENT_AMT)}</td>
                    <td className={table.nowrap}>{label(ORDER_ITEM_STATUS, i.ORDER_ITEM_STATUS_CD)}</td>
                    <td className={table.num}>
                      {num(i.CANCELED_QTY)} · {num(i.RETURNED_QTY)}
                    </td>
                    <td className={table.nowrap}>{date(i.SUPPLY_ACTION_DUE_DT)}</td>
                    <td className={table.nowrap}>
                      {i.FIRST_SHIPPED_AT ? `출고 ${dateTime(i.FIRST_SHIPPED_AT)}` : "-"}
                      {i.DELIVERED_AT ? <><br />배송 완료 {dateTime(i.DELIVERED_AT)}</> : null}
                    </td>
                    {canReturn && (
                      <td>
                        {RETURNABLE.includes(String(i.ORDER_ITEM_STATUS_CD)) && remain > 0 && (
                          <button type="button" className={styles.tool} onClick={() => setOpen({ returnItemId: Number(i.ORDER_ITEM_ID) })}>
                            반품 확인
                          </button>
                        )}
                      </td>
                    )}
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      </section>

      {/* 반품 신청 (관리자 34, 클레임 CL-114 A) */}
      {claimNotice && <p className={form.notice} role="status">{claimNotice}</p>}
      {claims.data && (
        <ReturnRequestsSection claims={claims.data} canProxy={canWrite && proxyItems.length > 0} onProxy={() => setOpen("proxy")} onNotArrived={canWrite ? (c) => { setClaimNotice(""); setNotArrived(c); } : undefined} />
      )}

      <div className={styles.grid}>
        {/* ⑩⑪ 주문자·배송지 */}
        <section className={styles.card} aria-labelledby="sec-addr">
          <h2 id="sec-addr">주문자·배송지</h2>
          <dl className={table.dl}>
            {!guest && (
              <>
                <dt>주문자</dt>
                <dd>{u?.orderer ? `${u.orderer.memberNm} · ${phone(u.orderer.mobilePhone)} · ${u.orderer.email ?? "-"}` : `${o.MEMBER_NM ?? "-"} (회원 ${o.MEMBER_NO ?? ""})`}</dd>
              </>
            )}
            <dt>수령인</dt>
            <dd>{u?.recipientContact ? `${u.recipientContact.recipientNm} · ${phone(u.recipientContact.recipientMobilePhone)}` : archived ? archived : `${o.RECIPIENT_NM ?? "-"} · ${o.RECIPIENT_MOBILE_PHONE_MASKED ?? "-"}`}</dd>
            <dt>배송지</dt>
            <dd>
              ({o.POSTAL_CODE_VAL}) {o.ROAD_ADDR} {u?.deliveryAddress ? u.deliveryAddress.detailAddress : archived ? "(상세 주소 분리 보관)" : o.DETAIL_ADDRESS_MASKED}
            </dd>
            <dt>배송 장소</dt>
            <dd>
              {label(DELIVERY_PLACE, o.DELIVERY_PLACE_CD)} · 공동현관 {label(ENTRANCE_ACCESS_METHOD, o.ENTRANCE_ACCESS_METHOD_CD)}
              {u?.deliveryAddress?.entranceAccess ? ` (${u.deliveryAddress.entranceAccess})` : ""}
            </dd>
            {u?.deliveryAddress?.deliveryRequest && (
              <>
                <dt>배송 요청</dt>
                <dd>{u.deliveryAddress.deliveryRequest}</dd>
              </>
            )}
            <dt>도서산간</dt>
            <dd>{label(REMOTE_AREA, o.REMOTE_AREA_CD)}</dd>
          </dl>
          <div className={styles.tools}>
            {canUnmask && (
              <button type="button" className={styles.tool} onClick={() => setOpen("unmask")}>
                가림 해제
              </button>
            )}
            {canWrite && ADDRESS_EDITABLE.includes(String(o.ORDER_STATUS_CD)) && (
              <button type="button" className={styles.tool} onClick={() => setOpen("address")}>
                배송지 변경
              </button>
            )}
          </div>
          {archived && !u && <p className={form.small}>탈퇴한 회원의 주문이라 개인정보를 따로 보관합니다. 가림 해제는 최고 관리자만 할 수 있습니다.</p>}
          {u && <p className={form.small}>가림 해제한 값은 이 화면에만 보이고, 다시 열면 가려집니다.</p>}
        </section>

        {/* ⑫ 금액 */}
        <section className={styles.card} aria-labelledby="sec-amount">
          <h2 id="sec-amount">금액</h2>
          <dl className={table.dl}>
            <dt>상품 금액</dt>
            <dd>{won(o.PRODUCT_TOTAL_AMT)}</dd>
            <dt>할인</dt>
            <dd>
              등급 −{num(o.GRADE_DISCOUNT_AMT)} · 쿠폰 −{num(o.COUPON_DISCOUNT_AMT)} · 프로모션 −{num(o.PROMOTION_DISCOUNT_AMT)} · 임직원 −{num(o.EMPLOYEE_DISCOUNT_AMT)}
            </dd>
            <dt>적립금·예치금</dt>
            <dd>
              −{num(o.POINT_USED_AMT)} · −{num(o.DEPOSIT_USED_AMT)}
            </dd>
            <dt>배송비</dt>
            <dd>
              {won(o.BASE_DELIVERY_FEE_AMT)} + 도서산간 {num(o.REMOTE_AREA_DELIVERY_FEE_AMT)} − 할인 {num(o.DELIVERY_FEE_DISCOUNT_AMT)}
              {o.DELIVERY_FEE_DISCOUNT_REASON_CD ? ` (${label(DELIVERY_FEE_DISCOUNT_REASON, o.DELIVERY_FEE_DISCOUNT_REASON_CD)})` : ""}
            </dd>
            <dt>결제 금액</dt>
            <dd>
              <b>{won(o.PAYMENT_AMT)}</b>
            </dd>
            <dt>PG 과세·부가세·면세</dt>
            <dd>
              {num(o.PG_TAXABLE_AMT)} · {num(o.PG_VAT_AMT)} · {num(o.PG_TAX_EXEMPT_AMT)}
            </dd>
            <dt>반품 배송비</dt>
            <dd>{won(o.RETURN_DELIVERY_FEE_AMT)}</dd>
          </dl>
        </section>
      </div>

      {/* 결제·환불 */}
      <section className={styles.block} aria-labelledby="sec-pay">
        <h2 id="sec-pay">결제·환불</h2>
        <div className={table.wrap}>
          <table className={table.table}>
            <thead>
              <tr>
                <th>결제번호</th>
                <th>수단</th>
                <th>상태</th>
                <th className={table.num}>승인</th>
                <th className={table.num}>취소</th>
                <th>승인 일시</th>
                <th>PG 거래</th>
              </tr>
            </thead>
            <tbody>
              {data.payments.length === 0 && <Empty cols={7} text="결제 없음" />}
              {data.payments.map((p) => (
                <tr key={String(p.PAYMENT_ID)}>
                  <td className={table.nowrap}>{canPay ? <Link to={`/payments/${p.PAYMENT_NO}`}>{p.PAYMENT_NO}</Link> : p.PAYMENT_NO}</td>
                  <td>{label(PAYMENT_METHOD, p.PAYMENT_METHOD_CD)}</td>
                  <td className={table.nowrap}>
                    {label(PAYMENT_DISPLAY_STATUS, p.PAYMENT_DISPLAY_STATUS_CD)}
                    {p.ABNORMAL_APPROVAL_YN === "Y" && <span className={table.badgeStrong}>이상 승인</span>}
                  </td>
                  <td className={table.num}>{num(p.APPROVED_AMT)}</td>
                  <td className={table.num}>{num(p.PG_CANCELED_AMT)}</td>
                  <td className={table.nowrap}>{dateTime(p.APPROVED_AT)}</td>
                  <td className={styles.muted}>
                    {p.PG_CD} {p.PG_TRANSACTION_NO}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        {data.refunds.length > 0 && (
          <div className={table.wrap}>
            <table className={`${table.table} ${styles.gapTop}`}>
              <thead>
                <tr>
                  <th>환불 요청</th>
                  <th>환불 사유</th>
                  <th>상태</th>
                  <th className={table.num}>환불 금액</th>
                  <th>기산일</th>
                  <th>기한</th>
                  <th>요청·완료</th>
                </tr>
              </thead>
              <tbody>
                {data.refunds.map((r) => (
                  <tr key={String(r.REFUND_REQUEST_ID)}>
                    <td className={table.nowrap}>{canPay ? <Link to={`/refund-requests/${r.REFUND_REQUEST_ID}`}>#{r.REFUND_REQUEST_ID}</Link> : `#${r.REFUND_REQUEST_ID}`}</td>
                    <td>{label(PAYMENT_REFUND_REASON, r.PAYMENT_REFUND_REASON_CD)}</td>
                    <td className={table.nowrap}>{label(REFUND_REQUEST_STATUS, r.REFUND_REQUEST_STATUS_CD)}</td>
                    <td className={table.num}>{num(r.REFUND_TOTAL_AMT)}</td>
                    <td className={table.nowrap}>{date(r.REFUND_BASE_DT)}</td>
                    <td className={table.nowrap}>{date(r.REFUND_DUE_DT)}</td>
                    <td className={table.nowrap}>
                      {dateTime(r.REQUESTED_AT)} → {dateTime(r.COMPLETED_AT)}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>

      {/* 출고 */}
      <section className={styles.block} aria-labelledby="sec-ship">
        <h2 id="sec-ship">출고</h2>
        <div className={table.wrap}>
          <table className={table.table}>
            <thead>
              <tr>
                <th>출고 요청</th>
                <th>상태</th>
                <th>창고</th>
                <th>법정 기한</th>
                <th>출고 예정</th>
                <th className={table.num}>보류</th>
              </tr>
            </thead>
            <tbody>
              {data.shipmentRequests.length === 0 && <Empty cols={6} text="출고 요청 없음" />}
              {data.shipmentRequests.map((r) => (
                <tr key={String(r.SHIPMENT_REQUEST_ID)}>
                  <td className={table.nowrap}>
                    {r.SHIPMENT_REQUEST_ID} ({dateTime(r.REQUESTED_AT)})
                  </td>
                  <td className={table.nowrap}>{label(SHIPMENT_REQUEST_STATUS, r.SHIPMENT_REQUEST_STATUS_CD)}</td>
                  <td>{r.WAREHOUSE_CD}</td>
                  <td className={table.nowrap}>{date(r.LEGAL_SHIP_DUE_DT)}</td>
                  <td className={table.nowrap}>{date(r.SHIP_DUE_DT)}</td>
                  <td className={table.num}>{num(r.ACTIVE_HOLD_CNT)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        {(data.shipments.length > 0 || data.waybills.length > 0) && (
          <div className={table.wrap}>
            <table className={`${table.table} ${styles.gapTop}`}>
              <thead>
                <tr>
                  <th>출고</th>
                  <th>송장번호</th>
                  <th>운송장 상태</th>
                  <th>송장 발번</th>
                  <th>배송 완료</th>
                </tr>
              </thead>
              <tbody>
                {data.waybills.map((w) => {
                  const s = data.shipments.find((x) => x.SHIPMENT_ID === w.SHIPMENT_ID);
                  return (
                    <tr key={String(w.SHIPMENT_WAYBILL_ID)}>
                      <td className={table.nowrap}>
                        {s?.SHIPMENT_NO ?? w.SHIPMENT_ID} {s ? `(${label(SHIPMENT_STATUS, s.SHIPMENT_STATUS_CD)})` : ""}
                      </td>
                      <td className={table.nowrap}>{w.TRACKING_NO}</td>
                      <td className={table.nowrap}>{label(WAYBILL_STATUS, w.SHIPMENT_WAYBILL_STATUS_CD)}</td>
                      <td className={table.nowrap}>{dateTime(w.WAYBILL_ISSUED_AT)}</td>
                      <td className={table.nowrap}>{dateTime(w.DELIVERED_AT)}</td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        )}
      </section>

      {/* ⑬ 기록: 상태 이력 (변경 이력·메모는 2차 탭) */}
      <section className={styles.block} aria-labelledby="sec-hist">
        <h2 id="sec-hist">상태 이력</h2>
        <div className={table.wrap}>
          <table className={table.table}>
            <thead>
              <tr>
                <th>시각</th>
                <th>상품</th>
                <th>상태</th>
                <th>사유</th>
                <th>행위자</th>
              </tr>
            </thead>
            <tbody>
              {data.itemStatusHists.map((h) => {
                const item = data.items.find((i) => i.ORDER_ITEM_ID === h.ORDER_ITEM_ID);
                return (
                  <tr key={String(h.ORDER_ITEM_STATUS_HIST_ID)}>
                    <td className={table.nowrap}>{dateTime(h.STATUS_CHANGED_AT)}</td>
                    <td className={table.nowrap}>-{String(item?.ORDER_ITEM_SN ?? "").padStart(2, "0")}</td>
                    <td className={table.nowrap}>
                      {h.BEFORE_STATUS_CD ? `${label(ORDER_ITEM_STATUS, h.BEFORE_STATUS_CD)} → ` : ""}
                      {label(ORDER_ITEM_STATUS, h.AFTER_STATUS_CD)}
                    </td>
                    <td>
                      {label(ITEM_STATUS_REASON, h.STATUS_CHANGE_REASON_CD)}
                      {h.STATUS_CHANGE_REASON_CN ? <span className={styles.muted}> · {h.STATUS_CHANGE_REASON_CN}</span> : null}
                    </td>
                    <td className={table.nowrap}>
                      {h.CREATED_BY_TYPE_CD} {h.CREATED_BY}
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      </section>

      {canNotice && (
        <section className={styles.block} aria-labelledby="sec-noti">
          <h2 id="sec-noti">알림 발송 이력</h2>
          <div className={table.wrap}>
            <table className={table.table}>
              <thead>
                <tr>
                  <th>종류</th>
                  <th>채널</th>
                  <th>상태</th>
                  <th>발송·결과</th>
                  <th>실패 사유</th>
                </tr>
              </thead>
              <tbody>
                {notices.data?.length === 0 && <Empty cols={5} text="발송 이력 없음" />}
                {notices.data?.map((n) => (
                  <tr key={n.notificationSendId}>
                    <td>{label(NOTIFICATION_TYPE, n.type)}</td>
                    <td>{label(NOTIFICATION_CHANNEL, n.channel)}</td>
                    <td>{label(NOTIFICATION_SEND_STATUS, n.status)}</td>
                    <td className={table.nowrap}>
                      {dateTime(n.vendorAcceptedAt)} → {dateTime(n.resultConfirmedAt)}
                    </td>
                    <td>{label(NOTIFICATION_FAILURE_REASON, n.failureReason)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </section>
      )}

      {open === "hold" && <HoldDialog order={o} onClose={close} />}
      {open === "release" && <ReleaseDialog order={o} onClose={close} />}
      {open === "unmask" && <UnmaskDialog orderNo={orderNo} guest={guest} onClose={close} onDone={(x) => setUnmasked((prev) => ({ ...prev, ...x }))} />}
      {open === "address" && <AddressDialog order={o} onClose={close} />}
      {open === "resend" && <ResendDialog orderNo={orderNo} seenCnt={Number(o.CONTRACT_RESEND_CNT)} onClose={close} />}
      {open === "proxy" && <ProxyReturnDialog orderNo={orderNo} items={proxyItems} closedAt={claims.data?.filter((c) => c.rejectionReasonCd === "NOT_ARRIVED").map((c) => c.requestedAt).sort().at(-1)} onClose={close} />}
      {notArrived && <NotArrivedDialog orderNo={orderNo} claim={notArrived} onClose={() => setNotArrived(null)} onDone={(t) => { setNotArrived(null); setClaimNotice(t); }} />}
      {returning && (
        <ReturnDialog
          target={{
            orderItemId: Number(returning.ORDER_ITEM_ID), name: `${returning.STYLE_NM} ${returning.COLOR_DISPLAY_NM}/${returning.SIZE_NM}`,
            remain: Number(returning.ORDER_QTY) - Number(returning.CANCELED_QTY ?? 0) - Number(returning.RETURNED_QTY ?? 0),
            rowVersion: Number(returning.ROW_VER), deliveredAt: returning.DELIVERED_AT,
            requestedAt: openClaimFor(claims.data, Number(returning.ORDER_ITEM_ID)).requestedAt,
          }}
          onClose={close}
        />
      )}
    </>
  );
}

function Empty({ cols, text }: { cols: number; text: string }) {
  return (
    <tr>
      <td colSpan={cols} className={table.empty}>
        {text}
      </td>
    </tr>
  );
}

/** 재판매 의심 근거 (IM-853, 화면 IM-890 A): 보류 구역 안, 함께 센 주문은 상세로 링크 */
function ResaleBasis({ r }: { r: NonNullable<OrderDetail["resale"]> }) {
  return (
    <div className={styles.gapTop}>
      <p className={form.small}>재판매 의심 근거: 최근 {r.periodDays}일 같은 스타일 {r.thresholdQty}개 이상 (같은 회원 또는 같은 배송지 합계)</p>
      <div className={table.wrap}>
        <table className={table.table}>
          <thead><tr><th>품번</th><th className={table.num}>같은 회원</th><th className={table.num}>같은 배송지</th><th>함께 센 주문</th></tr></thead>
          <tbody>
            {r.styles.map((x) => (
              <tr key={x.styleNo}>
                <td className={table.nowrap}>{x.styleNo}</td>
                <td className={table.num}>{x.memberQty}개</td>
                <td className={table.num}>{x.addressQty}개</td>
                <td>{x.orderNos.map((no, i) => <span key={no}>{i > 0 && ", "}<Link to={`/orders/${no}`}>{no}</Link></span>)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  );
}
