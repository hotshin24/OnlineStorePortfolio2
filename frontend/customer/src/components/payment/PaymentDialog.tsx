"use client";

import { useEffect, useRef, useState } from "react";
import { formatPrice } from "@/lib/format";
import type { ApiError } from "@/lib/auth";
import { confirmPayment, failPayment, getPayment, type PaymentView } from "@/lib/order";
import { currentMember, memberEpoch } from "@/components/layout/session";
import { payingPayment, setPaying } from "@/lib/paying";
import { MISMATCH } from "@/lib/paymentDiscount";
import { demoPaymentKey, LOCK_RETRY, USER_CANCEL_CODE } from "@/lib/payment";
import form from "@/components/ui/Form.module.css";
import styles from "@/components/ui/DemoDialog.module.css";

// 데모 PG 결제 창 (구현 IM-492 A, 체크아웃과 내 계정의 다시 결제가 함께 씀 IM-516 A). 실제 흐름과 같게 결제 시작 API가 만든 결제를 이 창에서 승인 또는 취소한다.
// 결제 → 승인 API(가짜 PG는 결제 키를 그대로 승인), 취소·창 닫기 → 실패 API(사용자 취소 코드). 주문은 결제 대기로 남아 다시 결제할 수 있다.
// 승인 응답을 못 받으면(연결 끊김·5xx·잠금 충돌) PG를 다시 부르지 않고 결제 상태만 조회한다 (IM-1006 A).
export type PendingPayment = { paymentNo: string; orderNo: string; amount: number; methodLabel: string };

type Props = {
  payment: PendingPayment | null;
  onClose: () => void;
  onApproved: (orderNo: string) => void;
  /** 결과를 아직 모름: 완료 쪽이 "확인 중"으로 이어서 조회한다 */
  onUnresolved: (orderNo: string, paymentNo: string) => void;
  onFailed: (message: string) => void;
  /** 할인받은 카드가 아닌 카드로 냄 (PYC-254 A). 승인됐더라도 주문이 끝난 것이 아니다 */
  onMismatch: (p: PendingPayment, view: PaymentView) => void;
};

const DECLINED = "Your payment was declined. Please try another payment method.";
const RECHECK_MS = 2000;
const RECHECKS = 3;

export function PaymentDialog({ payment, onClose, onApproved, onUnresolved, onFailed, onMismatch }: Props) {
  const ref = useRef<HTMLDialogElement>(null);
  const [step, setStep] = useState<"idle" | "paying" | "checking">("idle");
  const [notSent, setNotSent] = useState(false); // 서버가 PG를 부르기 전에 멈춤: 이 창에서 다시 누를 수 있다
  const done = useRef(false);
  const paymentKey = useRef<{ paymentNo: string; key: string } | null>(null); // 결제번호마다 결제 키 하나 (다시 눌러도 같은 키)
  const busy = step !== "idle";
  // 보내는 사이 로그아웃하거나 회원이 바뀌면 앞 회원의 결과로 화면을 옮기지 않는다. 화면은 lib/paying의 안내가 이어 받는다 (STB-118)
  const epoch = useRef(0);
  const left = () => memberEpoch() !== epoch.current;

  useEffect(() => {
    const d = ref.current;
    if (!d || !payment) return;
    // 승인 요청이 가 있는 동안 화면이 다시 그려졌다(로그인 확인): 처음 모습으로 다시 띄우지 않고 "확인 중"인 완료 쪽으로 보낸다
    if (payingPayment() === payment.paymentNo) {
      setPaying(null);
      onUnresolved(payment.orderNo, payment.paymentNo);
      return;
    }
    done.current = false;
    d.showModal();
    return () => {
      if (d.open) d.close();
    };
    // 창을 여닫는 것은 결제가 바뀔 때만이다 (onUnresolved는 그릴 때마다 새로 만들어진다)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [payment]);

  if (!payment) return null;

  function settle(view: PaymentView | null | undefined, p: PendingPayment): boolean {
    if (left()) return true;
    const status = view?.paymentStatusCd;
    if (view?.paymentFailureReasonCd === MISMATCH && (status === "APPROVED" || status === "FAILED")) onMismatch(p, view);
    else if (status === "APPROVED") onApproved(p.orderNo);
    else if (status === "FAILED" || status === "EXPIRED") onFailed(DECLINED);
    else return false;
    done.current = true;
    return true;
  }

  async function pay() {
    if (!payment || busy) return;
    const p = payment;
    if (paymentKey.current?.paymentNo !== p.paymentNo) paymentKey.current = { paymentNo: p.paymentNo, key: demoPaymentKey() };
    setNotSent(false);
    setStep("paying");
    epoch.current = memberEpoch();
    setPaying(p.orderNo, p.paymentNo, currentMember());
    try {
      const r = await confirmPayment(p.paymentNo, paymentKey.current.key, p.amount);
      if (!settle(r, p)) {
        done.current = true;
        onUnresolved(p.orderNo, p.paymentNo);
      }
      if (!left()) setPaying(null);
    } catch (e) {
      if (left()) return;
      const { status, code } = (e ?? {}) as Partial<ApiError>;
      if (status && status < 500 && code !== LOCK_RETRY) {
        done.current = true; // 서버가 PG를 부르기 전에 거절한 요청
        onFailed("We couldn't complete your payment. Please try again.");
      } else await check(p, code === LOCK_RETRY);
      if (!left()) setPaying(null);
    } finally {
      setStep("idle");
    }
  }

  /** 결과를 모를 때: 조회만 한다. 바로 한 번, 확인 중이면 2초 간격으로 3번 더 */
  async function check(p: PendingPayment, rejected: boolean) {
    setStep("checking");
    let status: string | undefined;
    for (let i = 0; i <= RECHECKS; i++) {
      if (i > 0) await new Promise((r) => setTimeout(r, RECHECK_MS));
      const view = await getPayment(p.paymentNo).catch(() => null);
      status = view?.paymentStatusCd;
      if (settle(view, p)) return;
      if (status === "READY" && rejected) break; // 요청이 되돌려진 것이 확실함
    }
    if (left()) return;
    if (status === "READY") return setNotSent(true); // PG를 부른 적이 없는 결제
    done.current = true;
    onUnresolved(p.orderNo, p.paymentNo);
  }

  async function cancel() {
    if (busy) return; // 처리·확인 중에는 닫지 않는다 (Esc 포함)
    if (!payment || done.current) return onClose();
    done.current = true;
    try {
      await failPayment(payment.paymentNo, USER_CANCEL_CODE, "Customer closed the payment window");
    } catch {
      // 실패 통지가 안 돼도 결제 만료 배치가 정리한다
    }
    onFailed("Payment canceled. You can try again.");
  }

  return (
    <dialog ref={ref} className={styles.dialog} aria-labelledby="pg-title" onCancel={(e) => (e.preventDefault(), cancel())}>
      <div className={styles.head}>
        <h2 id="pg-title">Payment</h2>
        <span className={styles.demo}>Demo PG</span>
      </div>
      <p className={styles.method}>{payment.methodLabel}</p>
      <p className={styles.text}>
        This window stands in for the payment provider. A real provider would ask for your card or wallet details. No money is
        charged in this demo.
      </p>
      <p className={styles.txn}>
        Order {payment.orderNo} · {formatPrice(payment.amount)}
      </p>
      <div role="status">{step === "checking" && <p className={form.notice}>Checking your payment… Please don&apos;t close this window.</p>}</div>
      {notSent && (
        <p className={form.alert} role="alert">
          Your payment hasn&apos;t gone through yet. You can try again.
        </p>
      )}
      <div className={styles.buttons}>
        {/* 앞 창의 단추를 두 번 누른 것의 두 번째 누름은 결제로 치지 않는다 */}
        <button type="button" className={styles.primary} onClick={(e) => e.detail > 1 || void pay()} disabled={busy}>
          {step === "checking" ? "Checking…" : step === "paying" ? "Paying…" : `Pay ${formatPrice(payment.amount)}`}
        </button>
        <button type="button" className={styles.secondary} onClick={cancel} disabled={busy}>
          Cancel
        </button>
      </div>
    </dialog>
  );
}
