import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { LinkTabs } from "../../components/ui/LinkTabs";
import { FormDialog } from "../../components/ui/FormDialog";
import { SelectField } from "../../components/ui/DialogParts";
import { adminCall } from "../../lib/api";
import { errorText } from "../../lib/errors";
import { can, useMe } from "../../lib/session";
import { useSafeAction } from "../../lib/useSafeAction";
import { fetchStockOptions } from "../../lib/stocks";
import { daysAgo } from "../../lib/format";
import { WAREHOUSE } from "../../config/codes";
import { RequesterField } from "../stocks/RequesterField";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

type Item = { freebieItemId: number; freebieItemCd: string; freebieItemNm: string; displayNm: string; displayDesc: string | null; barcodeVal: string | null; freebieValueAmt: number; kcCertificationTargetCd: string; kcCertificationNo: string | null; useYn: string; rowVer: number; itemStopReasonCn: string | null };
type Stock = { freebieStockId: number; warehouseId: number; freebieItemId: number; normalQty: number; defectiveQty: number; reservedQty: number; safetyStockQty: number };
type Purchase = { inboundPlanId: number; freebieStockId: number; plannedQty: number; receivedQty: number; plannedDt: string; inboundPlanStatusCd: string; closedAt: string | null };
type Action = { kind: "item" | "start" | "stop" | "stock" | "count" | "plan" | "receive"; item?: Item; stock?: Stock; purchase?: Purchase };
const base = "/api/admin/freebie-";
const titles = { item: "사은품 품목 등록", start: "사용 시작", stop: "사용 중지", stock: "기초 재고 입력", count: "실사 조정", plan: "구매 예정 등록", receive: "입고" };
const kc = [["UNVERIFIED", "미확인"], ["TARGET", "KC 대상"], ["NOT_TARGET", "KC 비대상"]] as const;
const reason = [["LOSS", "분실"], ["DAMAGE", "파손"], ["FOUND", "초과 발견"], ["INPUT_ERROR", "입력 오류"], ["UNKNOWN", "원인 불명"]] as const;
const blocked = (i: Item) => !["TARGET", "NOT_TARGET"].includes(i.kcCertificationTargetCd) ? "KC 대상 여부가 미확인입니다. KC 재확인 API는 아직 연결되지 않았습니다." : i.kcCertificationTargetCd === "TARGET" && !i.kcCertificationNo ? "KC 대상 품목은 인증번호가 필요합니다. 품목 수정 API는 아직 연결되지 않았습니다." : "";

export function FreebiePage({ section }: { section: "items" | "stocks" | "purchases" }) {
  const { data: me } = useMe();
  const read = can(me, "INV_STOCK"), write = can(me, "INV_STOCK", "WRITE");
  const items = useQuery({ queryKey: ["freebieItems"], queryFn: () => adminCall<Item[]>(base + "items"), enabled: read });
  const stocks = useQuery({ queryKey: ["freebieStocks"], queryFn: () => adminCall<Stock[]>(base + "stocks"), enabled: read });
  const purchases = useQuery({ queryKey: ["freebiePurchases"], queryFn: () => adminCall<Purchase[]>(base + "purchases"), enabled: read && section === "purchases" });
  const [action, setAction] = useState<Action | null>(null), [notice, setNotice] = useState(""), [wh, setWh] = useState("");
  const scopes = me?.warehouseScopes ?? [], warehouses = WAREHOUSE.filter(([id]) => scopes.includes(-1) || scopes.includes(Number(id)));
  const mine = (s: Stock) => scopes.includes(-1) || scopes.includes(s.warehouseId);
  const name = (id: number) => { const i = items.data?.find(x => x.freebieItemId === id); return i ? `${i.freebieItemCd} ${i.freebieItemNm}` : `품목 #${id}`; };
  const stockName = (s: Stock) => `${name(s.freebieItemId)} / ${WAREHOUSE.find(([id]) => Number(id) === s.warehouseId)?.[1] ?? s.warehouseId}`;
  const query = section === "items" ? items : section === "stocks" ? stocks : purchases;
  const button = (a: Action, label = titles[a.kind]) => <button type="button" className={styles.toolSmall} onClick={() => { setNotice(""); setAction(a); }}>{label}</button>;
  if (!read) return <p role="alert">사은품을 조회할 권한이 없습니다.</p>;
  return <>
    <h1 className={styles.title}>사은품 {section === "items" ? "품목" : section === "stocks" ? "재고" : "구매 입고"}</h1>
    <LinkTabs label="사은품 메뉴" tabs={[{ to: "/freebie-items", text: "사은품 품목" }, { to: "/freebie-stocks", text: "사은품 재고" }, { to: "/freebie-purchases", text: "사은품 구매 입고" }]} />
    <p className={form.notice}>주문 지급은 아직 연결되지 않았습니다</p>
    <p className={form.small}>최신 500건을 표시합니다. 재고와 입고는 담당 창고 범위입니다.</p>
    {section !== "items" && <SelectField label="담당 창고" value={wh} onChange={setWh} empty="전체" list={warehouses} />}
    {notice && <p role="status" className={form.notice}>{notice}</p>}
    {write && section === "items" && button({ kind: "item" })}
    {write && section === "stocks" && button({ kind: "stock" })}
    {[items.error, section !== "items" && stocks.error, query.error].filter(Boolean).map((e, n) => <p key={n} role="alert" className={form.alert}>{errorText(e)} <button type="button" onClick={() => { void items.refetch(); void stocks.refetch(); if (section === "purchases") void purchases.refetch(); }}>다시 시도</button></p>)}
    {query.isLoading ? <p role="status">불러오는 중…</p> : query.data && <div className={table.wrap}><table className={table.table}>
      <thead><tr>{(section === "items" ? ["품목", "표시 이름·가액", "KC 확인", "사용", "처리"] : section === "stocks" ? ["품목·창고", "정상", "불량", "예약·안전", "처리"] : ["예정 번호·품목·창고", "예정일", "예정·입고 수량", "상태", "처리"]).map(x => <th scope="col" key={x}>{x}</th>)}</tr></thead>
      <tbody>
      {section === "items" && items.data?.map(i => <tr key={i.freebieItemId}><th scope="row">{name(i.freebieItemId)}</th><td>{i.displayNm} / {i.freebieValueAmt.toLocaleString()}원<br />{i.displayDesc}</td><td>{kc.find(([v]) => v === i.kcCertificationTargetCd)?.[1] ?? "미확인"}<br />{i.kcCertificationNo ?? "번호 없음"}</td><td>{i.useYn === "Y" ? "사용 중" : "중지·준비 중"}<br />{i.itemStopReasonCn}</td><td>{write && (i.useYn === "Y" ? button({ kind: "stop", item: i }) : <><button type="button" className={styles.toolSmall} disabled={!!blocked(i)} onClick={() => setAction({ kind: "start", item: i })}>사용 시작</button><p>{blocked(i)}</p></>)}</td></tr>)}
      {section === "stocks" && stocks.data?.filter(s => !wh || String(s.warehouseId) === wh).map(s => <tr key={s.freebieStockId}><th scope="row">{stockName(s)}</th><td>{s.normalQty}</td><td>{s.defectiveQty}</td><td>{s.reservedQty} / {s.safetyStockQty}</td><td>{write && mine(s) && <>{button({ kind: "count", stock: s })} {button({ kind: "plan", stock: s })}</>}</td></tr>)}
      {section === "purchases" && purchases.data?.filter(p => !wh || stocks.data?.some(s => s.freebieStockId === p.freebieStockId && String(s.warehouseId) === wh)).map(p => { const s = stocks.data?.find(s => s.freebieStockId === p.freebieStockId); return <tr key={p.inboundPlanId}><th scope="row">#{p.inboundPlanId} {s ? stockName(s) : `재고 #${p.freebieStockId}`}</th><td>{p.plannedDt}</td><td>{p.plannedQty} / {p.receivedQty}</td><td>{p.inboundPlanStatusCd}</td><td>{write && s && mine(s) && !p.closedAt && p.receivedQty < p.plannedQty && button({ kind: "receive", purchase: p })}</td></tr>; })}
      {(section === "items" ? items.data?.length === 0 : section === "stocks" ? stocks.data?.filter(s => !wh || String(s.warehouseId) === wh).length === 0 : purchases.data?.filter(p => !wh || stocks.data?.some(s => s.freebieStockId === p.freebieStockId && String(s.warehouseId) === wh)).length === 0) && <tr><td colSpan={5} className={table.empty}>조건에 맞는 사은품이 없습니다.</td></tr>}
      </tbody></table></div>}
    {action && <FreebieDialog action={action} items={items.data ?? []} stocks={stocks.data ?? []} onClose={() => setAction(null)} onDone={text => { setAction(null); setNotice(text); }} />}
  </>;
}

function FreebieDialog({ action: a, items, stocks, onClose, onDone }: { action: Action; items: Item[]; stocks: Stock[]; onClose: () => void; onDone: (text: string) => void }) {
  const { data: me } = useMe();
  const [v, setV] = useState<Record<string, string>>({ kc: "UNVERIFIED", normal: String(a.stock?.normalQty ?? 0), defective: String(a.stock?.defectiveQty ?? 0), dt: daysAgo(0) });
  const set = (key: string) => (value: string) => setV(old => ({ ...old, [key]: value }));
  const value = (key: string) => v[key] ?? "";
  const field = (key: string, label: string, maxLength = 34, type = "text") => <label className={form.field}><span>{label}</span><input className={form.control} type={type} maxLength={maxLength} value={value(key)} onChange={e => set(key)(e.target.value)} min={type === "number" ? 0 : undefined} /></label>;
  const select = (key: string, label: string, list: readonly (readonly [string, string])[]) => <SelectField label={label} value={value(key)} onChange={set(key)} list={list} empty="고르세요" />;
  const integer = (key: string, min = 0) => /^\d{1,9}$/.test(value(key)) && Number(v[key]) >= min;
  const options = useQuery({ queryKey: ["stockOptions"], queryFn: fetchStockOptions, enabled: a.kind === "count", staleTime: 300000 });
  const s = a.stock, p = a.purchase, i = a.item;
  const dn = Number(v.normal) - (s?.normalQty ?? 0), dd = Number(v.defective) - (s?.defectiveQty ?? 0);
  const changed = dn !== 0 || dd !== 0;
  const difference = Math.max(Math.max(dn, 0) + Math.max(dd, 0), Math.max(-dn, 0) + Math.max(-dd, 0));
  const over = options.data !== undefined && difference > options.data.stocktakeApprovalQty;
  const approve = can(me, "INV_STOCK", "APPROVE");
  const duplicate = stocks.some(s => String(s.warehouseId) === v.wh && String(s.freebieItemId) === v.item);
  const direction = ["LOSS", "DAMAGE"].includes(value("why")) ? dn + dd < 0 : value("why") === "FOUND" ? dn + dd > 0 : true;
  const valid = a.kind === "item" ? !!value("nm").trim() && !!value("display").trim() && /^\d{1,15}$/.test(value("amount")) && Number(v.amount) <= 999999999999999 && (v.kc !== "TARGET" || !!value("kcNo").trim())
    : a.kind === "start" ? !!i && !blocked(i)
    : a.kind === "stop" ? !!v.why && (v.why !== "OTHER" || !!value("note").trim())
    : a.kind === "stock" ? !!v.wh && !!v.item && !duplicate && integer("normal") && integer("defective") && !!v.dt
    : a.kind === "count" ? integer("normal") && integer("defective") && Number(v.normal) >= (s?.reservedQty ?? 0) && options.data !== undefined && (!changed || (!!v.why && !!value("note").trim() && direction && (!over || (approve && !!v.who))))
    : a.kind === "plan" ? integer("qty", 1) && value("dt") >= daysAgo(0)
    : integer("qty", 1) && !!p && Number(v.qty) <= p.plannedQty - p.receivedQty;
  const mutation = useSafeAction(["freebieItems", "freebieStocks", "freebiePurchases"], async () => {
    let path: string, body: unknown;
    switch (a.kind) {
      case "item": path = "items"; body = { freebieItemNm: value("nm").trim(), displayNm: value("display").trim(), displayDesc: value("desc").trim() || null, barcodeVal: value("barcode").trim() || null, imageUrl: value("image").trim() || null, freebieValueAmt: Number(v.amount), kcCertificationTargetCd: v.kc, kcCertificationNo: value("kcNo").trim() || null }; break;
      case "start": path = `items/${i!.freebieItemId}/start`; body = { rowVer: i!.rowVer }; break;
      case "stop": path = `items/${i!.freebieItemId}/stop`; body = { rowVer: i!.rowVer, reasonCd: v.why, reason: value("note").trim() || null }; break;
      case "stock": path = "stocks"; body = { warehouseId: Number(v.wh), freebieItemId: Number(v.item), normalQty: Number(v.normal), defectiveQty: Number(v.defective), businessDt: v.dt }; break;
      case "count": path = `stocks/${s!.freebieStockId}/count`; body = { seenNormalQty: s!.normalQty, seenDefectiveQty: s!.defectiveQty, normalQty: Number(v.normal), defectiveQty: Number(v.defective), reasonCd: v.why || null, note: value("note").trim(), requestedByAdminUserId: changed && over ? Number(v.who) : null }; break;
      case "plan": path = `stocks/${s!.freebieStockId}/purchases`; body = { qty: Number(v.qty), plannedDt: v.dt }; break;
      case "receive": path = `purchases/${p!.inboundPlanId}/receive`; body = { seenReceivedQty: p!.receivedQty, qty: Number(v.qty), arrivedAt: v.arrived || null, incomingWaybillNo: value("waybill").trim() || null }; break;
    }
    return adminCall<{ activePolicyIds?: number[] }>(base + path, { method: "POST", body: JSON.stringify(body) });
  }, result => onDone(a.kind === "stop" ? `사용을 중지했습니다. 진행 중인 연결 정책: ${result.activePolicyIds?.join(", ") || "없음"}. 예약·재고·행사는 자동 취소되지 않습니다. MD 자동 알림은 연결되지 않아 별도 전달이 필요합니다.` : `${titles[a.kind]} 처리가 완료되었습니다.`));
  return <FormDialog id="freebie-action" title={titles[a.kind]} okText={a.kind === "count" && over ? "승인하고 조정" : "저장"} ok={valid} busy={mutation.isPending} error={mutation.error} onClose={onClose} onSubmit={() => { if (valid) mutation.mutate(undefined); }}>
    {i && <p>{i.freebieItemCd} {i.freebieItemNm}</p>}
    {a.kind === "item" && <>{field("nm", "관리 이름")}{field("display", "표시 이름")}{field("desc", "표시 설명", 167)}{field("barcode", "바코드", 20)}{field("image", "이미지 경로", 500)}{field("amount", "가액", 20, "number")}{select("kc", "KC 대상 판단", kc)}{field("kcNo", "KC 인증번호", 30)}<p>등록 시 준비 중입니다. KC 판단을 입력하면 서버에 확인 관리자와 시각이 기록됩니다.</p></>}
    {a.kind === "start" && <p>KC 확인을 마친 품목의 사용을 시작합니다.</p>}
    {a.kind === "stop" && <>{select("why", "중지 사유", [["OPERATION_ENDED", "운영 종료"], ["REPLACED", "대체"], ["OTHER", "기타"]])}{field("note", "자세한 사유 (기타는 필수)", 334)}<p>진행 중인 연결 정책 번호는 처리 후 표시됩니다. 예약·재고·행사는 자동 취소되지 않습니다. MD 자동 알림은 미연결이며 영향 목록을 별도로 전달해야 합니다.</p></>}
    {a.kind === "stock" && <>{select("wh", "담당 창고", WAREHOUSE.filter(([id]) => me?.warehouseScopes.includes(-1) || me?.warehouseScopes.includes(Number(id))))}{select("item", "사용 중인 사은품", items.filter(i => i.useYn === "Y").map(i => [String(i.freebieItemId), `${i.freebieItemCd} ${i.freebieItemNm}`]))}{duplicate && <p role="alert">이미 등록된 창고·품목입니다.</p>}{field("dt", "업무 일자", 10, "date")}<p>선반 재고 운영 창고는 기초 입력을 할 수 없습니다.</p></>}
    {(a.kind === "stock" || a.kind === "count") && <>{field("normal", "정상 수량", 9, "number")}{field("defective", "불량 수량", 9, "number")}</>}
    {a.kind === "count" && <><p>조회 장부: 정상 {s!.normalQty}, 불량 {s!.defectiveQty}, 예약 {s!.reservedQty}. 정상 수량은 예약 수량 이상이어야 합니다.</p><p>승인 비교 수량 {difference} / 기준 {options.data?.stocktakeApprovalQty ?? "조회 중"}</p>{options.error && <p role="alert">{errorText(options.error)}</p>}{select("why", "실사 사유", reason)}{field("note", "실사 설명", 167)}{!direction && <p role="alert">조정 방향과 사유가 다릅니다.</p>}{over && <><p>기준 초과 조정은 다른 관리자가 요청하고 승인 권한자가 승인해야 합니다.</p>{approve ? <RequesterField value={value("who")} onChange={set("who")} required /> : <p role="alert">승인 권한이 있는 다른 관리자에게 요청하세요.</p>}</>}<p>장부가 변경되면 창을 닫고 최신 목록에서 다시 실사하세요.</p></>}
    {(a.kind === "plan" || a.kind === "receive") && field("qty", a.kind === "plan" ? "예정 수량" : "입고 수량", 9, "number")}
    {a.kind === "plan" && field("dt", "예정일 (오늘 이후)", 10, "date")}
    {a.kind === "receive" && <><p>예정 {p!.plannedQty} / 기존 입고 {p!.receivedQty} / 남은 수량 {p!.plannedQty - p!.receivedQty}</p>{field("arrived", "도착 일시 (비우면 지금)", 30, "datetime-local")}{field("waybill", "송장번호", 30)}<p>동일한 조회 수량으로 재입고하면 서버가 거절합니다. 충돌 시 창을 닫고 최신 목록에서 다시 여세요.</p></>}
  </FormDialog>;
}
