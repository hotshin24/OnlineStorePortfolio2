import { useState } from "react";
import { Link, useParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { InfoList } from "../../components/ui/InfoList";
import { Loading } from "../../components/ui/Loading";
import { SectionCard } from "../../components/ui/SectionCard";
import { COMPANY_SIZE, COUNTRY, INCOTERMS, label, PAYMENT_TERM, PRODUCTION_METHOD, PURCHASE_ORDER_STATUS, SUPPLIER_TRADE_STATUS, TRADE_CURRENCY } from "../../config/codes";
import { isApiError } from "../../lib/api";
import { errorText } from "../../lib/errors";
import { date, dateTime, money, num, phone, won } from "../../lib/format";
import { can, useMe } from "../../lib/session";
import { fetchSupplier, invoiceDayText, roleText } from "../../lib/suppliers";
import { ContactViewDialog, EditContactsDialog, EditTermsDialog, TradeStatusDialog } from "./SupplierDialogs";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 협력사 상세 (4차, 30번, 태그 트리 관리자화면/06 4-3). 연락처는 가린 값이고 원문은 가림 해제 권한으로만.
export function SupplierDetailPage() {
  const { vendorId = "" } = useParams();
  const { data: me } = useMe();
  const { data: s, error, isLoading, refetch } = useQuery({ queryKey: ["supplier", vendorId], queryFn: () => fetchSupplier(vendorId) });
  const [open, setOpen] = useState<"status" | "terms" | "contacts" | "view" | null>(null);
  const [notice, setNotice] = useState("");
  const back = <Link className={styles.back} to="/suppliers">협력사 목록</Link>;
  if (isLoading) return <Loading />;
  if (!s)
    return (
      <>
        {back}
        <p className={form.alert} role="alert">{isApiError(error) && error.status === 404 ? "협력사가 없습니다." : errorText(error)}</p>
        <button type="button" className={styles.tool} onClick={() => void refetch()}>다시 시도</button>
      </>
    );
  const ended = s.tradeStatusCd === "TERMINATED";
  const writable = can(me, "SCM_SUPPLIER", "WRITE") && !ended;
  const showOrders = can(me, "SCM_PURCHASE_ORDER");
  const tool = (k: NonNullable<typeof open>, text: string) => <button type="button" className={styles.toolSmall} onClick={() => { setNotice(""); setOpen(k); }}>{text}</button>;
  const done = (text: string) => { setOpen(null); setNotice(text); };
  const dialog = { s, onClose: () => setOpen(null), onDone: done };
  const days = (n?: number | null) => (typeof n !== "number" ? "-" : `${num(n)}일`);
  const pieces = (n?: number | null) => (typeof n !== "number" ? "-" : `${num(n)}장`);
  return (
    <>
      {back}
      <h1 className={styles.title}>{s.vendorNm} <span className={table.badge}>{label(SUPPLIER_TRADE_STATUS, s.tradeStatusCd)}</span></h1>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {error && <p className={form.alert} role="alert">{errorText(error)} 아래는 앞서 읽은 내용입니다.</p>}
      {s.tradeStatusCd === "NEW_ORDER_HOLD" && <p className={form.notice}>신규 발주 보류 중입니다. 진행 중인 발주는 그대로 갑니다.</p>}
      <div className={styles.grid}>
        <SectionCard title="거래 상태" tools={writable && s.nextTradeStatuses.length > 0 && tool("status", "상태 바꾸기")}>
          <InfoList rows={[
            ["업체 코드", s.vendorCd], ["상태", label(SUPPLIER_TRADE_STATUS, s.tradeStatusCd)], ["바뀐 일시", dateTime(s.tradeStatusChangedAt)], ["거래 종료일", date(s.tradeEndDt)],
            ["사업자등록번호", s.businessRegistrationNo ?? "-"], ["계약 기간", `${date(s.contractStartDt)} ~ ${date(s.contractEndDt)}`], ["회사 담당자", s.responsibleAdminNm ?? "-"],
          ]} />
        </SectionCard>
        <SectionCard title="하는 일과 조건" tools={writable && tool("terms", "고치기")}>
          <InfoList rows={[
            ["하는 일", roleText(s)], ["기본 생산 방식", label(PRODUCTION_METHOD, s.defaultProductionMethodCd)], ["생산 국가", label(COUNTRY, s.productionCountryCd)], ["거래 통화와 인도 조건", `${label(TRADE_CURRENCY, s.tradeCurrencyCd ?? "KRW")}, ${label(INCOTERMS, s.incotermsCd ?? "DOMESTIC")}`],
            ["결제 조건", `${label(PAYMENT_TERM, s.paymentTermCd)} ${s.paymentDayCnt}일`], ["세금계산서 발행일", invoiceDayText(s.taxInvoiceAgreedDayNo)], ["약정 납기", days(s.agreedLeadDayCnt)],
            ["최소 수량", `컬러당 ${pieces(s.defaultMoqPerColorQty)}, 발주당 ${pieces(s.defaultMoqPerOrderQty)}`],
          ]} />
        </SectionCard>
        <SectionCard title="기업 규모와 평가" tools={writable && tool("terms", "고치기")}>
          <InfoList rows={[
            ["규모", label(COMPANY_SIZE, s.companySizeCd)],
            ["확인한 날", <>{date(s.companySizeConfirmedDt)} {s.companySizeRecheck && <span className={table.badgeStrong}>다시 확인 필요</span>}</>],
            ["직전 연도 매출액", won(s.priorYearRevenueAmt)], ["대표자", s.representativeNm ?? "-"], ["평가 등급", s.evaluationGradeCd ? `${s.evaluationGradeCd} (${date(s.evaluatedDt)})` : "평가 전"],
          ]} />
        </SectionCard>
        <SectionCard title="담당자 연락처" tools={<>{can(me, "SCM_SUPPLIER", "PII_UNMASK") && s.contacts.length > 0 && tool("view", "연락처 보기")}{writable && tool("contacts", "새로 적기")}</>}>
          {s.contacts.length === 0 ? <p>저장된 담당자가 없습니다.</p> : s.contacts.map((c, i) => (
            <InfoList key={i} rows={[["이름", c.name], ["맡은 일", c.role ?? "-"], ["전화", phone(c.phone)], ["이메일", c.email ?? "-"]]} />
          ))}
        </SectionCard>
      </div>
      <SectionCard title={`발주 (최근 ${s.orders.length}건, 진행 중 ${num(s.openOrderCnt)}건)`} tools={showOrders && <Link className={form.textLink} to={`/purchase-orders?supplierId=${s.externalVendorId}&status=ALL`}>이 협력사의 발주 모두</Link>}>
        <div className={table.wrap} tabIndex={0} role="region" aria-label="이 협력사의 발주">
          <table className={table.table}>
            <thead><tr><th scope="col">발주 번호</th><th scope="col">상품</th><th scope="col">납기</th><th scope="col" className={table.num}>예정 금액</th><th scope="col">상태</th></tr></thead>
            <tbody>
              {s.orders.length === 0 && <tr><td colSpan={5} className={table.empty}>발주가 없습니다.</td></tr>}
              {s.orders.map((o) => (
                <tr key={o.purchaseOrderNo}>
                  <td className={table.nowrap}>{showOrders ? <Link to={`/purchase-orders/${o.purchaseOrderNo}`}>{o.purchaseOrderNo}</Link> : o.purchaseOrderNo}</td>
                  <td>{o.styleNm ?? "-"} <span className={styles.muted}>{o.styleNo}</span></td>
                  <td className={table.nowrap}>{date(o.dueDt)}</td>
                  <td className={table.num}>{money(o.plannedTotalAmt, o.currencyCd)}</td>
                  <td className={table.nowrap}><span className={table.badge}>{label(PURCHASE_ORDER_STATUS, o.purchaseOrderStatusCd)}</span></td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </SectionCard>
      <SectionCard title="상태 이력">
        <div className={table.wrap} tabIndex={0} role="region" aria-label="거래 상태 이력">
          <table className={table.table}>
            <thead><tr><th scope="col">일시</th><th scope="col">바뀐 상태</th><th scope="col">까닭</th><th scope="col">처리한 사람</th></tr></thead>
            <tbody>
              {s.statusHistory.map((h, i) => (
                <tr key={i}>
                  <td className={table.nowrap}>{dateTime(h.changedAt)}</td>
                  <td className={table.nowrap}>{h.beforeStatusCd ? `${label(SUPPLIER_TRADE_STATUS, h.beforeStatusCd)} → ` : ""}{label(SUPPLIER_TRADE_STATUS, h.afterStatusCd)}</td>
                  <td>{h.reasonCn ?? "-"}</td>
                  <td className={table.nowrap}>{h.changedByNm ?? "-"}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </SectionCard>
      {open === "status" && <TradeStatusDialog {...dialog} />}
      {open === "terms" && <EditTermsDialog {...dialog} />}
      {open === "contacts" && <EditContactsDialog {...dialog} />}
      {open === "view" && <ContactViewDialog s={s} onClose={() => setOpen(null)} />}
    </>
  );
}
