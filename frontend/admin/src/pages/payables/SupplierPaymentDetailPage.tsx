import { useState } from "react";
import { Link, useLocation, useParams } from "react-router";
import { useMutation, useQuery } from "@tanstack/react-query";
import { InfoList } from "../../components/ui/InfoList";
import { Loading } from "../../components/ui/Loading";
import { SectionCard } from "../../components/ui/SectionCard";
import { FOREIGN_EVIDENCE_TYPE, label, SUPPLIER_EVIDENCE_TYPE, SUPPLIER_PAYMENT_DUE_BASE, SUPPLIER_PAYMENT_STATUS, SUPPLIER_PAYMENT_TYPE } from "../../config/codes";
import { isApiError } from "../../lib/api";
import { errorText } from "../../lib/errors";
import { date, dateTime, num, won } from "../../lib/format";
import { can, useMe } from "../../lib/session";
import { currencyOf, downloadBankProof, fetchPayment, isNetting, paymentMoney, type PaymentStep } from "../../lib/supplierPayments";
import { ActionButtons } from "../purchase-orders/PurchaseOrderDetailPage";
import { accountText } from "./PayableTabs";
import { LedgerCells } from "./PurchaseLedgerPage";
import { CompleteDialog, EvidenceDialog, FailDialog, PaymentStepDialog } from "./SupplierPaymentDialogs";
import { DueBadge } from "./SupplierPaymentListPage";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 지급 상세 (4차, 30번, 태그 트리 관리자화면_4차확장/01 4-5, IM-1592 A). 단추와 막힌 까닭은 서버의 actions. 다시 보내기 단추는 없다.
type Open = PaymentStep | "evidence" | "paid" | "failed";
const STEPS = [["DRAFT", "작성"], ["SUPPLIER_CONFIRMED", "협력사 확인"], ["REQUESTED", "지급 요청"], ["APPROVED", "승인"], ["SENDING", "송금"], ["PAID", "지급 완료"]] as const;
/** 서로 지움은 보내는 돈이 없어 승인하면 닫힌다 (WC-446 A) */
const NET_STEPS = [["DRAFT", "작성"], ["SUPPLIER_CONFIRMED", "협력사 확인"], ["REQUESTED", "닫기 요청"], ["PAID", "승인하고 닫음"]] as const;
/** 결과 불명과 실패는 송금 단계에서 멈춘 것이다 */
const STAGE: Record<string, string> = { RESULT_UNKNOWN: "SENDING", FAILED: "SENDING", RECONCILED: "PAID" };

export function SupplierPaymentDetailPage() {
  const { paymentNo = "" } = useParams();
  const { data: me } = useMe();
  const from = useLocation().state as { notice?: string } | null;
  const { data: p, error, isLoading, refetch } = useQuery({ queryKey: ["supplierPayment", paymentNo], queryFn: () => fetchPayment(paymentNo) });
  const [open, setOpen] = useState<Open | null>(null);
  const [notice, setNotice] = useState(from?.notice ?? "");
  const proof = useMutation({ mutationFn: () => downloadBankProof(paymentNo) });
  const back = <Link className={styles.back} to="/supplier-payments">지급 목록</Link>;
  if (isLoading) return <Loading />;
  if (!p)
    return (
      <>
        {back}
        <p className={form.alert} role="alert">{isApiError(error) && error.status === 404 ? "지급이 없습니다." : errorText(error)}</p>
        <button type="button" className={styles.tool} onClick={() => void refetch()}>다시 시도</button>
      </>
    );
  const st = p.supplierPaymentStatusCd, net = isNetting(p), steps: readonly (readonly [string, string])[] = net ? NET_STEPS : STEPS, at = steps.findIndex(([c]) => c === (STAGE[st] ?? st));
  const show = (o: Open) => () => { setNotice(""); setOpen(o); };
  const close = { p, onClose: () => setOpen(null), onDone: (t: string) => { setOpen(null); setNotice(t); } };
  const sent = p.statusHistory.find((h) => h.afterStatusCd === "SENDING");   // 가장 최근 시작
  const started = sent ? `${sent.adminNm ?? "다른 관리자"}님이 ${dateTime(sent.changedAt)}에 송금을 시작했습니다.` : undefined;
  const unknown = st === "RESULT_UNKNOWN";
  return (
    <>
      {back}
      <h1 className={styles.title}>{p.supplierPaymentNo} <span className={table.badge}>{label(SUPPLIER_PAYMENT_STATUS, st)}</span> <DueBadge p={p} /></h1>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {error && <p className={form.alert} role="alert">{errorText(error)} 아래는 앞서 읽은 내용입니다.</p>}
      {unknown && <p className={form.alert} role="alert">나갔는지 모르는 송금입니다. 은행에서 먼저 확인하세요. 다시 보내지 마세요.</p>}
      {p.accountProofFailed && (
        <p className={form.alert} role="alert">
          <strong>승인한 계좌와 다릅니다. 지급을 멈췄습니다.</strong> 은행에서 보내지 마세요. 이 지급은 되살릴 수 없습니다. 취소하고, 계좌의 새 버전을 확인하고 승인받은 뒤 새 지급을 만드세요.{" "}
          <Link className={form.textLink} to={`/supplier-bank-accounts?supplierId=${p.supplierVendorId}`}>지급 계좌에서 다시 확인하기</Link>
        </p>
      )}
      {p.accountProofFailed === null && <p className={form.alert} role="alert">승인한 계좌와 같은지 지금은 확인할 수 없어 승인과 송금을 막았습니다. 서버 설정(비밀키)을 확인해야 하니 시스템 담당자에게 알리세요.</p>}
      {!p.accountProofFailed && p.accountSn != null && p.supplierBankAccountStatusCd !== "APPROVED" && ["REQUESTED", "APPROVED"].includes(st) && <p className={form.alert} role="alert">이 지급의 계좌가 지금은 사용 중이 아니어서 승인과 송금을 할 수 없습니다. 돌려보내 새 계좌로 다시 요청하세요.</p>}
      {p.lateInterestArisen && <p className={form.alert}>법정 기한을 넘겨 지연 이자가 생겼습니다. 이자 금액은 아직 계산하지 않습니다. 재무 승인자에게 알리세요.</p>}
      {p.correctedLedgerCnt > 0 && <p className={form.alert}>담은 대금 {num(p.correctedLedgerCnt)}건이 뒤에 정정됐습니다. 이 지급의 금액은 그대로이고 차이는 다음 지급에 담깁니다.</p>}
      <SectionCard title="진행">
        {st !== "CANCELED" && (
          <ol className={styles.steps}>
            {steps.map(([c, t], i) => <li key={c} className={i < at || (i === at && c === "PAID") ? styles.stepDone : i === at ? styles.stepOn : undefined} aria-current={i === at ? "step" : undefined}><span>{i + 1} {t}{i < at && " ✓"}</span></li>)}
          </ol>
        )}
        <div className={styles.gapTop}>
          {p.actions.edit === null && <Link className={form.textLink} to={`/supplier-payments/${p.supplierPaymentNo}/edit`}>담은 대금 고치기</Link>}
          <ActionButtons actions={p.actions} list={[
            ["confirmBySupplier", st === "DRAFT" ? "협력사 확인 적기" : "세금계산서 고치기", show("evidence")], ["request", net ? "서로 지움 닫기 요청" : "지급 요청", show("request")], ["approve", net ? "승인하고 닫기" : "승인", show("approve")], ["startTransfer", "송금 시작", show("transfer")],
            ["complete", unknown ? "은행에서 확인: 나갔음" : "나갔습니다", show("paid")], ["markUnknown", "결과를 모르겠습니다", show("transfer/unknown")],
            ["fail", st === "PAID" ? "은행이 돌려보냈습니다" : unknown ? "은행에서 확인: 나가지 않았음" : "실패했습니다", show("failed")],
            ["retry", "협력사 확인으로 되돌리기", show("retry")], ["sendBack", st === "APPROVED" ? "승인 되돌리기" : "돌려보내기", show("send-back")], ["reopen", "작성으로 되돌리기", show("reopen")], ["cancel", "지급 취소", show("cancel")],
          ]} />
        </div>
      </SectionCard>
      <SectionCard title="금액">
        <InfoList rows={[
          ["협력사", p.supplierNm], ...(net ? [] : [["수취 계좌", accountText(p)] as [string, string]]), ["종류", label(SUPPLIER_PAYMENT_TYPE, p.supplierPaymentTypeCd)],
          ...(currencyOf(p) === "KRW" ? [["공급가액", won(p.ledgerTotalKrwAmt)], ["세액", p.vatAmt == null ? "세금계산서를 적으면 정해집니다" : won(p.vatAmt)]] as [string, string][]
            : [["매입한 날의 원화 합계", won(p.ledgerTotalKrwAmt)], ["실제로 나간 원화", p.paidAt ? `${won(p.paymentKrwAmt)}${p.paidRateVal ? ` (보낸 날 환율 ${num(p.paidRateVal)})` : ""}` : "나간 뒤에 적습니다"]] as [string, string][]),
          ["보낼 돈", <b key="a">{paymentMoney(p)}</b>], ...(p.vatBasisCn ? [["세액이 10%와 다른 까닭", p.vatBasisCn] as [string, string]] : []),
          ["증빙", p.evidenceTypeCd ? `${label([...SUPPLIER_EVIDENCE_TYPE, ...FOREIGN_EVIDENCE_TYPE], p.evidenceTypeCd)} ${p.evidenceNo}, ${date(p.evidenceIssuedDt)}` : "아직 없음"],
        ]} />
      </SectionCard>
      <SectionCard title="기한">
        <InfoList rows={[
          ["약정 지급일", date(p.agreedPaymentDt)], ["하도급법", p.subcontractActAppliedYn === "Y" ? "적용" : "적용 안 됨"],
          ["세기 시작한 날", p.dueBaseTypeCd ? `${date(p.dueBaseDt)} (${label(SUPPLIER_PAYMENT_DUE_BASE, p.dueBaseTypeCd)})` : "-"], ["법정 기한", <>{date(p.legalDueDt)} <DueBadge p={p} /></>],
        ]} />
      </SectionCard>
      {sent && (
        <SectionCard title="송금" tools={(st === "PAID" || st === "RECONCILED") && <button type="button" className={styles.toolSmall} disabled={proof.isPending} onClick={() => proof.mutate()}>은행 증거 PDF 받기</button>}>
          {proof.error && <p className={form.alert} role="alert">{errorText(proof.error)}</p>}
          <InfoList rows={[["이체 번호", p.transferReferenceNo ? <TransferNo key="n" no={p.transferReferenceNo} /> : "송금을 시작한 사람만 볼 수 있습니다."], ["시작", started ?? "-"]]} />
          <p className={form.small}>은행 이체 메모에 이 번호를 적으세요. 시스템이 돈을 보내지는 않습니다.</p>
          {!!p.transferAttempt?.length && (
            <div className={table.wrap} tabIndex={0} role="region" aria-label="끝난 송금">
              <table className={table.table}>
                <thead><tr><th scope="col">이체 번호</th><th scope="col">시작</th><th scope="col">끝</th><th scope="col">결과</th><th scope="col">까닭</th><th scope="col">보낸 사람</th><th scope="col">확인한 사람</th></tr></thead>
                <tbody>
                  {p.transferAttempt.map((x) => (
                    <tr key={`${x.transferReferenceNo}-${x.result}`}>
                      <td className={table.nowrap}>{x.transferReferenceNo}</td><td className={table.nowrap}>{dateTime(x.startedAt)}</td><td className={table.nowrap}>{dateTime(x.endedAt)}</td><td className={table.nowrap}>{x.result === "PAID" ? "나감" : x.result === "RETURNED" ? "은행이 돌려보냄" : "나가지 않음"}</td><td>{x.reason ?? "-"}</td>
                      <td className={table.nowrap}>{x.startedByAdminNm ?? `관리자 ${x.startedByAdminUserId}`}</td><td className={table.nowrap}>{x.confirmedByAdminNm ?? `관리자 ${x.confirmedByAdminUserId}`}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </SectionCard>
      )}
      <SectionCard title="담은 대금">
        {p.deemedQty > 0 && <p className={form.notice}>검사 결과를 제때 알리지 않아 합격으로 간주한 {num(p.deemedQty)}장이 들어 있습니다. 실제 검수를 마친 것이 아닙니다.</p>}
        <div className={table.wrap} tabIndex={0} role="region" aria-label="담은 대금">
          <table className={table.table}>
            <thead><tr><th scope="col">발생 일시</th><th scope="col">발주 번호</th><th scope="col">상품</th><th scope="col">사건</th><th scope="col" className={table.num}>수량</th><th scope="col" className={table.num}>금액</th><th scope="col">근거</th></tr></thead>
            <tbody>
              {p.ledgers.length === 0 && <tr><td colSpan={7} className={table.empty}>담은 대금이 없습니다.</td></tr>}
              {p.ledgers.map((l) => <tr key={l.purchaseLedgerId}><LedgerCells l={l} order={can(me, "SCM_PURCHASE_ORDER")} /></tr>)}
            </tbody>
            {p.ledgers.length > 0 && <tfoot><tr><th scope="row" colSpan={5}>합계 (공급가액)</th><td className={table.num}>{won(p.ledgerTotalKrwAmt)}</td><td /></tr></tfoot>}
          </table>
        </div>
      </SectionCard>
      <SectionCard title="결재">
        <InfoList rows={[
          ["요청", p.requestedByAdminNm ? `${p.requestedByAdminNm}, ${dateTime(p.requestedAt)}` : "-"], ["승인", p.approvedByAdminNm ? `${p.approvedByAdminNm}, ${dateTime(p.approvedAt)}` : "-"],
          [net ? "닫음 (보낸 돈 없음)" : "은행에서 나간 것을 확인", p.paidByAdminNm ? `${p.paidByAdminNm}, ${dateTime(p.paidAt)}` : "-"],
        ]} />
      </SectionCard>
      <SectionCard title="이력">
        <div className={table.wrap} tabIndex={0} role="region" aria-label="지급 상태 이력">
          <table className={table.table}>
            <thead><tr><th scope="col">일시</th><th scope="col">바뀐 상태</th><th scope="col">까닭</th><th scope="col">처리한 사람</th></tr></thead>
            <tbody>
              {p.statusHistory.map((h, i) => (
                <tr key={i}>
                  <td className={table.nowrap}>{dateTime(h.changedAt)}</td><td className={table.nowrap}>{h.beforeStatusCd ? `${label(SUPPLIER_PAYMENT_STATUS, h.beforeStatusCd)} → ` : ""}{label(SUPPLIER_PAYMENT_STATUS, h.afterStatusCd)}</td>
                  <td>{h.reasonCn ?? "-"}</td><td className={table.nowrap}>{h.adminNm ?? "-"}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </SectionCard>
      {open === "evidence" && <EvidenceDialog {...close} />}
      {open === "paid" && <CompleteDialog {...close} started={started} />}
      {open === "failed" && <FailDialog {...close} started={started} />}
      {open && open !== "evidence" && open !== "paid" && open !== "failed" && <PaymentStepDialog key={open} {...close} step={open} />}
    </>
  );
}

function TransferNo({ no }: { no: string }) {
  const [copied, setCopied] = useState("");
  return (
    <span className={styles.rowTools}>
      <code>{no}</code>
      <button type="button" className={styles.toolSmall} onClick={() => void navigator.clipboard.writeText(no).then(() => setCopied("복사했습니다."), () => setCopied("복사하지 못했습니다. 번호를 직접 옮겨 적으세요."))}>복사</button>
      <span role="status">{copied}</span>
    </span>
  );
}
