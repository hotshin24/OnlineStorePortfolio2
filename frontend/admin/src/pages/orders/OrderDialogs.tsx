import { useState, type ReactNode } from "react";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { PostcodeDialog } from "../../components/ui/PostcodeDialog";
import { isApiError } from "../../lib/api";
import { errorText } from "../../lib/errors";
import { reasonReady, useAccessReason } from "../../lib/accessReason";
import {
  changeAddress, confirmReturn, holdOrder, releaseOrder, resendContract, unmaskOrder,
  type AddressInput, type OrderDetail, type ReturnResult, type Row, type Unmasked,
} from "../../lib/orders";
import { ACCESS_REASON, DELIVERY_PLACE, ENTRANCE_ACCESS_METHOD, HOLD_REASON, HOLD_RELEASE_REASON, label, REQUEST_CHANNEL, REQUESTER_TYPE } from "../../config/codes";
import { won } from "../../lib/format";
import form from "../../components/ui/Form.module.css";
import styles from "./Orders.module.css";

// 관리자 02 주문 상세의 처리 창 (구현 IM-552 A). 저장하면 서버가 돌려준 주문 상세로 화면을 바꾸고 목록 캐시는 무효로 (IM-539 A).
// 행 버전이 다르면 409: 다른 사람이 먼저 바꿨다는 안내 뒤 상세를 다시 읽는다.


/** 관리자 API 처리 기록의 요청자 (보류·해제·배송지 변경, 구현 IM-455 A): 고객 화면 경로는 받지 않음 */
const REQUESTERS = REQUESTER_TYPE.filter(([c]) => ["ORDERER", "RECIPIENT", "ADMIN"].includes(c));
const CHANNELS = REQUEST_CHANNEL.filter(([c]) => c !== "CUSTOMER_SCREEN");

function useSaved(orderNo: string) {
  const qc = useQueryClient();
  return {
    done: (d: OrderDetail) => {
      qc.setQueryData(["order", orderNo], d);
      qc.invalidateQueries({ queryKey: ["orders"] });
    },
    reload: () => {
      qc.invalidateQueries({ queryKey: ["order", orderNo] });
      qc.invalidateQueries({ queryKey: ["orders"] });
    },
  };
}

function Select({ label: l, value, onChange, list, empty }: { label: string; value: string; onChange: (v: string) => void; list: readonly (readonly [string, string])[]; empty?: string }) {
  return (
    <label className={form.field}>
      <span>{l}</span>
      <select className={form.control} value={value} onChange={(e) => onChange(e.target.value)}>
        {empty !== undefined && <option value="">{empty}</option>}
        {list.map(([c, n]) => (
          <option key={c} value={c}>
            {n}
          </option>
        ))}
      </select>
    </label>
  );
}

function RequesterFields({ requester, channel, onRequester, onChannel }: { requester: string; channel: string; onRequester: (v: string) => void; onChannel: (v: string) => void }) {
  return (
    <div className={styles.pair}>
      <Select label="요청자" value={requester} onChange={onRequester} list={REQUESTERS} />
      <Select label="접수 경로" value={channel} onChange={onChannel} list={CHANNELS} />
    </div>
  );
}

function Memo({ value, onChange, required }: { value: string; onChange: (v: string) => void; required?: boolean }) {
  return (
    <label className={form.field}>
      <span>메모{required ? " (기타면 필수)" : ""}</span>
      <textarea className={form.control} rows={3} maxLength={200} value={value} onChange={(e) => onChange(e.target.value)} />
    </label>
  );
}

function Actions({ busy, ok, okText, onCancel }: { busy: boolean; ok: boolean; okText: string; onCancel: () => void }): ReactNode {
  return (
    <>
      <button type="button" className={styles.cancel} onClick={onCancel}>
        취소
      </button>
      <button type="submit" form="order-dialog-form" className={styles.ok} disabled={busy || !ok}>
        {busy ? "처리 중…" : okText}
      </button>
    </>
  );
}

/** 보류 걸기 (설계 상세 ②, 주문 7-6 A, AD-50 A, IM-400 A) */
export function HoldDialog({ order, onClose }: { order: Row; onClose: () => void }) {
  const orderNo = String(order.ORDER_NO);
  const saved = useSaved(orderNo);
  const [reasonCd, setReasonCd] = useState("");
  const [memo, setMemo] = useState("");
  const [requester, setRequester] = useState("ADMIN");
  const [channel, setChannel] = useState("INTERNAL");
  const m = useMutation({
    mutationFn: () => holdOrder(orderNo, { holdReasonCd: reasonCd, memo, requesterTypeCd: requester, requestChannelCd: channel, rowVersion: Number(order.ROW_VERSION_NO) }),
    onSuccess: (d) => {
      saved.done(d);
      onClose();
    },
    onError: (e) => isApiError(e) && e.code === "ROW_VERSION_CONFLICT" && saved.reload(),
  });
  const ok = reasonCd !== "" && (reasonCd !== "OTHER" || memo.trim() !== "");
  return (
    <Dialog title="주문 보류 걸기" open onClose={onClose} actions={<Actions busy={m.isPending} ok={ok} okText="보류 걸기" onCancel={onClose} />}>
      <form id="order-dialog-form" className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={form.small}>아직 창고를 떠나지 않은 출고 요청이 모두 보류됩니다. 1차에는 고객 안내를 보내지 않습니다.</p>
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
        <Select label="보류 사유" value={reasonCd} onChange={setReasonCd} list={HOLD_REASON} empty="고르세요" />
        <RequesterFields requester={requester} channel={channel} onRequester={setRequester} onChannel={setChannel} />
        <Memo value={memo} onChange={setMemo} required />
      </form>
    </Dialog>
  );
}

/** 보류 해제 (설계 상세 ②④, IM-400 A). 주문 종료로 자동 해제(ORDER_CLOSED)는 고르지 않음 */
export function ReleaseDialog({ order, onClose }: { order: Row; onClose: () => void }) {
  const orderNo = String(order.ORDER_NO);
  const saved = useSaved(orderNo);
  const [reasonCd, setReasonCd] = useState("");
  const [memo, setMemo] = useState("");
  const [requester, setRequester] = useState("ADMIN");
  const [channel, setChannel] = useState("INTERNAL");
  const m = useMutation({
    mutationFn: () => releaseOrder(orderNo, { releaseReasonCd: reasonCd, memo, requesterTypeCd: requester, requestChannelCd: channel, rowVersion: Number(order.ROW_VERSION_NO) }),
    onSuccess: (d) => {
      saved.done(d);
      onClose();
    },
    onError: (e) => isApiError(e) && e.code === "ROW_VERSION_CONFLICT" && saved.reload(),
  });
  const ok = reasonCd !== "" && (reasonCd !== "OTHER" || memo.trim() !== "");
  return (
    <Dialog title="주문 보류 해제" open onClose={onClose} actions={<Actions busy={m.isPending} ok={ok} okText="보류 해제" onCancel={onClose} />}>
      <form id="order-dialog-form" className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={form.small}>지금 보류: {label(HOLD_REASON, order.HOLD_REASON_CD)}. 해제하면 출고 요청의 주문 보류도 함께 풀립니다.</p>
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
        <Select label="해제 사유" value={reasonCd} onChange={setReasonCd} list={HOLD_RELEASE_REASON.filter(([c]) => c !== "ORDER_CLOSED")} empty="고르세요" />
        <RequesterFields requester={requester} channel={channel} onRequester={setRequester} onChannel={setChannel} />
        <Memo value={memo} onChange={setMemo} required />
      </form>
    </Dialog>
  );
}

const GROUPS: [string, string][] = [
  ["ORDERER", "주문자 (이름·휴대폰·이메일)"],
  ["RECIPIENT_CONTACT", "수령인 (이름·휴대폰)"],
  ["DELIVERY_ADDRESS", "배송지 (상세 주소·공동현관·배송 요청)"],
];

/** 가림 해제 (설계 상세 ⑩, 권한 ORD_ORDER PII_UNMASK, 구현 IM-316 A). 고른 그룹만, 조회 사유로 접속 기록 UNMASK 1행 */
export function UnmaskDialog({ orderNo, guest, onClose, onDone }: { orderNo: string; guest: boolean; onClose: () => void; onDone: (u: Unmasked) => void }) {
  const reason = useAccessReason();
  const [groups, setGroups] = useState<string[]>([]);
  const m = useMutation({
    mutationFn: () => unmaskOrder(orderNo, groups, reason!),
    onSuccess: (u) => {
      onDone(u);
      onClose();
    },
  });
  const list = GROUPS.filter(([g]) => !(guest && g === "ORDERER"));
  return (
    <Dialog title="개인정보 가림 해제" open onClose={onClose} actions={<Actions busy={m.isPending} ok={groups.length > 0 && reasonReady(reason)} okText="가림 해제" onCancel={onClose} />}>
      <form id="order-dialog-form" className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={form.small}>고른 항목만 원문을 보입니다. 열람 사유 "{reason ? label(ACCESS_REASON, reason.code) : "없음"}"로 개인정보 접속 기록(가림 해제)에 남습니다.</p>
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
        <fieldset className={form.fieldset}>
          <legend className={form.legend}>볼 항목</legend>
          <div className={styles.checkList}>
            {list.map(([g, n]) => (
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

const EMPTY_ADDRESS: AddressInput = {
  recipientNm: "", recipientPhone: "", postalCode: "", roadAddr: "", lotNumberAddr: "", detailAddress: "",
  deliveryPlaceCd: "DOOR", entranceAccessMethodCd: "FREE_ACCESS", entranceAccess: "", deliveryRequest: "", legalDongCd: "",
};

/** 배송지 변경 (설계 상세 ⑪, 1차는 창고 작업 지시 전까지 OC-374 A, IM-404 A~IM-406 A). 바뀐 항목 이름만 작업 로그에 */
export function AddressDialog({ order, onClose }: { order: Row; onClose: () => void }) {
  const orderNo = String(order.ORDER_NO);
  const saved = useSaved(orderNo);
  const [a, setA] = useState<AddressInput>(EMPTY_ADDRESS);
  const [requester, setRequester] = useState("ORDERER");
  const [channel, setChannel] = useState("PHONE");
  const [identity, setIdentity] = useState("ORDER_INFO_MATCH");
  const [memo, setMemo] = useState("");
  const [zip, setZip] = useState(false);
  const set = (k: keyof AddressInput, v: string) => setA((x) => ({ ...x, [k]: v }));
  const m = useMutation({
    mutationFn: () => changeAddress(orderNo, { address: a, memo, requesterTypeCd: requester, requestChannelCd: channel, identityCheckMethodCd: identity, rowVersion: Number(order.ROW_VERSION_NO) }),
    onSuccess: (d) => {
      saved.done(d);
      onClose();
    },
    onError: (e) => isApiError(e) && e.code === "ROW_VERSION_CONFLICT" && saved.reload(),
  });
  const ok = a.recipientNm.trim() !== "" && /^[0-9-]{9,20}$/.test(a.recipientPhone) && /^[0-9]{5}$/.test(a.postalCode) && a.roadAddr !== "" && a.detailAddress.trim() !== ""
    && (a.entranceAccessMethodCd !== "PASSWORD" || a.entranceAccess.trim() !== "");
  return (
    <Dialog title="배송지 변경" open onClose={onClose} wide actions={<Actions busy={m.isPending} ok={ok} okText="변경" onCancel={onClose} />}>
      <form id="order-dialog-form" className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={form.small}>창고 작업 지시 전 주문만 바꿀 수 있습니다. 배송지 전체를 다시 입력하고, 바꾸기 전 값은 처리 기록에 암호화해 남깁니다.</p>
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
        <div className={styles.pair}>
          <label className={form.field}>
            <span>수령인</span>
            <input className={form.control} maxLength={50} value={a.recipientNm} onChange={(e) => set("recipientNm", e.target.value)} />
          </label>
          <label className={form.field}>
            <span>수령인 휴대폰</span>
            <input className={form.control} inputMode="tel" value={a.recipientPhone} onChange={(e) => set("recipientPhone", e.target.value)} placeholder="010-0000-0000" />
          </label>
        </div>
        <div className={styles.zip}>
          <label className={form.field}>
            <span>우편번호</span>
            <input className={form.control} value={a.postalCode} readOnly />
          </label>
          <button type="button" className={styles.reset} onClick={() => setZip(true)}>
            우편번호 찾기
          </button>
        </div>
        <label className={form.field}>
          <span>도로명 주소</span>
          <input className={form.control} value={a.roadAddr} readOnly />
        </label>
        <label className={form.field}>
          <span>상세 주소</span>
          <input className={form.control} maxLength={200} value={a.detailAddress} onChange={(e) => set("detailAddress", e.target.value)} />
        </label>
        <div className={styles.pair}>
          <Select label="배송 장소" value={a.deliveryPlaceCd} onChange={(v) => set("deliveryPlaceCd", v)} list={DELIVERY_PLACE} />
          <Select label="공동현관 출입" value={a.entranceAccessMethodCd} onChange={(v) => set("entranceAccessMethodCd", v)} list={ENTRANCE_ACCESS_METHOD} />
        </div>
        {(a.entranceAccessMethodCd === "PASSWORD" || a.entranceAccessMethodCd === "OTHER") && (
          <label className={form.field}>
            <span>공동현관 출입 정보</span>
            <input className={form.control} maxLength={100} value={a.entranceAccess} onChange={(e) => set("entranceAccess", e.target.value)} />
          </label>
        )}
        <label className={form.field}>
          <span>배송 요청</span>
          <input className={form.control} maxLength={300} value={a.deliveryRequest} onChange={(e) => set("deliveryRequest", e.target.value)} />
        </label>
        <RequesterFields requester={requester} channel={channel} onRequester={setRequester} onChannel={setChannel} />
        <Select label="본인 확인" value={identity} onChange={setIdentity} list={[["ORDER_INFO_MATCH", "주문 정보 대조"], ["NONE", "없음 (관리자 판단)"]]} />
        <Memo value={memo} onChange={setMemo} />
      </form>
      <PostcodeDialog
        open={zip}
        onClose={() => setZip(false)}
        onPick={(r) => {
          setA((x) => ({ ...x, postalCode: r.postalCode, roadAddr: r.roadAddr, lotNumberAddr: r.lotNumberAddr, legalDongCd: r.legalDongCd }));
          setZip(false);
        }}
      />
    </Dialog>
  );
}

function nowLocal(): string {
  const d = new Date();
  d.setMinutes(d.getMinutes() - d.getTimezoneOffset());
  return d.toISOString().slice(0, 16);
}

/** 고객 철회 반품 확인 (설계 화면 머리 1차 반품 확인, 출고 권한·창고 범위, OC-371 A, PYC-219 B, IC-544 A, IM-390 A) */
export function ReturnDialog({ orderNo, item, onClose }: { orderNo: string; item: Row; onClose: () => void }) {
  const saved = useSaved(orderNo);
  const remain = Number(item.ORDER_QTY) - Number(item.CANCELED_QTY ?? 0) - Number(item.RETURNED_QTY ?? 0);
  const [qty, setQty] = useState(String(remain));
  const [normal, setNormal] = useState(String(remain));
  const [channel, setChannel] = useState("PHONE");
  const [receivedAt, setReceivedAt] = useState(nowLocal());
  const [arrivedDt, setArrivedDt] = useState(nowLocal().slice(0, 10));
  const [memo, setMemo] = useState("");
  const [result, setResult] = useState<ReturnResult | null>(null);
  const q = Number(qty), n = Number(normal);
  const m = useMutation({
    mutationFn: () => confirmReturn(Number(item.ORDER_ITEM_ID), { qty: q, normalQty: n, defectiveQty: q - n, receiptChannelCd: channel, receivedAt: `${receivedAt}:00`, arrivedDt, memo, rowVersion: Number(item.ROW_VERSION_NO) }),
    onSuccess: (r) => {
      setResult(r);
      saved.reload();
    },
    onError: (e) => isApiError(e) && e.code === "ROW_VERSION_CONFLICT" && saved.reload(),
  });
  const ok = Number.isInteger(q) && q >= 1 && q <= remain && Number.isInteger(n) && n >= 0 && n <= q && arrivedDt !== "" && receivedAt !== "";
  if (result)
    return (
      <Dialog title="반품 확인 완료" open onClose={onClose} actions={<button type="button" className={styles.ok} onClick={onClose}>닫기</button>}>
        <p className={styles.lead}>
          {result.seq}회차 반품 {result.returnedQty}개를 확인했습니다. 환불 {won(result.refundAmt ?? 0)}
          {result.waivedDeliveryFeeDeductedAmt > 0 && ` (면제 배송비 ${won(result.waivedDeliveryFeeDeductedAmt)} 차감)`}을 요청했습니다.
        </p>
      </Dialog>
    );
  return (
    <Dialog title="고객 철회 반품 확인" open onClose={onClose} actions={<Actions busy={m.isPending} ok={ok} okText="반품 확인" onCancel={onClose} />}>
      <form id="order-dialog-form" className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={form.small}>
          {String(item.STYLE_NM)} {String(item.COLOR_DISPLAY_NM)}/{String(item.SIZE_NM)} · 남은 수량 {remain}개. 같은 트랜잭션에서 주문 상품 반품, 재고 입고, 환불 요청(기산일 = 창고 도착 일자)을 만듭니다.
        </p>
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
        <div className={styles.pair}>
          <label className={form.field}>
            <span>반품 수량</span>
            <input type="number" min={1} max={remain} className={form.control} value={qty} onChange={(e) => setQty(e.target.value)} />
          </label>
          <label className={form.field}>
            <span>그중 정상 (나머지 불량)</span>
            <input type="number" min={0} max={q || 0} className={form.control} value={normal} onChange={(e) => setNormal(e.target.value)} />
          </label>
        </div>
        <div className={styles.pair}>
          <Select label="접수 경로" value={channel} onChange={setChannel} list={REQUEST_CHANNEL.filter(([c]) => c === "PHONE" || c === "EMAIL")} />
          <label className={form.field}>
            <span>접수 일시</span>
            <input type="datetime-local" className={form.control} value={receivedAt} onChange={(e) => setReceivedAt(e.target.value)} />
          </label>
        </div>
        <label className={form.field}>
          <span>창고 도착 일자 (환불 기산일)</span>
          <input type="date" className={form.control} value={arrivedDt} onChange={(e) => setArrivedDt(e.target.value)} />
        </label>
        <Memo value={memo} onChange={setMemo} />
      </form>
    </Dialog>
  );
}

/** 계약 서면 다시 보내기 (설계 상세 ①, 알림 권한, IM-234 A, 3번까지) */
export function ResendDialog({ orderNo, onClose }: { orderNo: string; onClose: () => void }) {
  const qc = useQueryClient();
  const m = useMutation({
    mutationFn: () => resendContract(orderNo),
    onSuccess: () => qc.invalidateQueries({ queryKey: ["orderNotifications", orderNo] }),
  });
  return (
    <Dialog
      title="계약 서면 다시 보내기"
      open
      onClose={onClose}
      actions={
        m.isSuccess ? (
          <button type="button" className={styles.ok} onClick={onClose}>
            닫기
          </button>
        ) : (
          <Actions busy={m.isPending} ok okText="보내기" onCancel={onClose} />
        )
      }
    >
      <form id="order-dialog-form" className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        {m.isSuccess ? (
          <p className={styles.lead}>발송을 요청했습니다. 결과는 아래 알림 발송 이력에서 확인하세요.</p>
        ) : (
          <p className={form.small}>고객에게 계약 내용 서면(알림톡 → LMS)을 다시 보냅니다. 한 주문에 3번까지 보낼 수 있습니다.</p>
        )}
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}
