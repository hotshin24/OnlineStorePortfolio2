import { useState, type FormEvent } from "react";
import { Link, useLocation, useNavigate, useParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { PdfField, SelectField } from "../../components/ui/DialogParts";
import { FormDialog } from "../../components/ui/FormDialog";
import { InfoList } from "../../components/ui/InfoList";
import { LinkTabs } from "../../components/ui/LinkTabs";
import { Loading, LoadingRow } from "../../components/ui/Loading";
import { SectionCard } from "../../components/ui/SectionCard";
import { label, WAREHOUSE } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { dateTime, num } from "../../lib/format";
import { can, useMe } from "../../lib/session";
import { carryOut, fetchCarryOut, fetchCarryOuts, itemName, useReturnAction, type CarryOutView } from "../../lib/vendorReturns";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 업체 반품 반출 (4차, 30번, 태그 트리 관리자화면_4차확장/01 4-8). 물류 담당의 화면이라 금액이 없고, 서버도 이 API에 금액을 넣지 않는다.

/** 입고·검수와 반출 목록의 탭 */
export function ReceiptTabs() {
  const list = useQuery({ queryKey: ["vendorReturnCarryOuts"], queryFn: fetchCarryOuts, staleTime: 60_000 });
  return <LinkTabs label="입고·검수" tabs={[{ to: "/receipts", text: "입고·검수" }, { to: "/vendor-return-carry-outs", text: "업체 반품 반출", count: list.data?.length }]} />;
}

export function VendorReturnCarryOutListPage() {
  const notice = (useLocation().state as { notice?: string } | null)?.notice;
  const { data, error, isLoading, refetch } = useQuery({ queryKey: ["vendorReturnCarryOuts"], queryFn: fetchCarryOuts });
  return (
    <>
      <h1 className={styles.title}>입고·검수</h1>
      <ReceiptTabs />
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {error && data && <p className={form.alert} role="alert">{errorText(error)} 아래는 앞서 읽은 목록입니다.</p>}
      <div className={table.wrap} tabIndex={0} role="region" aria-label="내보낼 업체 반품">
        <table className={table.table}>
          <thead><tr><th scope="col">반품 번호</th><th scope="col">협력사</th><th scope="col">상품</th><th scope="col">SKU</th><th scope="col" className={table.num}>내보낼 수량</th><th scope="col">창고</th><th scope="col">승인 일시</th></tr></thead>
          <tbody>
            {isLoading ? <LoadingRow cols={7} /> : !data ? <tr><td colSpan={7} className={table.empty}><p role="alert">{errorText(error)}</p><button type="button" className={styles.tool} onClick={() => void refetch()}>다시 시도</button></td></tr>
              : data.length === 0 ? <tr><td colSpan={7} className={table.empty}>내보낼 물건이 없습니다.</td></tr> : data.map((r) => (
                <tr key={r.vendorReturnNo}><td className={table.nowrap}><Link to={`/vendor-return-carry-outs/${r.vendorReturnNo}`}>{r.vendorReturnNo}</Link></td><td>{r.supplierNm}</td><td>{itemName(r)}</td><td className={table.nowrap}>{r.skuNo}</td><td className={table.num}>{num(r.returnQty)}</td><td className={table.nowrap}>{label(WAREHOUSE, String(r.warehouseId))}</td><td className={table.nowrap}>{dateTime(r.approvedAt)}</td></tr>
              ))}
          </tbody>
        </table>
      </div>
    </>
  );
}

export function VendorReturnCarryOutPage() {
  const { returnNo = "" } = useParams();
  const { data, error, isLoading, refetch } = useQuery({ queryKey: ["vendorReturnCarryOut", returnNo], queryFn: () => fetchCarryOut(returnNo) });
  const back = <Link className={styles.back} to="/vendor-return-carry-outs">업체 반품 반출</Link>;
  if (isLoading) return <Loading />;
  if (!data) return <>{back}<p className={form.alert} role="alert">{errorText(error)}</p><button type="button" className={styles.tool} onClick={() => void refetch()}>다시 시도</button></>;
  return <>{back}<h1 className={styles.title}>{data.vendorReturnNo} 내보내기</h1><CarryOutForm r={data} /></>;
}

function CarryOutForm({ r }: { r: CarryOutView }) {
  const navigate = useNavigate();
  const { data: me } = useMe();
  const only = r.lots.length === 1;
  const [v, setV] = useState<Record<number, { loc: string; qty: string }>>({});
  const [file, setFile] = useState<File | null>(null);
  const [ask, setAsk] = useState(false);
  const row = (id: number) => v[id] ?? { loc: r.defectiveLocations.length === 1 ? String(r.defectiveLocations[0].warehouseLocationId) : "", qty: only ? String(r.returnQty) : "" };
  const set = (id: number, x: Partial<{ loc: string; qty: string }>) => setV((o) => ({ ...o, [id]: { ...row(id), ...x } }));
  const used = r.lots.map((l) => ({ l, ...row(l.stockLotId) })).filter((x) => x.qty.trim() !== "" && x.qty.trim() !== "0");
  const sum = used.reduce((n, x) => n + (/^\d{1,9}$/.test(x.qty.trim()) ? Number(x.qty) : 0), 0);
  const ok = !!file && used.length > 0 && used.every((x) => /^\d{1,9}$/.test(x.qty.trim()) && !!x.loc && Number(x.qty) <= x.l.defectiveQty) && sum === r.returnQty;
  const a = useReturnAction((f: File) => carryOut(r.vendorReturnNo, r.rowVer, used.map((x) => ({ stockLotId: x.l.stockLotId, fromWarehouseLocationId: Number(x.loc), qty: Number(x.qty) })), f),
    (d: { disposalNo: string }) => navigate("/vendor-return-carry-outs", { replace: true, state: { notice: `${r.vendorReturnNo}을 내보냈습니다. 처분 번호 ${d.disposalNo}` } }));
  const waiting = r.vendorReturnStatusCd === "APPROVED";
  const submit = (e: FormEvent) => { e.preventDefault(); if (ok) setAsk(true); };
  return (
    <>
      <SectionCard title="내보낼 것"><InfoList rows={[["상품", itemName(r)], ["SKU", r.skuNo], ["협력사", r.supplierNm], ["발주", r.purchaseOrderNo], ["승인받은 수량", `${num(r.returnQty)}장`]]} /></SectionCard>
      {!waiting ? <p className={form.notice} role="status">내보내기를 기다리는 반품이 아닙니다. 이미 내보냈거나 취소됐습니다.</p> : !can(me, "SCM_WAREHOUSE_WORK", "WRITE") ? <p className={form.notice}>입고 작업 권한이 없어 보기만 합니다.</p> : (
        <form onSubmit={submit} aria-label="내보내기">
          <SectionCard title="로트와 자리">
            {r.defectiveLocations.length === 0 && <p className={form.alert}>이 창고에 불량 로케이션이 없습니다. 창고·로케이션에서 먼저 등록해야 합니다.</p>}
            {r.lots.map((l) => {
              const x = row(l.stockLotId), over = /^\d+$/.test(x.qty) && Number(x.qty) > l.defectiveQty;
              return (
                <fieldset key={l.stockLotId} className={form.fieldset}>
                  <legend className={form.legend}>로트 {l.stockLotNo}{l.manufacturedYm && `, 제조 ${l.manufacturedYm.slice(0, 4)}-${l.manufacturedYm.slice(4)}`}, 불량 {num(l.defectiveQty)}장</legend>
                  <SelectField label="꺼낸 자리" value={x.loc} onChange={(loc) => set(l.stockLotId, { loc })} empty="고르세요" list={r.defectiveLocations.map((p) => [String(p.warehouseLocationId), p.locationCd] as const)} />
                  <label className={form.field}><span>내보낼 수량</span><input className={form.control} inputMode="numeric" maxLength={9} value={x.qty} onChange={(e) => set(l.stockLotId, { qty: e.target.value })} aria-invalid={over || undefined} /></label>
                  {over && <p className={form.alert} role="alert">이 로트의 불량은 {num(l.defectiveQty)}장입니다.</p>}
                </fieldset>
              );
            })}
            <p role="status">적은 수량 {num(sum)} / 승인받은 수량 {num(r.returnQty)}</p>
            {sum !== r.returnQty && <p className={form.small}>승인받은 수량과 같아야 합니다. 실물이 다르면 생산 담당에게 반품을 다시 만들어 달라고 하세요.</p>}
          </SectionCard>
          <SectionCard title="인계 확인"><PdfField label="인계 확인 PDF (필수)" onChange={setFile} /></SectionCard>
          <div className={styles.buttons}><button type="submit" className={styles.search} disabled={!ok}>내보냈습니다</button></div>
        </form>
      )}
      {ask && file && (
        <FormDialog id="carry-out" title="내보내기 확인" okText="내보냈습니다" ok busy={a.isPending} error={a.error} onClose={() => setAsk(false)} onSubmit={() => a.mutate(file)}>
          <p>{itemName(r)} {num(r.returnQty)}장</p>
          <p className={form.notice}>불량 재고 {num(r.returnQty)}장이 줄고 되돌릴 수 없습니다.</p>
        </FormDialog>
      )}
    </>
  );
}
