import { useState } from "react";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { DialogActions, MemoField, SelectField } from "../../components/ui/DialogParts";
import { PostcodeDialog } from "../../components/ui/PostcodeDialog";
import { isApiError } from "../../lib/api";
import { errorText, seenErrorText } from "../../lib/errors";
import { reasonReady, useAccessReason } from "../../lib/accessReason";
import {
  changeAddress, holdOrder, releaseOrder, resendContract, unmaskOrder,
  type AddressInput, type OrderDetail, type Row, type Unmasked,
} from "../../lib/orders";
import { ACCESS_REASON, DELIVERY_PLACE, ENTRANCE_ACCESS_METHOD, HOLD_REASON, HOLD_RELEASE_REASON, label, REQUEST_CHANNEL, REQUESTER_TYPE } from "../../config/codes";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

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

function RequesterFields({ requester, channel, onRequester, onChannel }: { requester: string; channel: string; onRequester: (v: string) => void; onChannel: (v: string) => void }) {
  return (
    <div className={styles.pair}>
      <SelectField label="요청자" value={requester} onChange={onRequester} list={REQUESTERS} />
      <SelectField label="접수 경로" value={channel} onChange={onChannel} list={CHANNELS} />
    </div>
  );
}

function Memo({ value, onChange, required }: { value: string; onChange: (v: string) => void; required?: boolean }) {
  return <MemoField value={value} onChange={onChange} label={required ? "메모 (기타면 필수)" : "메모"} />;
}

function Actions(p: { busy: boolean; ok: boolean; okText: string; onCancel: () => void }) {
  return <DialogActions {...p} formId="order-dialog-form" />;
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
    mutationFn: () => holdOrder(orderNo, { holdReasonCd: reasonCd, memo, requesterTypeCd: requester, requestChannelCd: channel, rowVersion: Number(order.ROW_VER) }),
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
        <SelectField label="보류 사유" value={reasonCd} onChange={setReasonCd} list={HOLD_REASON} empty="고르세요" />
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
    mutationFn: () => releaseOrder(orderNo, { releaseReasonCd: reasonCd, memo, requesterTypeCd: requester, requestChannelCd: channel, rowVersion: Number(order.ROW_VER) }),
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
        <SelectField label="해제 사유" value={reasonCd} onChange={setReasonCd} list={HOLD_RELEASE_REASON.filter(([c]) => c !== "ORDER_CLOSED")} empty="고르세요" />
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
    mutationFn: () => changeAddress(orderNo, { address: a, memo, requesterTypeCd: requester, requestChannelCd: channel, requesterVerificationMethodCd: identity, rowVersion: Number(order.ROW_VER) }),
    onSuccess: (d) => {
      saved.done(d);
      onClose();
    },
    onError: (e) => isApiError(e) && e.code === "ROW_VERSION_CONFLICT" && saved.reload(),
  });
  const ok = a.recipientNm.trim() !== "" && /^[0-9-]{9,20}$/.test(a.recipientPhone) && /^[0-9]{5}$/.test(a.postalCode) && a.roadAddr !== "" && a.detailAddress.trim() !== ""
    && (a.entranceAccessMethodCd !== "PASSWORD" || a.entranceAccess.trim() !== "")
    && (a.deliveryPlaceCd !== "OTHER" || a.deliveryRequest.trim() !== "");
  return (
    <Dialog title="배송지 변경" open onClose={onClose} wide actions={<Actions busy={m.isPending} ok={ok} okText="변경" onCancel={onClose} />}>
      <form id="order-dialog-form" className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); if (ok) m.mutate(); }}>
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
          <SelectField label="배송 장소" value={a.deliveryPlaceCd} onChange={(v) => set("deliveryPlaceCd", v)} list={DELIVERY_PLACE} />
          <SelectField label="공동현관 출입" value={a.entranceAccessMethodCd} onChange={(v) => set("entranceAccessMethodCd", v)} list={ENTRANCE_ACCESS_METHOD} />
        </div>
        {(a.entranceAccessMethodCd === "PASSWORD" || a.entranceAccessMethodCd === "OTHER") && (
          <label className={form.field}>
            <span>공동현관 출입 정보</span>
            <input className={form.control} maxLength={100} value={a.entranceAccess} onChange={(e) => set("entranceAccess", e.target.value)} />
          </label>
        )}
        <label className={form.field}>
          <span>{a.deliveryPlaceCd === "OTHER" ? "배송 요청 (기타면 필수)" : "배송 요청"}</span>
          <input required={a.deliveryPlaceCd === "OTHER"} aria-describedby={a.deliveryPlaceCd === "OTHER" && !a.deliveryRequest.trim() ? "delivery-request-required" : undefined} className={form.control} maxLength={300} value={a.deliveryRequest} onChange={(e) => set("deliveryRequest", e.target.value)} />
        </label>
        {a.deliveryPlaceCd === "OTHER" && !a.deliveryRequest.trim() && <p id="delivery-request-required" className={form.alert} role="alert">배송 장소가 기타이면 배송 요청을 입력해 주세요.</p>}
        <RequesterFields requester={requester} channel={channel} onRequester={setRequester} onChannel={setChannel} />
        <SelectField label="본인 확인" value={identity} onChange={setIdentity} list={[["ORDER_INFO_MATCH", "주문 정보 대조"], ["NONE", "없음 (관리자 판단)"]]} />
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


/** 계약 서면 다시 보내기 (설계 상세 ①, 알림 권한, IM-234 A, 3번까지) */
export function ResendDialog({ orderNo, seenCnt, onClose }: { orderNo: string; seenCnt: number; onClose: () => void }) {
  const qc = useQueryClient();
  const [seen] = useState(seenCnt);   // 창을 열 때 본 재발송 수 (STB-94)
  const m = useMutation({
    mutationFn: () => resendContract(orderNo, seen),
    // 답을 받지 못했을 때도 보내졌을 수 있으므로 상세와 이력을 다시 읽는다
    onSettled: () => {
      qc.invalidateQueries({ queryKey: ["orderNotifications", orderNo] });
      qc.invalidateQueries({ queryKey: ["order", orderNo] });
    },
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
        {m.error && <p className={form.alert} role="alert">{seenErrorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}
