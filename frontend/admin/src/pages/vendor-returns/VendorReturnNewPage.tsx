import { useState, type FormEvent } from "react";
import { Link, useNavigate, useSearchParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { DateTimeField, MemoField, SelectField } from "../../components/ui/DialogParts";
import { InfoList } from "../../components/ui/InfoList";
import { Loading } from "../../components/ui/Loading";
import { SectionCard } from "../../components/ui/SectionCard";
import { VENDOR_RETURN_FAULT, VENDOR_RETURN_TYPE } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { dateTime, daysAgo, isAmount, money, num } from "../../lib/format";
import { can, useMe } from "../../lib/session";
import { agreeReturn, createVendorReturn, fetchReturnable, itemName, useReturnAction, type ReturnForm } from "../../lib/vendorReturns";
import { Forbidden } from "../MenuPage";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

// 업체 반품 작성 (4차, 30번, 태그 트리 관리자화면_4차확장/01 4-6). 저장해도 재고와 대금은 그대로다.
const INT = /^[1-9]\d{0,8}$/, WON = /^[1-9]\d{0,13}$/;

export function VendorReturnNewPage() {
  const navigate = useNavigate();
  const { data: me } = useMe();
  const [q, setQ] = useSearchParams();
  const orderNo = q.get("orderNo") ?? "";
  const [no, setNo] = useState(orderNo);
  const [picked, setPicked] = useState("");
  const [v, setV] = useState({ type: "", fault: "", qty: "", amt: "", due: "", why: "", agreedAt: "" });
  const set = (k: keyof typeof v) => (x: string) => setV((o) => ({ ...o, [k]: x }));
  const found = useQuery({ queryKey: ["vendorReturns", "returnable", orderNo], queryFn: () => fetchReturnable(orderNo), enabled: !!orderNo });
  const list = found.data ?? [];
  const d = list.find((x) => String(x.deliveryReceiptId) === picked);
  const goods = v.type !== "DEDUCT_ONLY", deduct = v.type === "RETURN_DEDUCT" || v.type === "DEDUCT_ONLY", replace = v.type === "RETURN_REPLACE";
  const tooMany = goods && !!d && INT.test(v.qty) && Number(v.qty) > d.returnableQty, tooMuch = deduct && !!d && isAmount(v.amt, d.currencyCd) && Number(v.amt) > d.deductibleAmt;
  const ok = !!d && !!v.type && !!v.fault && !!v.why.trim() && (!goods || INT.test(v.qty)) && !tooMany && (!deduct || (isAmount(v.amt, d.currencyCd) && Number(v.amt) > 0)) && !tooMuch && (!replace || !!v.due);
  /** 저장이 된 뒤에 합의가 막히면 반품은 이미 있으므로 상세로 보내고 까닭을 그곳에 보인다 */
  const save = useReturnAction(async (b: ReturnForm) => {
    const r = await createVendorReturn(b);
    if (!v.agreedAt) return { no: r.vendorReturnNo, notice: "업체 반품을 작성했습니다." };
    try {
      await agreeReturn(r.vendorReturnNo, r.rowVer, `${v.agreedAt}:00`);
      return { no: r.vendorReturnNo, notice: "업체 반품을 작성하고 합의 일시를 적었습니다." };
    } catch (e) {
      return { no: r.vendorReturnNo, failed: `반품은 저장했지만 합의 일시를 적지 못했습니다. ${errorText(e)}` };
    }
  }, (r: { no: string; notice?: string; failed?: string }) => navigate(`/vendor-returns/${r.no}`, { replace: true, state: r }));
  if (!can(me, "SCM_PURCHASE_ORDER", "WRITE")) return <Forbidden />;
  const submit = (e: FormEvent) => {
    e.preventDefault();
    if (ok && !save.isPending) save.mutate({ deliveryReceiptId: d.deliveryReceiptId, vendorReturnTypeCd: v.type, faultCd: v.fault, returnReasonCn: v.why.trim(), returnQty: goods ? Number(v.qty) : 0, deductionAmt: deduct ? Number(v.amt) : 0, replacementDueDt: replace ? v.due : null });
  };
  return (
    <>
      <Link className={styles.back} to="/vendor-returns">업체 반품 목록</Link>
      <h1 className={styles.title}>업체 반품 작성</h1>
      <SectionCard title="어느 물건">
        <form className={styles.dialogForm} aria-label="발주 찾기" onSubmit={(e) => { e.preventDefault(); setPicked(""); if (no.trim() === orderNo) void found.refetch(); else setQ({ orderNo: no.trim() }, { replace: true }); }}>
          <label className={form.field}><span>발주 번호</span><input className={form.control} maxLength={30} value={no} onChange={(e) => setNo(e.target.value)} /></label>
          <button type="submit" className={styles.tool} disabled={!no.trim() || found.isFetching}>{found.isFetching ? "찾는 중…" : "찾기"}</button>
        </form>
        {found.isLoading && <Loading />}
        {found.error && <p className={form.alert} role="alert">{errorText(found.error)}</p>}
        {found.data && list.length === 0 && <p role="status">검사 결과를 협력사에 알린 납품에 불합격이 없습니다. <Link to="/receipts">입고·검수로</Link></p>}
        {list.length > 0 && (
          <fieldset className={form.fieldset}>
            <legend className={form.legend}>불합격이 있는 납품</legend>
            {list.map((x) => (
              <label key={x.deliveryReceiptId} className={form.check}>
                <input type="radio" name="delivery" checked={picked === String(x.deliveryReceiptId)} onChange={() => setPicked(String(x.deliveryReceiptId))} />
                {itemName(x)}, {x.receiptNo} ({dateTime(x.receivedAt)} 받음), 불합격 {num(x.failedQty)}장
              </label>
            ))}
          </fieldset>
        )}
        {d && <InfoList rows={[["불합격", `${num(d.failedQty)}장`], ["이미 돌려보내기로 한 수량", `${num(d.returnedQty)}장`], ["돌려보낼 수 있는 수량", `${num(d.returnableQty)}장`], ["깎을 수 있는 금액", money(d.deductibleAmt, d.currencyCd)], ["발주 단가", money(d.unitPriceAmt, d.currencyCd)], ["하도급법", d.subcontractActAppliedYn === "Y" ? "적용" : "적용 안 됨"]]} />}
      </SectionCard>
      <form onSubmit={submit} aria-label="업체 반품">
        <SectionCard title="어떻게">
          <div className={styles.dialogForm}>
            <SelectField label="종류" value={v.type} onChange={set("type")} list={VENDOR_RETURN_TYPE} empty="고르세요" />
            <SelectField label="누구 책임" value={v.fault} onChange={set("fault")} list={VENDOR_RETURN_FAULT} empty="고르세요" />
            {d?.subcontractActAppliedYn === "Y" && v.fault.startsWith("COMPANY_") && <p className={form.alert}>하도급 발주에서 회사가 준 원재료 탓이면 돌려보내거나 깎을 수 없습니다 (하도급법 10조 2항).</p>}
            {v.type && goods && <label className={form.field}><span>돌려보낼 수량</span><input className={form.control} inputMode="numeric" maxLength={9} value={v.qty} onChange={(e) => set("qty")(e.target.value)} aria-invalid={tooMany || undefined} /></label>}
            {tooMany && <p className={form.alert} role="alert">돌려보낼 수 있는 수량은 {num(d?.returnableQty)}장입니다.</p>}
            {deduct && <label className={form.field}><span>깎을 금액 ({!d?.currencyCd || d.currencyCd === "KRW" ? "원, 부가세 제외" : d.currencyCd})</span><input className={form.control} inputMode="numeric" maxLength={14} value={v.amt} onChange={(e) => set("amt")(e.target.value)} aria-invalid={tooMuch || undefined} /></label>}
            {tooMuch && <p className={form.alert} role="alert">깎을 수 있는 금액은 {money(d?.deductibleAmt, d?.currencyCd)}입니다.</p>}
            {replace && <><label className={form.field}><span>다시 받을 날</span><input type="date" className={form.control} min={daysAgo(0)} value={v.due} onChange={(e) => set("due")(e.target.value)} /></label><p className={form.small}>다시 받는 물건 값은 또 치르지 않습니다. 승인하면 창고에 입고 예정이 생깁니다.</p></>}
            <MemoField label="까닭 (필수)" value={v.why} onChange={set("why")} maxLength={334} />
            <DateTimeField label="협력사와 합의한 일시 (나중에 적어도 됩니다)" value={v.agreedAt} onChange={set("agreedAt")} />
            <p className={form.small}>합의한 일시가 있어야 승인할 수 있습니다.</p>
          </div>
        </SectionCard>
        <p className={form.notice}>저장해도 재고와 대금은 그대로입니다. 승인을 받고 창고에서 내보낼 때 줄어듭니다. 반품 없이 차감은 승인할 때 깎입니다.</p>
        {save.error ? <p className={form.alert} role="alert">{errorText(save.error)}</p> : null}
        <div className={styles.buttons}><button type="submit" className={styles.search} disabled={!ok || save.isPending}>{save.isPending ? "저장 중…" : "저장"}</button></div>
      </form>
    </>
  );
}
