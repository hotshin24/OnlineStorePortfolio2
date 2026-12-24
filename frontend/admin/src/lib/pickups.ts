import { useRef } from "react";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { reasonHeaders, type AccessReason } from "./accessReason";
import { adminCall, isApiError } from "./api";
import { dateTime } from "./format";
import type { Row } from "./orders";

// 배송 회수 관리자 API (22번, 계약 docs/db/2차구현/API계약_배송회수.md 1~4묶음, 16번).
// 조회 응답은 DB 칸 이름 대문자, 요청 본문과 처리 응답은 camelCase. 수량·기한·할 수 있는 처리는 서버 값만 쓴다.

/** 처리 이름 → null이면 지금 할 수 있음, 글이면 막힌 까닭. 칸이 없으면 모르는 처리라 단추를 두지 않는다 */
export type Actions = Record<string, string | null>;
export type Acted = Row & { actions?: Actions };
export type PickupBox = Acted & { lines: Acted[]; events: Row[] };
export type PickupDetail = { request: Row; items: Acted[]; pickups: Row[]; boxes: PickupBox[]; history: Row[]; actions: Actions };
export type PickupPage = { page: number; size: number; totalCnt: number; items: Row[] };
export type PickupCounts = Partial<Record<"PICKUP_READY" | "PICKUP_BOOKED" | "PICKUP_FAILED" | "ARRIVAL_CHECKING" | "RESULT_PENDING" | "COUNT_WAITING" | "MANUAL_OPEN" | "OVERDUE", number>>;
export type NextAction = "COUNT" | "ARRIVAL" | "RESTORE" | "CUSTOMER_PROPERTY" | "VIEW";
export type FoundBox =
  | { KIND: "PICKUP"; PICKUP_WAYBILL_ID: number; TRACKING_NO: string; PICKUP_WAYBILL_STATUS_CD: string; REQUESTS: { PICKUP_REQUEST_ID: number; PICKUP_REQUEST_STATUS_CD: string; NEXT_ACTION_CD: NextAction }[] }
  | { KIND: "SHIPMENT"; SHIPMENT_REQUEST_IDS: number[] };
export type BookResult = { pickupId: number; resultPending: boolean; courierBookingNo: string | null; scheduledVisitDt: string | null; trackingNos: string[] };
export type BoxInput = { boxSizeCd: string; lines: { pickupRequestItemId: number; qty: number }[] };
export type SenderInput = {
  name: string; mobilePhone: string; postalCode: string; roadAddress: string; lotNumberAddress: string | null; legalDongCd: string | null;
  detailAddress: string; placeCd: string; requestNote: string | null; rowVersion: number;
};

/** 목록 검색 조건 (주소 ?… 와 같은 이름) */
export const PICKUP_KEYS = ["status", "reason", "warehouseId", "claimNo", "orderNo", "from", "to", "manualOpen", "overdue", "countWaiting", "resultPending", "page", "size"] as const;

const REQ = "/api/admin/pickup-requests", BOX = "/api/admin/pickup-waybills", BOOK = "/api/admin/pickups";
const send = <T>(path: string, body?: unknown, method = "POST"): Promise<T> => adminCall(path, { method, ...(body === undefined ? {} : { body: JSON.stringify(body) }) });

/** 상태 칸의 "끝나지 않은 것"(OPEN)과 "전체"(ALL)는 화면의 값이라 서버 조건으로 바꿔 보낸다 */
export function fetchPickups(q: URLSearchParams): Promise<PickupPage> {
  const p = new URLSearchParams(q), status = p.get("status");
  if (status === "OPEN" || status === "ALL") p.delete("status");
  if (status === "OPEN") p.set("openOnly", "true");
  return adminCall(`${REQ}?${p}`);
}
export const createPickup = (b: { claimNo: string; internalPickupTargetDt: string; desiredPickupDt: string | null; requestNote: string | null }) => send<{ pickupRequestId: number }>(REQ, b);
export const fetchPickupCounts = (): Promise<PickupCounts> => adminCall(`${REQ}/counts`);
export const findBox = (trackingNo: string): Promise<FoundBox> => adminCall(`${BOX}/by-tracking-no?trackingNo=${encodeURIComponent(trackingNo)}`);
export const fetchPickup = (id: string, reason: AccessReason): Promise<PickupDetail> => adminCall(`${REQ}/${encodeURIComponent(id)}`, { headers: reasonHeaders(reason) });

export const inputArrival = (box: number, b: { arrivedAt: string; basis: string; rowVersion: number }) => send(`${BOX}/${box}/arrival`, b);
export const countBox = (box: number, b: { methodCd: string; lines: { pickupRequestItemId: number; countedQty: number; damagedQty: number }[]; rowVersion: number }) => send(`${BOX}/${box}/count`, b);
export const correctCount = (box: number, item: number, b: { countedQty: number; reason: string; rowVersion: number }) => send(`${BOX}/${box}/items/${item}/count-correction`, b);
export const resolveDifference = (box: number, item: number, b: { courierLostQty: number; notPackedQty: number; otherBoxQty: number; rowVersion: number }) => send(`${BOX}/${box}/items/${item}/difference`, b);
export const confirmLoss = (box: number, rowVersion: number) => send(`${BOX}/${box}/loss-confirmation`, { rowVersion });
export const refreshTracking = (box: number) => send(`${BOX}/${box}/tracking-refresh`);
export const handleExcess = (item: number, b: { handlingCd: string; rowVersion: number }) => send(`/api/admin/pickup-request-items/${item}/excess-handling`, b);
export const changeSender = (id: number, b: SenderInput) => send(`${REQ}/${id}/sender`, b, "PUT");
export const cancelPickupRequest = (id: number, b: { reasonDesc: string; rowVersion: number }) => send(`${REQ}/${id}/cancel`, b);
export const bookPickup = (id: number, boxes: BoxInput[]) => send<BookResult>(BOOK, { pickupRequestIds: [id], boxes });
export const resendBooking = (pickup: number, boxes: BoxInput[]) => send<BookResult>(`${BOOK}/${pickup}/resend`, { boxes });
/** 택배사의 답에 박스 구성이 없으면 409이고, 그때만 담았던 박스를 함께 보낸다 */
export const checkBooking = (pickup: number, boxes?: BoxInput[]) => send<BookResult>(`${BOOK}/${pickup}/result-check`, boxes && { boxes });
export const closeNotBooked = (pickup: number, reasonDesc: string) => send(`${BOOK}/${pickup}/not-booked`, { reasonDesc });
export const cancelBooking = (pickup: number, reasonDesc: string) => send(`${BOOK}/${pickup}/cancel`, { reasonDesc });

const KEYS = ["pickup", "pickups", "pickupCounts", "returns", "shipment", "order"];

/** 회수 처리 공통: 성공하면 다시 읽고 닫음. 409면 창은 연 채 최신 값을 다시 읽음(쓴 글은 창에 남음, 자동으로 다시 보내지 않음) */
export function usePickupAction<V, R = unknown>(fn: (v: V) => Promise<R>, onDone: (r: R) => void) {
  const qc = useQueryClient();
  const reload = () => KEYS.forEach((k) => qc.invalidateQueries({ queryKey: [k] }));
  // isPending은 다음 그리기 때 바뀌어, 빠르게 두 번 누르면 요청이 두 번 나간다. 누른 그 순간 잠근다
  const locked = useRef(false);
  const m = useMutation({
    mutationFn: fn,
    onSettled: () => {
      locked.current = false;
    },
    onSuccess: (r) => {
      reload();
      onDone(r);
    },
    onError: (e) => {
      // 409는 남이 먼저 바꾼 것, 502와 끊긴 연결은 됐는지 모르는 것이라 모두 최신 값을 보인다
      if (!isApiError(e) || e.status === 409 || e.status >= 500) reload();
    },
  });
  const mutate = (v: V) => {
    if (locked.current) return;
    locked.current = true;
    m.mutate(v);
  };
  return { mutate, isPending: m.isPending, error: m.error };
}

/** 0 이상 정수만. 빈칸은 null (빈칸과 0을 구분, 세기 창) */
export const qtyOf = (s: string): number | null => (/^\d{1,6}$/.test(s.trim()) ? Number(s.trim()) : null);

export const pickupItemName = (i: Row | undefined) => (i ? `${String(i.ITEM_NM ?? "상품")} · ${String(i.COLOR_NM ?? "-")} / ${String(i.SIZE_NM ?? "-")}` : "상품");

/** 박스 줄의 상품 이름. 합친 박스에는 다른 회수의 상품도 있어 이 회수의 상품 목록에 없을 수 있다. 이름을 모르면 지어내지 않고 번호로 */
export function lineName(l: Row, items: Row[]): string {
  const other = l.OTHER_REQUEST_YN === "Y" ? ` (회수 #${l.PICKUP_REQUEST_ID})` : "";
  const found = l.ITEM_NM ? l : items.find((i) => i.PICKUP_REQUEST_ITEM_ID === l.PICKUP_REQUEST_ITEM_ID);
  return (found ? pickupItemName(found) : `상품 번호 ${l.PICKUP_REQUEST_ITEM_ID}`) + other;
}

export const bookedText = (r: BookResult) =>
  r.resultPending
    ? "택배사의 답을 받지 못했습니다. 접수됐는지 확인하는 중이니 다시 접수하지 마세요. 기사가 두 번 갈 수 있습니다."
    : `택배 접수를 마쳤습니다. 접수 번호 ${r.courierBookingNo ?? "-"} · 방문 예정 ${r.scheduledVisitDt ?? "-"} · 송장 ${r.trackingNos.join(", ")}`;

export const countedText = (l: Row) => `${l.COUNTED_BY_ADMIN_USER_NM ? `${l.COUNTED_BY_ADMIN_USER_NM} ` : ""}${dateTime(l.COUNTED_AT)}`;
