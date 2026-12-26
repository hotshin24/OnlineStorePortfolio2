import { useEffect, useRef, useState, type ReactNode } from "react";
import { Link, useParams, useSearchParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { AccessReasonBar } from "../../components/ui/AccessReasonBar";
import { InfoList } from "../../components/ui/InfoList";
import { Loading } from "../../components/ui/Loading";
import { SectionCard } from "../../components/ui/SectionCard";
import {
  BOX_SIZE, DELIVERY_PLACE, EXCESS_HANDLING, label, PICKUP_CANCEL_REASON, PICKUP_CHANGE_REASON, PICKUP_FAILURE_REASON, PICKUP_ITEM_STATUS, PICKUP_MANUAL_CHECK_REASON, PICKUP_REASON,
  PICKUP_REQUEST_STATUS, PICKUP_STATUS, PICKUP_WAYBILL_STATUS, TRACKING_DECISION, WAREHOUSE,
} from "../../config/codes";
import { reasonReady, useAccessReason } from "../../lib/accessReason";
import { isApiError } from "../../lib/api";
import { errorText } from "../../lib/errors";
import { date, dateTime, num } from "../../lib/format";
import { bookedText, checkBooking, countedText, fetchPickup, lineName, pickupItemName, refreshTracking, usePickupAction, type PickupBox } from "../../lib/pickups";
import type { Row } from "../../lib/orders";
import { can, useMe } from "../../lib/session";
import { ActionButtons } from "./ActionButtons";
import { ArrivalDialog, BookDialog, CorrectDialog, CountDialog, DifferenceDialog, ExcessDialog, LossDialog, ReasonDialog, SenderDialog } from "./PickupDialogs";
import { RegisterAccidentButton } from "../accidents/RegisterAccident";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";
import own from "./Pickups.module.css";

// 회수 상세 (22번, 태그 트리 03 3-3). 단추는 (DLV_SHIPMENT, WRITE)일 때만 보이고, 켤지와 막힌 까닭은 서버의 actions대로다. 저장할 때 서버가 다시 검사한다.
// 창에는 행이 아니라 번호만 들고 있다가 지금 읽은 상세에서 찾는다: 409 뒤 다시 읽으면 열린 창도 새 행 버전을 쓴다.
type Open =
  | { k: "sender" | "cancel" | "book" }
  | { k: "cancelBooking" | "notBooked" | "resend" | "check"; pickup: number }
  | { k: "arrival" | "count" | "loss"; box: number }
  | { k: "correct" | "difference"; box: number; item: number }
  | { k: "excess"; item: number }
  | null;

export function PickupDetailPage() {
  const { id = "" } = useParams();
  const [params] = useSearchParams();
  const wanted = params.get("box");
  const reason = useAccessReason();
  const ready = reasonReady(reason);
  const { data: me } = useMe();
  const [open, setOpen] = useState<Open>(null);
  const [notice, setNotice] = useState("");
  const { data, error } = useQuery({ queryKey: ["pickup", id, reason?.code, reason?.desc], queryFn: () => fetchPickup(id, reason!), enabled: ready });
  const check = usePickupAction((pickup: number) => checkBooking(pickup), (x) => setNotice(bookedText(x)));
  const track = usePickupAction((box: number) => refreshTracking(box), () => setNotice("택배사 추적을 다시 읽었습니다."));

  // 송장번호로 들어왔으면 그 박스로 (한 번만)
  const moved = useRef("");
  useEffect(() => {
    const key = `${id}:${wanted}`;
    if (!data || !wanted || moved.current === key) return;
    moved.current = key;
    const el = document.getElementById(`box-${wanted}`);
    el?.scrollIntoView({ block: "center" });
    el?.focus({ preventScroll: true });
  }, [data, id, wanted]);

  const title = (badge?: ReactNode) => (
    <>
      <Link to="/pickups" className={styles.back}>← 회수 목록</Link>
      <div className={`${styles.head} ${styles.pageHead}`}>
        <h1 className={styles.title}>회수 #{id} {badge}</h1>
        <AccessReasonBar />
      </div>
    </>
  );
  if (!ready) return <>{title()}<p className={form.small}>오른쪽 위 열람 사유를 고르면 회수를 불러옵니다.</p></>;
  if (error && !data)
    return <>{title()}<p className={form.alert} role="alert">{isApiError(error) && error.status === 404 ? "회수를 찾을 수 없습니다." : isApiError(error) && error.code === "ADMIN_SCOPE_DENIED" ? "담당 창고의 회수가 아닙니다." : errorText(error)}</p></>;
  if (!data) return <>{title()}<Loading /></>;

  const r = data.request;
  const write = can(me, "DLV_SHIPMENT", "WRITE");
  const pending = r.RESULT_PENDING_YN === "Y";
  const current = Number(r.CURRENT_PICKUP_ID ?? 0);
  const itemOf = (x: unknown) => data.items.find((i) => i.PICKUP_REQUEST_ITEM_ID === x);
  const close = () => setOpen(null);
  const done = (text: string) => {
    setNotice(text);
    close();
  };
  const err = check.error ?? track.error;

  // 이력에는 회수 요청의 상태와 택배 접수의 상태가 함께 온다 (접수의 이력이면 PICKUP_ID가 있음)
  const histStatus = (h: Row, v: unknown) => label(h.PICKUP_ID ? PICKUP_STATUS : PICKUP_REQUEST_STATUS, v);

  const withdrawn = (l: PickupBox["lines"][number]) => l.WITHDRAWN_YN === "Y";
  const boxView = (b: PickupBox) => {
    const bid = Number(b.PICKUP_WAYBILL_ID);
    return (
      <article key={bid} id={`box-${bid}`} tabIndex={-1} className={`${own.box} ${wanted === String(bid) ? own.target : ""}`} aria-label={`박스 ${b.TRACKING_NO}`}>
        <h3 className={own.boxTitle}>{String(b.TRACKING_NO)} <span className={table.badge}>{label(PICKUP_WAYBILL_STATUS, b.PICKUP_WAYBILL_STATUS_CD)}</span></h3>
        <InfoList rows={[["집화", b.PICKED_UP_AT ? dateTime(b.PICKED_UP_AT) : b.DELIVERED_AT || ["IN_TRANSIT", "DELIVERED"].includes(String(b.PICKUP_WAYBILL_STATUS_CD)) ? "집화 시각 모름" : "-"], ["도착 예정일", date(b.EXPECTED_DELIVERY_DT)], ["창고 도착", dateTime(b.DELIVERED_AT)], ["규격", label(BOX_SIZE, b.BOX_SIZE_CD)],
          ...(b.MANUAL_DELIVERY_BASIS_CN ? [["도착 근거", `${b.MANUAL_DELIVERY_BASIS_CN} (${b.MANUAL_DELIVERY_INPUT_BY_ADMIN_USER_NM ?? "담당자"} 입력)`] as [string, ReactNode]] : [])]} />
        {write && (
          <ActionButtons id={`box-${bid}`} actions={b.actions} busy={track.isPending} list={[
            ["ARRIVAL", "도착 입력", () => setOpen({ k: "arrival", box: bid })],
            ["COUNT", "수량 세기", () => setOpen({ k: "count", box: bid })],
            ["CONFIRM_LOSS", "박스 분실로 확정", () => setOpen({ k: "loss", box: bid })],
            ["REFRESH_TRACKING", "추적 다시 읽기", () => track.mutate(bid)],
          ]} />
        )}
        {/* 배송 사고 (13번): 택배사가 가져간 뒤이고 송장을 취소하지 않은 박스만 */}
        {write && !["INVOICE_ISSUED", "INVOICE_CANCELED", "PICKUP_FAILED"].includes(String(b.PICKUP_WAYBILL_STATUS_CD)) && <div className={own.acts}><RegisterAccidentButton kind="pickup" waybillId={bid} /></div>}
        <div className={`${table.wrap} ${styles.gapTop}`} tabIndex={0} role="region" aria-label={`박스 ${b.TRACKING_NO} 상품`}>
          <table className={table.table}>
            <thead><tr><th>상품</th><th className={table.num}>담기로</th><th className={table.num}>센 수량</th><th className={table.num}>부족</th><th className={table.num}>초과</th><th>부족한 까닭 · 훼손</th><th>센 사람 · 때</th></tr></thead>
            <tbody>
              {b.lines.map((l) => {
                const item = Number(l.PICKUP_REQUEST_ITEM_ID);
                const parts = [["분실", l.COURIER_LOST_QTY], ["미동봉", l.NOT_PACKED_QTY], ["다른 박스", l.OTHER_BOX_QTY], ["훼손", l.COURIER_DAMAGED_QTY]].filter(([, q]) => Number(q ?? 0) > 0);
                return (
                  <tr key={item}>
                    <td className={own.item}>
                      {lineName(l, data.items)}
                      {withdrawn(l) && <span className={table.badgeStrong}>철회한 상품</span>}
                      {write && (
                        <ActionButtons id={`line-${bid}-${item}`} actions={l.actions} list={[
                          ["CORRECT", "센 수량 정정", () => setOpen({ k: "correct", box: bid, item })],
                          ["RESOLVE", "차이 확정", () => setOpen({ k: "difference", box: bid, item })],
                        ]} />
                      )}
                    </td>
                    <td className={table.num}>{num(l.BOOKED_QTY)}</td>
                    <td className={table.num}>{l.COUNTED_QTY == null ? "세기 전" : num(l.COUNTED_QTY)}</td>
                    <td className={table.num}>{num(l.SHORTAGE_QTY)}</td>
                    <td className={table.num}>{num(l.EXCESS_QTY)}</td>
                    <td>
                      {parts.map(([t, q]) => `${t} ${q}`).join(" · ") || "-"}
                      {Number(l.SHORTAGE_QTY ?? 0) > 0 && !l.DIFFERENCE_RESOLVED_AT && <span className={table.badgeStrong}>차이 확인 전</span>}
                    </td>
                    <td>
                      {l.COUNTED_AT ? countedText(l) : "-"}
                      {l.COUNT_CORRECTED_AT && <div className={styles.muted}>정정 전 {num(l.PREVIOUS_COUNTED_QTY)} → {num(l.COUNTED_QTY)} · {String(l.COUNT_CORRECTION_REASON_CN ?? "")} · {String(l.COUNT_CORRECTED_BY_ADMIN_USER_NM ?? "")} {dateTime(l.COUNT_CORRECTED_AT)}</div>}
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
        <details className={styles.gapTop}>
          <summary className={form.small}>추적 {b.events.length}건</summary>
          <div className={table.wrap} tabIndex={0} role="region" aria-label={`박스 ${b.TRACKING_NO} 추적`}>
            <table className={table.table}>
              <thead><tr><th>발생 일시</th><th>위치</th><th>택배사 내용</th><th>우리 상태</th><th>반영</th></tr></thead>
              <tbody>
                {b.events.map((e, n) => (
                  <tr key={n}><td className={table.nowrap}>{dateTime(e.EVENT_OCCURRED_AT)}</td><td>{String(e.LOCATION_NM ?? "-")}</td><td>{String(e.COURIER_EVENT_NM ?? "-")}</td><td>{label(PICKUP_WAYBILL_STATUS, e.PICKUP_WAYBILL_STATUS_CD)}</td><td>{label(TRACKING_DECISION, e.STATUS_DECISION_CD)}</td></tr>
                ))}
              </tbody>
            </table>
          </div>
        </details>
      </article>
    );
  };

  const pickupView = (p: Row) => {
    const pid = Number(p.PICKUP_ID);
    const merged = (p.MERGED_REQUEST_IDS as unknown as number[] | undefined)?.filter((x) => String(x) !== id) ?? [];
    return (
      <section key={pid} className={styles.gapTop} aria-label={`접수 ${pid}`}>
        <h3 className={own.boxTitle}>접수 #{pid} <span className={table.badge}>{label(PICKUP_STATUS, p.PICKUP_STATUS_CD)}</span>{pid === current && pending && <span className={table.badgeStrong}>접수 결과 확인 중</span>}</h3>
        <InfoList rows={[
          ["접수 번호", String(p.COURIER_BOOKING_NO ?? "-")], ["접수 일시", dateTime(p.PICKUP_BOOKED_AT)], ["방문 예정일", date(p.SCHEDULED_VISIT_DT)],
          ...(p.PICKUP_FAILURE_REASON_CD ? [["실패 사유", label(PICKUP_FAILURE_REASON, p.PICKUP_FAILURE_REASON_CD)] as [string, ReactNode]] : []),
          ...(p.PICKUP_CANCEL_REASON_CD ? [["취소 사유", label(PICKUP_CANCEL_REASON, p.PICKUP_CANCEL_REASON_CD)] as [string, ReactNode]] : []),
          ...(merged.length > 0 ? [["함께 접수한 회수", merged.map((x) => <Link key={x} to={`/pickups/${x}`}>#{x} </Link>)] as [string, ReactNode]] : []),
        ]} />
        {data.boxes.filter((b) => Number(b.PICKUP_ID) === pid).map(boxView)}
      </section>
    );
  };

  const box = open && "box" in open ? data.boxes.find((b) => Number(b.PICKUP_WAYBILL_ID) === open.box) : undefined;
  const line = open && "box" in open && "item" in open ? box?.lines.find((l) => Number(l.PICKUP_REQUEST_ITEM_ID) === open.item) : undefined;
  const excess = open?.k === "excess" ? itemOf(open.item) : undefined;

  return (
    <>
      {title(<span className={table.badgeStrong}>{label(PICKUP_REQUEST_STATUS, r.PICKUP_REQUEST_STATUS_CD)}</span>)}
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {(err || error) && (
        <p className={form.alert} role="alert">
          {errorText(err ?? error)}{" "}
          {write && pending && isApiError(check.error) && check.error.code === "PICKUP_BOXES_REQUIRED" && (
            <button type="button" className={form.textLink} onClick={() => setOpen({ k: "check", pickup: current })}>담았던 박스를 적어 다시 확인</button>
          )}
        </p>
      )}
      {pending && <p className={form.alert}>접수됐는지 확인하는 중입니다. 다시 접수하지 마세요. 기사가 두 번 갈 수 있습니다.</p>}
      {r.PICKUP_MANUAL_CHECK_REASON_CD && !r.MANUAL_CHECK_RESOLVED_AT && <p className={form.alert}>예외: {label(PICKUP_MANUAL_CHECK_REASON, r.PICKUP_MANUAL_CHECK_REASON_CD)}</p>}
      {!write && <p className={form.small}>회수 처리 권한(쓰기)이 없어 보기만 합니다.</p>}

      <div className={styles.grid}>
        <SectionCard title="요청">
          <InfoList rows={[
            ["원인", label(PICKUP_REASON, r.PICKUP_REASON_CD)],
            ["주문번호", can(me, "ORD_ORDER") ? <Link to={`/orders/${r.ORDER_NO}`}>{String(r.ORDER_NO)}</Link> : String(r.ORDER_NO ?? "-")],
            ["신청 번호", String(r.CLAIM_NO ?? "-")], ["도착 창고", label(WAREHOUSE, String(r.WAREHOUSE_ID))], ["접수 목표일(회사 기준)", date(r.INTERNAL_PICKUP_TARGET_DT)], ["희망 방문일", date(r.DESIRED_PICKUP_DT)],
            ...(r.PICKUP_DUE_AT ? [["회수 기한", <>{dateTime(r.PICKUP_DUE_AT)} {r.PICKUP_OVERDUE_YN === "Y" && <span className={table.badgeStrong}>회수 기한 지남</span>}</>] as [string, ReactNode]] : []),
            ["첫 박스 도착", dateTime(r.FIRST_BOX_ARRIVED_AT)], ["마지막 박스 도착", dateTime(r.LAST_BOX_ARRIVED_AT)], ["다시 접수", `${num(r.PICKUP_RETRY_CNT)}번`],
          ]} />
          {write && <div><ActionButtons id="request" actions={data.actions} list={[["CANCEL", "회수 취소", () => setOpen({ k: "cancel" })]]} /></div>}
        </SectionCard>
        <SectionCard title="회수지">
          <InfoList rows={[
            ["보내는 사람", String(r.SENDER_NM ?? "-")], ["휴대폰", String(r.SENDER_MOBILE_PHONE_NUMBER ?? "-")],
            ["주소", r.ROAD_ADDR ? `(${r.POSTAL_CODE_VAL ?? "-"}) ${r.ROAD_ADDR}` : "-"], ["회수 장소", label(DELIVERY_PLACE, r.PICKUP_PLACE_CD)],
          ]} />
          {write && <div><ActionButtons id="sender" actions={data.actions} list={[["CHANGE_SENDER", "회수지 바꾸기", () => setOpen({ k: "sender" })]]} /></div>}
        </SectionCard>
      </div>

      <SectionCard title="회수 분실과 고객 환불">
        <p>택배사가 인정한 분실은 회수 완료와 도착 상품의 반품 확인 뒤 서버가 환불을 요청합니다. 고객 환불은 택배사 배상금 수령을 기다리지 않습니다. 택배사가 인정하지 않은 상품은 별도 심사를 거칩니다.</p>
        {r.ORDER_NO && can(me, "PAY_PAYMENT") && <Link to={`/refund-requests?orderNo=${encodeURIComponent(String(r.ORDER_NO))}`}>이 주문의 환불 요청·처리 결과 확인</Link>}
      </SectionCard>
      <section className={styles.block} aria-labelledby="pickup-items">
        <h2 id="pickup-items">상품</h2>
        <div className={table.wrap} tabIndex={0} role="region" aria-label="회수 상품">
          <table className={table.table}>
            <thead><tr><th>상품</th><th>상태</th>{["요청", "취소", "접수", "집화", "도착", "미도착", "초과", "분실", "훼손"].map((t) => <th key={t} className={table.num}>{t}</th>)}</tr></thead>
            <tbody>
              {data.items.map((i) => (
                <tr key={String(i.PICKUP_REQUEST_ITEM_ID)}>
                  <td className={own.item}>
                    {pickupItemName(i)}
                    {Number(i.EXCESS_ARRIVED_QTY ?? 0) > 0 && <div className={styles.muted}>요청하지 않은 상품 {num(i.EXCESS_ARRIVED_QTY)}개 (고객 물건){i.EXCESS_HANDLING_CD && ` · ${label(EXCESS_HANDLING, i.EXCESS_HANDLING_CD)}`}</div>}
                    {write && Number(i.EXCESS_ARRIVED_QTY ?? 0) > 0 && <ActionButtons id={`item-${i.PICKUP_REQUEST_ITEM_ID}`} actions={i.actions} list={[["HANDLE_EXCESS", "초과 처리", () => setOpen({ k: "excess", item: Number(i.PICKUP_REQUEST_ITEM_ID) })]]} />}
                    {i.LOST_CLAIM_ITEM_ID != null && <div><Link to={`/lost-claims/${i.LOST_CLAIM_ITEM_ID}`}>오지 않은 상품 심사</Link></div>}
                  </td>
                  <td className={table.nowrap}>{label(PICKUP_ITEM_STATUS, i.PICKUP_REQUEST_ITEM_STATUS_CD)}</td>
                  {[i.REQUEST_QTY, i.CANCELED_QTY, i.BOOKED_QTY, i.PICKED_UP_QTY, i.ARRIVED_QTY, i.NOT_ARRIVED_QTY, i.EXCESS_ARRIVED_QTY, i.COURIER_LOST_QTY, i.COURIER_DAMAGED_QTY].map((q, n) => <td key={n} className={table.num}>{num(q)}</td>)}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        {data.items.some((i) => Number(i.ARRIVED_QTY ?? 0) > 0) && r.CLAIM_NO && (
          <p className={form.small}>
            센 상품은 나머지 박스를 기다리지 않고 반품 확인을 할 수 있습니다. <Link to={`/returns?claimNo=${encodeURIComponent(String(r.CLAIM_NO))}`}>반품 목록에서 확인</Link>
          </p>
        )}
      </section>

      <div className={own.card}>
      <SectionCard title="접수와 박스">
        {write && (
          <ActionButtons id="booking" actions={data.actions} busy={check.isPending} list={[
            ["BOOK", "택배 접수", () => setOpen({ k: "book" })],
            ["CHECK_RESULT", "접수 결과 확인", () => check.mutate(current)],
            ["RESEND", "같은 접수 다시 보내기", () => setOpen({ k: "resend", pickup: current })],
            ["NOT_BOOKED", "접수되지 않음으로 닫기", () => setOpen({ k: "notBooked", pickup: current })],
            ["CANCEL_BOOKING", "접수 취소", () => setOpen({ k: "cancelBooking", pickup: current })],
          ]} />
        )}
        {data.pickups.length === 0 && <p className={styles.muted}>아직 택배 접수가 없습니다.</p>}
        {data.pickups.map(pickupView)}
      </SectionCard>
      </div>

      <section className={`${styles.block} ${styles.gapTop}`} aria-labelledby="pickup-history">
        <h2 id="pickup-history">상태 이력</h2>
        <div className={table.wrap} tabIndex={0} role="region" aria-label="회수 상태 이력">
          <table className={table.table}>
            <thead><tr><th>일시</th><th>대상</th><th>상태</th><th>까닭</th><th>처리</th></tr></thead>
            <tbody>
              {data.history.map((h, n) => (
                <tr key={n}>
                  <td className={table.nowrap}>{dateTime(h.CHANGED_AT)}</td>
                  <td className={table.nowrap}>{h.PICKUP_ID ? `접수 #${h.PICKUP_ID}` : "회수"}</td>
                  <td>{!h.BEFORE_STATUS_CD || h.BEFORE_STATUS_CD === h.AFTER_STATUS_CD ? histStatus(h, h.AFTER_STATUS_CD) : `${histStatus(h, h.BEFORE_STATUS_CD)} → ${histStatus(h, h.AFTER_STATUS_CD)}`}</td>
                  <td>{label(PICKUP_CHANGE_REASON, h.PICKUP_STATUS_CHANGE_REASON_CD)}{h.CHANGE_REASON_CN && ` · ${h.CHANGE_REASON_CN}`}</td>
                  <td className={table.nowrap}>{h.CREATED_BY_TYPE_CD === "ADMIN" ? String(h.CREATED_BY_ADMIN_USER_NM ?? "관리자") : "자동"}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </section>

      {open?.k === "cancel" && <ReasonDialog kind="cancel" id={Number(id)} rowVersion={Number(r.ROW_VER)} onClose={close} onDone={done} />}
      {(open?.k === "cancelBooking" || open?.k === "notBooked") && <ReasonDialog kind={open.k} id={open.pickup} rowVersion={0} onClose={close} onDone={done} />}
      {open?.k === "sender" && <SenderDialog request={r} onClose={close} onDone={done} />}
      {(open?.k === "book" || open?.k === "resend" || open?.k === "check") && <BookDialog kind={open.k} targetId={"pickup" in open ? open.pickup : Number(id)} items={open.k === "book" ? data.items : [...data.items, ...(data.mergedItems ?? []).map((i) => ({ ...i, OTHER_REQUEST_YN: "Y" }))]} onClose={close} onDone={(x) => done(bookedText(x))} />}
      {open?.k === "arrival" && box && <ArrivalDialog box={box} onClose={close} onDone={done} />}
      {open?.k === "count" && box && <CountDialog box={box} items={data.items} onClose={close} onDone={done} />}
      {open?.k === "loss" && box && <LossDialog box={box} items={data.items} onClose={close} onDone={done} />}
      {open?.k === "correct" && box && line && <CorrectDialog box={box} line={line} name={lineName(line, data.items)} onClose={close} onDone={done} />}
      {open?.k === "difference" && box && line && <DifferenceDialog box={box} line={line} withdrawn={withdrawn(line)} name={lineName(line, data.items)} onClose={close} onDone={done} />}
      {excess && <ExcessDialog item={excess} onClose={close} onDone={done} />}
    </>
  );
}
