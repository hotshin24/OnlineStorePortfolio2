import { useState, type ReactNode } from "react";
import { Link, useLocation, useParams } from "react-router";
import { useMutation, useQuery } from "@tanstack/react-query";
import { InfoList } from "../../components/ui/InfoList";
import { Loading } from "../../components/ui/Loading";
import { SectionCard } from "../../components/ui/SectionCard";
import {
  CHANGE_REQUEST_SIDE, COUNTRY, DOCUMENT_ISSUE_METHOD, DOCUMENT_SIGN_METHOD, INCOTERMS, label, ORDER_DOCUMENT_KIND, ORDER_DOCUMENT_STATUS, ORDER_TERM_MISSING, PAYMENT_TERM, PRICE_LINKAGE, PRODUCTION_METHOD,
  PURCHASE_ORDER_CHANGE_REASON, PURCHASE_ORDER_CHANGE_STATUS, PURCHASE_ORDER_STATUS, RECEIPT_WORK_STATUS, TRADE_CURRENCY,
} from "../../config/codes";
import { isApiError } from "../../lib/api";
import { errorText } from "../../lib/errors";
import { date, dateTime, money, num, unitPrice, won } from "../../lib/format";
import { downloadOrderDocument, fetchPurchaseOrder, lineName, type Actions, type OrderChange, type OrderDocument } from "../../lib/purchaseOrders";
import { can, useMe } from "../../lib/session";
import { ProductionTracking } from "../production/ProductionTracking";
import { ChangeDiff } from "./ChangeDiff";
import { linkageText } from "./OrderTermsFields";
import { ChangeRequestDialog, ChangeStepDialog, ChangeTermsDialog, DocumentFileDialog, OrderStepDialog, SignDialog, type ChangeStep, type OrderStep } from "./PurchaseOrderDialogs";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 발주 상세 (4차, 30번, 태그 트리 관리자화면/06 4-6). 할 수 있는 일과 막힌 까닭, 수량과 금액은 모두 서버 값이다.
type Open = { k: "step"; step: OrderStep } | { k: "file"; change?: OrderChange } | { k: "sign"; doc: OrderDocument } | { k: "change"; change?: OrderChange; reason?: string } | { k: "terms"; change: OrderChange; doc: OrderDocument } | { k: "changeStep"; change: OrderChange; step: ChangeStep };

/** 서버가 준 일만 단추로 둔다. 막힌 일은 끈 단추와 까닭을 함께 보인다 */
export function ActionButtons({ actions, list }: { actions: Actions; list: [string, string, () => void][] }) {
  const shown = list.filter(([k]) => k in actions);
  const blocked = [...new Set(shown.map(([k]) => actions[k]).filter((x): x is string => !!x))];
  if (shown.length === 0) return null;
  return (
    <>
      <span className={styles.rowTools}>
        {shown.map(([k, text, act]) => <button key={k} type="button" className={styles.toolSmall} disabled={actions[k] !== null} onClick={act}>{text}</button>)}
      </span>
      {blocked.map((b) => <p key={b} className={form.small}>{b}</p>)}
    </>
  );
}

const STEPS = [["DRAFT", "작성"], ["APPROVAL_PENDING", "결재"], ["CONFIRMED", "확정과 발주서 발급"], ["PARTIALLY_RECEIVED", "입고"], ["RECEIVED", "입고 완료"]] as const;

export function PurchaseOrderDetailPage() {
  const { orderNo = "" } = useParams();
  const { data: me } = useMe();
  const from = useLocation().state as { failed?: string; notice?: string } | null;
  const { data: o, error, isLoading, refetch } = useQuery({ queryKey: ["purchaseOrder", orderNo], queryFn: () => fetchPurchaseOrder(orderNo) });
  const [open, setOpen] = useState<Open | null>(null);
  const [notice, setNotice] = useState(from?.notice ?? "");
  const [failed, setFailed] = useState(from?.failed ?? "");
  const down = useMutation({ mutationFn: (ver: number) => downloadOrderDocument(orderNo, ver) });
  const back = <Link className={styles.back} to="/purchase-orders">발주 목록</Link>;
  if (isLoading) return <Loading />;
  if (!o)
    return (
      <>
        {back}
        <p className={form.alert} role="alert">{isApiError(error) && error.status === 404 ? "발주가 없습니다." : errorText(error)}</p>
        <button type="button" className={styles.tool} onClick={() => void refetch()}>다시 시도</button>
      </>
    );
  const show = (x: Open) => { setNotice(""); setFailed(""); setOpen(x); };
  const step = (s: OrderStep) => () => show({ k: "step", step: s });
  const close = { onClose: () => setOpen(null), onDone: (t: string) => { setOpen(null); setNotice(t); } };
  const at = STEPS.findIndex(([c]) => c === o.purchaseOrderStatusCd);
  const canceled = o.purchaseOrderStatusCd === "CANCELED";
  const draft = o.documents.find((d) => d.documentStatusCd === "DRAFT" && !d.changeSn);
  const total = (k: "orderQty" | "canceledQty" | "receivedQty" | "remainingQty" | "normalQty" | "defectiveQty" | "lineAmt") => o.lines.reduce((n, l) => n + l[k], 0);
  return (
    <>
      {back}
      <h1 className={styles.title}>{o.purchaseOrderNo} <span className={table.badge}>{label(PURCHASE_ORDER_STATUS, o.purchaseOrderStatusCd)}</span>{o.overdue && <span className={table.badgeStrong}>납기 지남</span>}</h1>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {failed && <p className={form.alert} role="alert">{failed}</p>}
      {error && <p className={form.alert} role="alert">{errorText(error)} 아래는 앞서 읽은 내용입니다.</p>}
      {o.returnedReasonCn && <p className={form.alert}>돌려보낸 까닭: {o.returnedReasonCn}</p>}
      {canceled && <p className={form.notice}>{dateTime(o.canceledAt)}에 취소한 발주입니다. {o.cancelReasonCn}</p>}
      <SectionCard title="진행">
        {!canceled && (
          <ol className={styles.steps}>
            {STEPS.map(([c, t], i) => <li key={c} className={i < at || (i === at && c === "RECEIVED") ? styles.stepDone : i === at ? styles.stepOn : undefined} aria-current={i === at ? "step" : undefined}><span>{i + 1} {t}{i < at && " ✓"}</span></li>)}
          </ol>
        )}
        <div className={styles.gapTop}>
          {"edit" in o.actions && o.actions.edit === null && <Link className={form.textLink} to={`/purchase-orders/${o.purchaseOrderNo}/edit`}>발주 고치기</Link>}
          <ActionButtons actions={o.actions} list={[
            ["submit", "결재 올리기", step("submit")], ["withdraw", "결재 거두기", step("withdraw")], ["confirm", "발주 확정", step("confirm")], ["sendBack", "돌려보내기", step("send-back")], ["cancel", "발주 취소", step("cancel")],
            ["requestCancel", "발주 취소 요청", () => show({ k: "change", reason: "ORDER_CANCEL" })],
          ]} />
        </div>
      </SectionCard>
      <SectionCard title="발주 정보">
        <InfoList rows={[
          ["협력사", can(me, "SCM_SUPPLIER") ? <Link to={`/suppliers/${o.supplierVendorId}`}>{o.supplierNm}</Link> : o.supplierNm],
          ["상품", o.styleId && can(me, "PRD_STYLE") ? <Link to={`/products/styles/${o.styleId}`}>{o.styleNm} ({o.styleNo})</Link> : `${o.styleNm ?? "-"} (${o.styleNo ?? "-"})`],
          ["협력사 품번", o.supplierStyleNo ?? "-"], ["생산 방식", label(PRODUCTION_METHOD, o.productionMethodCd)], ["제조국", label(COUNTRY, o.manufacturingCountryCd)],
          ["납기", date(o.dueDt)], ["납품 창고", o.deliveryWarehouseNm], ["결제 조건", `${label(PAYMENT_TERM, o.paymentTermCd)} ${o.paymentDayCnt}일`], ["통화와 인도 조건", `${label(TRADE_CURRENCY, o.currencyCd ?? "KRW")}, ${label(INCOTERMS, o.incotermsCd ?? "DOMESTIC")}`],
          ...(o.productionPlanId != null ? [["생산 계획", <Link key="plan" to={`/production-plans/${o.productionPlanId}`}>계획 보기</Link>] as [string, ReactNode]] : []),
          ...(o.currencyCd && o.currencyCd !== "KRW" ? [["원화 예정 금액", `${won(o.plannedTotalKrwAmt)} (1 ${o.currencyCd} = ${o.planExchangeRateVal?.toLocaleString("ko-KR", { maximumFractionDigits: 4 }) ?? "-"}원, ${date(o.planRateBaseDt)} 고시${o.confirmedAt ? "" : ", 확정 전 어림값"})`] as [string, ReactNode]] : []), ["하도급법", o.subcontractActAppliedYn === "Y" ? "적용" : "적용 안 됨"],
          ["작성", `${o.writtenByAdminNm}, ${dateTime(o.createdAt)}`], ["결재", o.approvedByAdminNm ? `${o.approvedByAdminNm}, ${dateTime(o.approvedAt)}` : "-"],
        ]} />
      </SectionCard>
      <SectionCard title="수량">
        <div className={table.wrap} tabIndex={0} role="region" aria-label="발주 줄">
          <table className={table.table}>
            <thead>
              <tr>
                <th scope="col">컬러 / 사이즈</th><th scope="col">SKU</th>
                {["발주", "취소", "도착", "검수 정상", "검수 불량", "남은 수량", "단가", "줄 금액"].map((t) => <th key={t} scope="col" className={table.num}>{t}</th>)}
              </tr>
            </thead>
            <tbody>
              {o.lines.map((l) => (
                <tr key={l.purchaseOrderLineSn}>
                  <th scope="row" className={table.nowrap}>{lineName(l)}</th>
                  <td className={table.nowrap}>{l.skuNo}{l.supplierItemNo && <span className={styles.muted}> {l.supplierItemNo}</span>}</td>
                  {[l.orderQty, l.canceledQty, l.receivedQty, l.normalQty, l.defectiveQty, l.remainingQty].map((n, i) => <td key={i} className={table.num}>{num(n)}</td>)}
                  <td className={table.num}>{unitPrice(l.unitPriceAmt, o.currencyCd)}</td><td className={table.num}>{money(l.lineAmt, o.currencyCd)}</td>
                </tr>
              ))}
            </tbody>
            <tfoot>
              <tr>
                <th scope="row" colSpan={2}>합계</th>
                {(["orderQty", "canceledQty", "receivedQty", "normalQty", "defectiveQty", "remainingQty"] as const).map((k) => <td key={k} className={table.num}>{num(total(k))}</td>)}
                <td /><td className={table.num}>{money(o.plannedTotalAmt, o.currencyCd)}</td>
              </tr>
            </tfoot>
          </table>
        </div>
        {Math.round(total("lineAmt") * 100) !== Math.round(o.plannedTotalAmt * 100) && <p className={form.alert} role="alert">줄 금액의 합({money(total("lineAmt"), o.currencyCd)})이 예정 금액과 다릅니다. 개발 담당에게 알려 주세요.</p>}
        <p className={form.small}>예정 금액입니다. 협력사에 줄 돈은 검수가 끝난 물건으로 따로 정해집니다.</p>
      </SectionCard>
      <SectionCard title="발주서" tools={"edit" in o.actions && draft && <button type="button" className={styles.toolSmall} disabled={o.actions.edit !== null} onClick={() => show({ k: "file" })}>발주서 파일 올리기</button>}>
        {down.error && <p className={form.alert} role="alert">{errorText(down.error)}</p>}
        {o.documents.map((d) => <DocumentBlock key={d.documentVer} d={d} busy={down.isPending} onFile={() => down.mutate(d.documentVer)} actions={d.documentStatusCd === "DRAFT" ? {} : o.actions} onSign={() => show({ k: "sign", doc: d })} />)}
      </SectionCard>
      <SectionCard title="변경" tools={"requestChange" in o.actions && <button type="button" className={styles.toolSmall} disabled={o.actions.requestChange !== null} onClick={() => show({ k: "change" })}>변경 요청</button>}>
        {o.actions.requestChange && <p className={form.small}>{o.actions.requestChange}</p>}
        {o.changes.length === 0 ? <p>변경이 없습니다.</p> : o.changes.map((c) => {
          const doc = o.documents.find((d) => d.changeSn === c.changeSn && d.documentStatusCd === "DRAFT");
          return (
            <ChangeBlock key={c.purchaseOrderChangeId} c={c} currency={o.currencyCd}>
              <ChangeDiff c={c} lines={o.lines} currency={o.currencyCd} />
              <ActionButtons actions={c.actions} list={[
                ["edit", "변경 고치기", () => show({ k: "change", change: c })],
                ...(doc && "edit" in c.actions ? [["edit", "새 발주서 조건", () => show({ k: "terms", change: c, doc })] as [string, string, () => void]] : []),
                ["uploadFile", "새 발주서 올리기", () => show({ k: "file", change: c })], ["agree", "합의 적기", () => show({ k: "changeStep", change: c, step: "agree" })],
                ["approve", "결재하고 반영", () => show({ k: "changeStep", change: c, step: "approve" })], ["reject", "반려", () => show({ k: "changeStep", change: c, step: "reject" })],
              ]} />
            </ChangeBlock>
          );
        })}
      </SectionCard>
      <SectionCard title="입고">
        <div className={table.wrap} tabIndex={0} role="region" aria-label="이 발주의 입고">
          <table className={table.table}>
            <thead><tr><th scope="col">입고 번호</th><th scope="col">도착 일시</th><th scope="col">상태</th><th scope="col" className={table.num}>받은 수량</th><th scope="col">수령증명서</th><th scope="col">검사 결과 통지</th></tr></thead>
            <tbody>
              {o.receipts.length === 0 && <tr><td colSpan={6} className={table.empty}>입고가 없습니다.</td></tr>}
              {o.receipts.map((r) => (
                <tr key={r.receiptNo}>
                  <td className={table.nowrap}>{r.receiptNo}</td><td className={table.nowrap}>{dateTime(r.arrivedAt)}</td><td className={table.nowrap}>{label(RECEIPT_WORK_STATUS, r.workStatusCd)}</td>
                  <td className={table.num}>{num(r.receivedQty)}</td><td className={table.nowrap}>{r.receiptCertificateIssuedAt ? dateTime(r.receiptCertificateIssuedAt) : "발급 전"}</td><td className={table.nowrap}>{r.inspectionNotifiedAt ? dateTime(r.inspectionNotifiedAt) : "통지 전"}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </SectionCard>
      {can(me, "SCM_PRODUCTION_QUALITY") && !["DRAFT", "APPROVAL_PENDING", "CANCELED"].includes(o.purchaseOrderStatusCd) && <ProductionTracking orderNo={o.purchaseOrderNo} />}
      <SectionCard title="상태 이력">
        <div className={table.wrap} tabIndex={0} role="region" aria-label="발주 상태 이력">
          <table className={table.table}>
            <thead><tr><th scope="col">일시</th><th scope="col">바뀐 상태</th><th scope="col">까닭</th><th scope="col">처리한 사람</th></tr></thead>
            <tbody>
              {o.statusHistory.map((h, i) => (
                <tr key={i}>
                  <td className={table.nowrap}>{dateTime(h.changedAt)}</td>
                  <td className={table.nowrap}>{h.beforeStatusCd ? `${label(PURCHASE_ORDER_STATUS, h.beforeStatusCd)} → ` : ""}{label(PURCHASE_ORDER_STATUS, h.afterStatusCd)}</td>
                  <td>{h.reasonCn ?? "-"}</td><td className={table.nowrap}>{h.changedByNm ?? "-"}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </SectionCard>
      {open?.k === "step" && <OrderStepDialog o={o} step={open.step} {...close} />}
      {open?.k === "file" && <DocumentFileDialog o={o} change={open.change} {...close} />}
      {open?.k === "sign" && <SignDialog o={o} doc={open.doc} {...close} />}
      {open?.k === "change" && <ChangeRequestDialog o={o} change={open.change} startReason={open.reason} {...close} />}
      {open?.k === "terms" && <ChangeTermsDialog change={open.change} doc={open.doc} {...close} />}
      {open?.k === "changeStep" && <ChangeStepDialog change={{ ...open.change, currencyCd: o.currencyCd }} step={open.step} {...close} />}
    </>
  );
}

function DocumentBlock({ d, busy, onFile, actions, onSign }: { d: OrderDocument; busy: boolean; onFile: () => void; actions: Actions; onSign: () => void }) {
  return (
    <article className={styles.gapTop} aria-label={`발주서 ${d.documentVer}판`}>
      <h3>{d.documentVer}판 ({label(ORDER_DOCUMENT_KIND, d.documentKindCd)}) <span className={table.badge}>{label(ORDER_DOCUMENT_STATUS, d.documentStatusCd)}</span></h3>
      {d.documentStatusCd === "DRAFT" && d.missing.length > 0 && <p className={form.notice}>발급하려면 더 필요합니다: {d.missing.map((m) => label(ORDER_TERM_MISSING, m)).join(", ")}</p>}
      <InfoList rows={[
        ["발급", d.issuedAt ? `${dateTime(d.issuedAt)}, ${label(DOCUMENT_ISSUE_METHOD, d.issueMethodCd)}${d.issuedByAdminNm ? `, ${d.issuedByAdminNm}` : ""}` : "발급 전"], ["서명 방법", d.signMethodCd ? label(DOCUMENT_SIGN_METHOD, d.signMethodCd) : "-"],
        ["본사 서명", dateTime(d.companySignedAt)], ["협력사 서명", dateTime(d.supplierSignedAt)], ["협력사가 받은 일시", dateTime(d.supplierReceivedAt)],
        ["파일", d.hasFile ? <button type="button" className={styles.toolSmall} disabled={busy} onClick={onFile}>{d.documentVer}판 PDF 받기</button> : "없음"],
      ]} />
      <details>
        <summary>{d.documentVer}판의 조건</summary>
        <InfoList rows={[
          ["검사 방법과 시기", d.inspectionMethodCn ?? "-"], ["대금 지급 방법과 기일", d.paymentMethodCn ?? "-"],
          ["감액 조건", d.deductionCondition?.length ? d.deductionCondition.map((x) => `${x.key}: ${x.content}`).join(" / ") : "없음"],
          ["하도급 대금 연동", d.priceLinkageCd ? label(PRICE_LINKAGE, d.priceLinkageCd) : "-"], ...((d.priceLinkageReasonCn || d.priceLinkage) ? [["연동 조건 또는 사유", d.priceLinkageReasonCn ?? linkageText(d.priceLinkage)] as [string, string]] : []),
        ]} />
      </details>
      {"sign" in actions && d.documentStatusCd === "ISSUED" && <ActionButtons actions={actions} list={[["sign", `${d.documentVer}판 서명과 수신 적기`, onSign]]} />}
    </article>
  );
}

/** 변경 한 건. 상세와 변경 요청 목록이 함께 쓴다 */
export function ChangeBlock({ c, link, currency = c.currencyCd, children }: { c: OrderChange; link?: boolean; currency?: string | null; children: React.ReactNode }) {
  const delta = c.amountChangeAmt ?? 0;
  const H = link ? "h2" : "h3";   // 목록에서는 쪽 제목 바로 아래, 상세에서는 "변경" 구역 아래
  return (
    <article className={styles.gapTop} aria-label={`${c.purchaseOrderNo} 변경 ${c.changeSn}`}>
      <H>
        {link ? <><Link to={`/purchase-orders/${c.purchaseOrderNo}`}>{c.purchaseOrderNo}</Link> {c.supplierNm}, </> : null}변경 {c.changeSn}: {label(PURCHASE_ORDER_CHANGE_REASON, c.purchaseOrderChangeReasonCd)} <span className={table.badge}>{label(PURCHASE_ORDER_CHANGE_STATUS, c.changeStatusCd)}</span>
      </H>
      <InfoList rows={[
        ["상세 까닭", c.changeReasonCn], ["요청", `${label(CHANGE_REQUEST_SIDE, c.requestedBySideCd)}가 ${dateTime(c.requestReceivedAt)}에 요청, 올린 사람 ${c.requestedByAdminNm}`],
        ["협력사 합의", c.supplierAgreedAt ? dateTime(c.supplierAgreedAt) : "합의 전"], ["금액 증감", `${delta > 0 ? "+" : ""}${money(delta, currency)}`],
        ["결재와 반영", c.approvedByAdminNm ? `${c.approvedByAdminNm}, ${dateTime(c.appliedAt ?? c.approvedAt)}` : "-"], ...(c.rejectionReasonCn ? [["반려 까닭", c.rejectionReasonCn] as [string, string]] : []),
      ]} />
      {children}
    </article>
  );
}
