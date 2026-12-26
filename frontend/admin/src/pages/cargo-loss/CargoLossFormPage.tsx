import { useState, type FormEvent } from "react";
import { Link, useNavigate, useParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { MemoField, SelectField } from "../../components/ui/DialogParts";
import { Loading } from "../../components/ui/Loading";
import { SectionCard } from "../../components/ui/SectionCard";
import { LOSS_CLAIM_TYPE, TRADE_CURRENCY } from "../../config/codes";
import { isApiError } from "../../lib/api";
import { changeClaim, COUNTERPARTY_TYPE, createClaim, fetchClaim, fetchClaimOptions, fetchShipment, findShipments, useClaimAction, type ClaimDetail, type ClaimForm } from "../../lib/cargoLoss";
import { errorText } from "../../lib/errors";
import { date, daysAgo, isAmount, money, num } from "../../lib/format";
import { can, useMe } from "../../lib/session";
import { Forbidden } from "../MenuPage";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 해외 운송 손실 청구 작성과 고침 (4차, 30번, IM-1607 A). 고칠 때 선적과 유형은 바꾸지 않는다: 잘못 골랐으면 취소하고 새로 쓴다.
const INT = /^[1-9]\d{0,8}$/;

export function CargoLossFormPage() {
  const { claimNo } = useParams();
  const { data: me } = useMe();
  const old = useQuery({ queryKey: ["cargoLossClaim", claimNo], queryFn: () => fetchClaim(claimNo!), enabled: !!claimNo });
  if (!can(me, "SCM_IMPORT_COST", "WRITE")) return <Forbidden />;
  if (!claimNo) return <Editor />;
  if (old.isLoading) return <Loading />;
  if (!old.data) return <p className={form.alert} role="alert">{errorText(old.error)}</p>;
  if (old.data.actions.change !== true) return <><Link className={styles.back} to={`/cargo-loss-claims/${claimNo}`}>{claimNo}</Link><p className={form.alert} role="alert">승인을 요청한 뒤에는 고칠 수 없습니다. 요청을 거둔 뒤 고치세요.</p></>;
  return <Editor old={old.data} />;
}

function Editor({ old }: { old?: ClaimDetail }) {
  const navigate = useNavigate();
  const opt = useQuery({ queryKey: ["cargoLossOptions"], queryFn: fetchClaimOptions, staleTime: 60_000 });
  const [bl, setBl] = useState(""), [find, setFind] = useState("");
  const [shipId, setShipId] = useState<number | null>(old?.cargoShipmentId ?? null);
  const [v, setV] = useState({
    type: old?.lossClaimTypeCd ?? "", vendor: old ? String(old.counterpartyVendorId) : "", lost: old ? date(old.lossConfirmedDt) : "", cur: old?.currencyCd ?? "", due: old ? date(old.claimDueDt) : "", basis: old?.claimDueBasisCn ?? "", admin: old ? String(old.responsibleAdminUserId) : "",
  });
  const [lines, setLines] = useState<Record<number, { qty: string; amt: string }>>(() => Object.fromEntries((old?.items ?? []).map((i) => [i.cargoShipmentItemId, { qty: String(i.lostQty), amt: String(i.claimForeignAmt) }])));
  const set = (k: keyof typeof v) => (x: string) => setV((o) => ({ ...o, [k]: x, ...(k === "type" ? { vendor: "" } : {}) }));
  const found = useQuery({ queryKey: ["cargoShipments", "BL", find], queryFn: () => findShipments(find), enabled: !!find });
  const ship = useQuery({ queryKey: ["cargoShipment", shipId], queryFn: () => fetchShipment(shipId!), enabled: shipId !== null });
  const used = (ship.data?.items ?? []).filter((i) => lines[i.cargoShipmentItemId]?.qty || lines[i.cargoShipmentItemId]?.amt).map((i) => ({ i, ...lines[i.cargoShipmentItemId] }));
  const lineOk = (x: (typeof used)[number]) => INT.test(x.qty) && Number(x.qty) <= x.i.shippedQty && isAmount(x.amt, v.cur) && Number(x.amt) > 0;
  const sum = used.every(lineOk) ? used.reduce((n, x) => n + Math.round(Number(x.amt) * 100), 0) / 100 : null;
  // 서버와 같은 규칙: 손실은 배가 떠난 날부터 오늘까지에 확인한다
  const left = ship.data?.departedAt ? date(ship.data.departedAt) : "", lostBad = !!v.lost && (v.lost > daysAgo(0) || (!!left && v.lost < left));
  const dueBad = !!v.due && !!v.lost && v.due < v.lost;
  const ok = shipId !== null && Object.values(v).every((x) => x.trim()) && !dueBad && !lostBad && used.length > 0 && sum !== null;
  const save = useClaimAction((f: ClaimForm) => (old ? changeClaim(old.cargoLossClaimNo, old.rowVer, f) : createClaim(f)), (r: ClaimDetail) => navigate(`/cargo-loss-claims/${r.cargoLossClaimNo}`, { replace: true, state: { notice: old ? "내용을 고쳤습니다." : "청구를 작성했습니다. 증빙을 올리고 승인을 요청하세요." } }));
  const same = isApiError(save.error) ? (save.error.body as { cargoLossClaimNo?: string } | undefined)?.cargoLossClaimNo : undefined;
  const line = (id: number, k: "qty" | "amt", x: string) => setLines((o) => ({ ...o, [id]: { ...(o[id] ?? { qty: "", amt: "" }), [k]: x } }));
  const submit = (e: FormEvent) => {
    e.preventDefault();
    if (!ok || save.isPending) return;
    save.mutate({
      cargoShipmentId: shipId, lossClaimTypeCd: v.type, counterpartyVendorId: Number(v.vendor), lossConfirmedDt: v.lost, currencyCd: v.cur, claimDueDt: v.due, claimDueBasis: v.basis.trim(), responsibleAdminUserId: Number(v.admin),
      items: used.map((x) => ({ cargoShipmentItemId: x.i.cargoShipmentItemId, lostQty: Number(x.qty), claimForeignAmt: Number(x.amt) })),
    });
  };
  const vendors = (opt.data?.counterparties ?? []).filter((c) => c.vendorTypeCd === COUNTERPARTY_TYPE[v.type]).map((c) => [String(c.externalVendorId), c.vendorNm] as const);
  return (
    <>
      <Link className={styles.back} to={old ? `/cargo-loss-claims/${old.cargoLossClaimNo}` : "/cargo-loss-claims"}>{old ? old.cargoLossClaimNo : "운송 손실 청구 목록"}</Link>
      <h1 className={styles.title}>{old ? `${old.cargoLossClaimNo} 고치기` : "운송 손실 청구 작성"}</h1>
      <SectionCard title="어느 배">
        {old ? <p>{old.billOfLadingNo} <span className={styles.muted}>선적과 유형은 바꿀 수 없습니다. 잘못 골랐으면 취소하고 새로 작성하세요.</span></p> : (
          <>
            <form className={styles.dialogForm} aria-label="선적 찾기" onSubmit={(e) => { e.preventDefault(); if (bl.trim() === find) void found.refetch(); else setFind(bl.trim()); }}>
              <label className={form.field}><span>B/L 번호 (앞부분만 적어도 됩니다)</span><input className={form.control} maxLength={30} value={bl} onChange={(e) => setBl(e.target.value)} /></label>
              <button type="submit" className={styles.tool} disabled={!bl.trim() || found.isFetching}>{found.isFetching ? "찾는 중…" : "찾기"}</button>
            </form>
            {found.error && <p className={form.alert} role="alert">{errorText(found.error)}</p>}
            {found.data && found.data.items.length === 0 && <p role="status">그 번호로 시작하는 선적이 없습니다.</p>}
            {!!found.data?.items.length && (
              <fieldset className={form.fieldset}>
                <legend className={form.legend}>찾은 선적</legend>
                {found.data.items.map((s) => <label key={s.cargoShipmentId} className={form.check}><input type="radio" name="shipment" checked={shipId === s.cargoShipmentId} onChange={() => { setShipId(s.cargoShipmentId); setLines({}); }} />{s.billOfLadingNo}</label>)}
              </fieldset>
            )}
          </>
        )}
      </SectionCard>
      <form onSubmit={submit} aria-label="운송 손실 청구">
        <SectionCard title="누구에게 무엇을">
          <div className={styles.dialogForm}>
            {opt.error && <p className={form.alert} role="alert">고를 목록을 읽지 못했습니다. {errorText(opt.error)}</p>}
            <SelectField label="유형" value={v.type} onChange={set("type")} list={LOSS_CLAIM_TYPE} empty="고르세요" disabled={!!old} />
            <SelectField label="청구할 상대" value={v.vendor} onChange={set("vendor")} list={vendors} empty={v.type ? "고르세요" : "유형을 먼저 고르세요"} disabled={!v.type} />
            {v.type && opt.data && vendors.length === 0 && <p className={form.alert}>이 유형의 업체가 등록되어 있지 않습니다. 외부 업체에서 먼저 등록하세요.</p>}
            <label className={form.field}><span>손실을 확인한 날</span><input type="date" className={form.control} min={left || undefined} max={daysAgo(0)} value={v.lost} onChange={(e) => set("lost")(e.target.value)} aria-invalid={lostBad || undefined} /></label>
            {lostBad && <p className={form.alert} role="alert">손실을 확인한 날은 {left ? `배가 떠난 날(${left})부터 오늘까지여야 합니다.` : "오늘까지여야 합니다."}</p>}
            <label className={form.field}><span>청구 기한</span><input type="date" className={form.control} min={v.lost || undefined} value={v.due} onChange={(e) => set("due")(e.target.value)} aria-invalid={dueBad || undefined} /></label>
            {dueBad && <p className={form.alert} role="alert">청구 기한은 손실을 확인한 날부터여야 합니다.</p>}
            <MemoField label="기한의 근거 (필수, 약관 조항이나 계약)" value={v.basis} onChange={set("basis")} maxLength={167} />
            <p className={form.small}>기한은 계약과 법에 따라 달라 화면이 계산하지 않습니다. 서류에서 확인해 적으세요.</p>
            <SelectField label="담당" value={v.admin} onChange={set("admin")} list={(opt.data?.admins ?? []).map((a) => [String(a.adminUserId), a.adminNm] as const)} empty="고르세요" />
            <SelectField label="통화" value={v.cur} onChange={set("cur")} list={TRADE_CURRENCY} empty="고르세요" />
          </div>
        </SectionCard>
        <SectionCard title="잃은 상품">
          {shipId === null ? <p>배를 먼저 고르세요.</p> : ship.isLoading ? <Loading /> : ship.error ? <p className={form.alert} role="alert">{errorText(ship.error)}</p> : (
            <>
              <div className={table.wrap} tabIndex={0} role="region" aria-label="배에 실은 상품">
                <table className={table.table}>
                  <thead><tr><th scope="col">상품</th><th scope="col">SKU</th><th scope="col" className={table.num}>실은 수량</th><th scope="col">잃은 수량</th><th scope="col">청구할 금액{v.cur && ` (${v.cur})`}</th></tr></thead>
                  <tbody>{ship.data?.items.map((i) => {
                    const x = lines[i.cargoShipmentItemId] ?? { qty: "", amt: "" }, name = `${i.styleNm} ${i.colorNm} / ${i.sizeCd}`, many = INT.test(x.qty) && Number(x.qty) > i.shippedQty;
                    return (
                      <tr key={i.cargoShipmentItemId}>
                        <th scope="row">{name}</th><td className={table.nowrap}>{i.skuNo}</td><td className={table.num}>{num(i.shippedQty)}</td>
                        <td><input className={form.control} inputMode="numeric" maxLength={9} aria-label={`${name} 잃은 수량`} aria-invalid={many || undefined} value={x.qty} onChange={(e) => line(i.cargoShipmentItemId, "qty", e.target.value)} />{many && <p className={form.small} role="alert">실은 {num(i.shippedQty)}개까지입니다.</p>}</td>
                        <td><input className={form.control} inputMode="decimal" maxLength={15} aria-label={`${name} 청구할 금액`} value={x.amt} onChange={(e) => line(i.cargoShipmentItemId, "amt", e.target.value)} /></td>
                      </tr>
                    );
                  })}</tbody>
                </table>
              </div>
              <p role="status">청구액 합계 {used.length === 0 ? "-" : sum === null ? "수량과 금액을 모두 바르게 적으면 나옵니다." : money(sum, v.cur)}</p>
              <p className={form.small}>잃은 상품만 적고 나머지는 비워 두세요.</p>
            </>
          )}
        </SectionCard>
        {save.error ? <p className={form.alert} role="alert">{errorText(save.error)}{same && <> <Link className={form.textLink} to={`/cargo-loss-claims/${same}`}>{same} 보기</Link></>}</p> : null}
        <div className={styles.buttons}><button type="submit" className={styles.search} disabled={!ok || save.isPending}>{save.isPending ? "저장 중…" : "저장"}</button></div>
      </form>
    </>
  );
}
