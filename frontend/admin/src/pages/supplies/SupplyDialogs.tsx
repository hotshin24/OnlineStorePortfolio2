import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { MemoField, SelectField } from "../../components/ui/DialogParts";
import { FormDialog } from "../../components/ui/FormDialog";
import { BOX_SIZE, STOCKTAKE_REASON, SUPPLY_ITEM_STOP, SUPPLY_LEDGER_REASON, SUPPLY_TYPE, SUPPLY_UNIT, WAREHOUSE, label } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { date, daysAgo, num } from "../../lib/format";
import { fetchVendors } from "../../lib/opsSettings";
import { can, useMe } from "../../lib/session";
import { fetchStockOptions } from "../../lib/stocks";
import {
  correctSupplyLedger, countSupply, createSupplyItem, editSupplyItem, fetchSupplyItems, openSupplyStock, saveSupplySettings, startSupplyItem, stopSupplyItem, useSupplyAction, type SupplyCount, type SupplyItem, type SupplyLedger, type SupplyStock,
} from "../../lib/supplies";
import { RequesterField } from "../stocks/RequesterField";
import form from "../../components/ui/Form.module.css";

// 운영자재 처리 창 (4차, 30번, IM-1597 A, 태그 트리 관리자화면_4차확장/03 4-7)
const INT = /^\d{1,9}$/, POS = /^[1-9]\d{0,8}$/;
const orNull = (s: string) => (s.trim() === "" ? null : Number(s));
const NumField = ({ label: name, value, onChange }: { label: string; value: string; onChange: (v: string) => void }) => (
  <label className={form.field}><span>{name}</span><input className={form.control} inputMode="numeric" maxLength={9} value={value} onChange={(e) => onChange(e.target.value)} /></label>
);
type Close = { onClose: () => void; onDone: (text: string) => void };

/** 창고에 새 품목을 놓으며 지금 있는 수량을 처음 재고로 적는다 */
export function OpenStockDialog({ taken, onClose, onDone }: Close & { taken: SupplyStock[] }) {
  const { data: me } = useMe();
  const items = useQuery({ queryKey: ["supplyItems", "", "Y", ""], queryFn: () => fetchSupplyItems("", "Y", "") });
  const [v, setV] = useState({ wh: "", item: "", qty: "", dt: daysAgo(0), reorder: "", lot: "" });
  const set = (k: keyof typeof v) => (x: string) => setV((o) => ({ ...o, [k]: x }));
  const scopes = me?.warehouseScopes ?? [];
  const already = taken.some((s) => String(s.warehouseId) === v.wh && String(s.supplyItemId) === v.item);
  const ok = !!v.wh && !!v.item && !already && INT.test(v.qty) && !!v.dt && (v.reorder === "" || INT.test(v.reorder)) && (v.lot === "" || POS.test(v.lot));
  const m = useSupplyAction(() => openSupplyStock({ warehouseId: Number(v.wh), supplyItemId: Number(v.item), openingQty: Number(v.qty), businessDt: v.dt, reorderPointQty: orNull(v.reorder), orderLotQty: orNull(v.lot), warehouseLocationId: null }), () => onDone("품목을 창고에 놓고 처음 수량을 적었습니다."));
  return (
    <FormDialog id="supply-open" title="창고에 품목 놓기" okText="저장" ok={ok} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      {items.error && <p className={form.alert} role="alert">품목을 읽지 못했습니다. {errorText(items.error)}</p>}
      <SelectField label="창고" value={v.wh} onChange={set("wh")} empty="고르세요" list={WAREHOUSE.filter(([c]) => scopes.includes(-1) || scopes.includes(Number(c)))} />
      <SelectField label="품목 (사용 중인 것만)" value={v.item} onChange={set("item")} empty="고르세요" list={(items.data ?? []).map((i) => [String(i.supplyItemId), `${i.supplyItemCd} ${i.supplyItemNm}`] as const)} />
      {already && <p className={form.alert} role="alert">이 창고에 이미 있는 품목입니다. 목록에서 여세요.</p>}
      <NumField label="지금 있는 수량" value={v.qty} onChange={set("qty")} />
      <label className={form.field}><span>센 날</span><input type="date" className={form.control} max={daysAgo(0)} value={v.dt} onChange={(e) => set("dt")(e.target.value)} /></label>
      <NumField label="이보다 적으면 사야 하는 수량 (있으면)" value={v.reorder} onChange={set("reorder")} />
      <NumField label="한 번에 사는 수량 (있으면)" value={v.lot} onChange={set("lot")} />
    </FormDialog>
  );
}

export function SettingsDialog({ s, onClose, onDone }: Close & { s: SupplyStock }) {
  const [reorder, setReorder] = useState(s.reorderPointQty == null ? "" : String(s.reorderPointQty)), [lot, setLot] = useState(s.orderLotQty == null ? "" : String(s.orderLotQty));
  const m = useSupplyAction(() => saveSupplySettings(s.supplyStockId, { rowVer: s.rowVer, reorderPointQty: orNull(reorder), orderLotQty: orNull(lot), warehouseLocationId: s.warehouseLocationId ?? null }), () => onDone("기준을 고쳤습니다."));
  return (
    <FormDialog id="supply-settings" title="구매 기준 고치기" okText="저장" ok={(reorder === "" || INT.test(reorder)) && (lot === "" || POS.test(lot))} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <NumField label="이보다 적으면 사야 하는 수량 (비우면 알리지 않음)" value={reorder} onChange={setReorder} />
      <NumField label="한 번에 사는 수량 (있으면)" value={lot} onChange={setLot} />
    </FormDialog>
  );
}

export function CountDialog({ s, onClose, onDone }: Close & { s: SupplyStock }) {
  const { data: me } = useMe();
  const opt = useQuery({ queryKey: ["stockOptions"], queryFn: fetchStockOptions, staleTime: 300_000 });
  const [seen] = useState(s.normalQty);   // 사람이 보고 센 때의 장부. 뒤에서 바뀌면 서버가 막는다
  const [qty, setQty] = useState(""), [why, setWhy] = useState(""), [note, setNote] = useState(""), [who, setWho] = useState("");
  const diff = INT.test(qty) ? Number(qty) - seen : null, limit = opt.data?.stocktakeApprovalQty, approver = can(me, "INV_STOCK", "APPROVE"), over = diff !== null && limit !== undefined && Math.abs(diff) > limit;
  const problem = diff === null || diff === 0 ? null : ["LOSS", "DAMAGE"].includes(why) && diff > 0 ? "분실과 파손은 수량이 줄 때만 고릅니다." : why === "FOUND" && diff < 0 ? "초과 발견은 수량이 늘 때만 고릅니다."
    : over && !approver ? `차이가 승인 기준 ${limit}개를 넘습니다. 재고 승인 권한이 있는 사람이 이 화면에서 나를 요청 관리자로 골라 넣어야 합니다.` : null;
  const ok = diff !== null && !problem && limit !== undefined && (diff === 0 || (!!why && !!note.trim() && (!over || !!who)));
  const m = useSupplyAction((b: SupplyCount) => countSupply(s.supplyStockId, b), (r: { diff: number }) => onDone(r.diff === 0 ? "장부와 같습니다. 센 일시를 남겼습니다." : `장부를 ${r.diff > 0 ? "+" : ""}${num(r.diff)} 고쳤습니다.`));
  return (
    <FormDialog id="supply-count" title="실사" okText={diff === 0 ? "맞음으로 저장" : who ? "승인하고 조정" : "조정"} ok={ok} busy={m.isPending} error={m.error} onClose={onClose}
      onSubmit={() => m.mutate({ seenQty: seen, countedQty: Number(qty), reasonCd: diff === 0 ? null : why, note: note.trim(), requestedByAdminUserId: diff !== 0 && who ? Number(who) : null })}>
      <p>{s.supplyItemNm}, 장부 {num(seen)}{label(SUPPLY_UNIT, s.stockUnitCd)}</p>
      {opt.error && <p className={form.alert} role="alert">승인 기준을 읽지 못해 저장할 수 없습니다. {errorText(opt.error)}</p>}
      <NumField label="센 수량" value={qty} onChange={setQty} />
      {diff !== null && <p role="status">{diff === 0 ? "장부와 같습니다." : `장부와 ${diff > 0 ? "+" : ""}${num(diff)} 다릅니다.`}</p>}
      {diff !== null && diff !== 0 && (
        <>
          <SelectField label="까닭" value={why} onChange={setWhy} empty="고르세요" list={STOCKTAKE_REASON} />
          <MemoField label="설명 (필수)" value={note} onChange={setNote} maxLength={167} />
          {approver && <RequesterField value={who} onChange={setWho} required={over} />}
        </>
      )}
      {problem && <p className={form.alert} role="alert">{problem}</p>}
    </FormDialog>
  );
}

export function CorrectDialog({ s, l, onClose, onDone }: Close & { s: SupplyStock; l: SupplyLedger }) {
  const [qty, setQty] = useState(""), [why, setWhy] = useState("");
  const was = Math.abs(l.normalDeltaQty), same = INT.test(qty) && Number(qty) === was;
  const m = useSupplyAction(() => correctSupplyLedger(s.supplyStockId, l.supplyLedgerId, Number(qty), why.trim()), () => onDone("앞의 줄을 되돌리고 바른 수량으로 다시 적었습니다."));
  return (
    <FormDialog id="supply-correct" title="원장 정정" okText="정정" ok={INT.test(qty) && !same && !!why.trim()} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <p>{date(l.businessDt)} {label(SUPPLY_LEDGER_REASON, l.supplyLedgerReasonCd)} {num(was)}{label(SUPPLY_UNIT, s.stockUnitCd)}</p>
      <NumField label="바른 수량 (잘못 만든 줄이면 0)" value={qty} onChange={setQty} />
      {same && <p className={form.alert} role="alert">바뀐 수량이 없습니다.</p>}
      <MemoField label="고치는 까닭 (필수)" value={why} onChange={setWhy} maxLength={167} />
      <p className={form.small}>앞의 줄은 지우지 않습니다. 반대 줄과 바른 줄이 오늘 날짜로 더해집니다.</p>
    </FormDialog>
  );
}

/** 품목 등록과 편집. 종류, 단위, 박스 규격은 등록한 뒤 바꾸지 않는다(서버가 받지 않음) */
export function ItemDialog({ item, onClose, onDone }: { item?: SupplyItem; onClose: () => void; onDone: (text: string, id: number) => void }) {
  const { data: me } = useMe();
  const canVendor = can(me, "SYS_EXTERNAL_VENDOR");
  const vendors = useQuery({ queryKey: ["vendors", "", "Y"], queryFn: () => fetchVendors("", "Y"), enabled: canVendor });
  const [v, setV] = useState({ nm: item?.supplyItemNm ?? "", type: item?.supplyItemTypeCd ?? "", unit: item?.stockUnitCd ?? "", size: item?.boxSizeCd ?? "", pack: item?.inboundPackQty == null ? "" : String(item.inboundPackQty), vendor: item?.defaultVendorId == null ? "" : String(item.defaultVendorId) });
  const set = (k: keyof typeof v) => (x: string) => setV((o) => ({ ...o, [k]: x, ...(k === "type" && x !== "BOX" ? { size: "" } : {}) }));
  const ok = !!v.nm.trim() && !!v.type && !!v.unit && (v.type !== "BOX" || !!v.size) && (v.pack === "" || POS.test(v.pack));
  const base = { supplyItemNm: v.nm.trim(), inboundPackQty: orNull(v.pack), defaultVendorId: orNull(v.vendor) };
  const m = useSupplyAction(() => (item ? editSupplyItem(item.supplyItemId, { rowVer: item.rowVer, ...base }) : createSupplyItem({ ...base, supplyItemTypeCd: v.type, stockUnitCd: v.unit, boxSizeCd: v.size || null })), (r: SupplyItem) => onDone(item ? "품목을 고쳤습니다." : `${r.supplyItemCd}로 등록했습니다. 사용 시작을 눌러야 창고에 놓을 수 있습니다.`, r.supplyItemId));
  return (
    <FormDialog id="supply-item" title={item ? "품목 편집" : "품목 등록"} okText="저장" ok={ok} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <label className={form.field}><span>이름</span><input className={form.control} maxLength={34} value={v.nm} onChange={(e) => set("nm")(e.target.value)} /></label>
      <SelectField label="종류" value={v.type} onChange={set("type")} empty="고르세요" list={SUPPLY_TYPE} disabled={!!item} />
      {v.type === "BOX" && <SelectField label="박스 규격" value={v.size} onChange={set("size")} empty="고르세요" list={BOX_SIZE} disabled={!!item} />}
      <SelectField label="재고를 세는 단위" value={v.unit} onChange={set("unit")} empty="고르세요" list={SUPPLY_UNIT} disabled={!!item} />
      {!item && <p className={form.small}>종류, 규격, 단위는 등록한 뒤 바꿀 수 없습니다.</p>}
      <NumField label="한 묶음에 든 수량 (있으면)" value={v.pack} onChange={set("pack")} />
      {canVendor ? <SelectField label="주로 사는 곳 (있으면)" value={v.vendor} onChange={set("vendor")} empty="없음" list={(vendors.data ?? []).map((x) => [String(x.externalVendorId), String(x.vendorNm)] as const)} />
        : <p className={form.small}>주로 사는 곳은 외부 업체를 볼 수 있는 사람만 바꿉니다. 지금: {item?.defaultVendorNm ?? "없음"}</p>}
      {vendors.error && <p className={form.alert} role="alert">업체를 읽지 못했습니다. {errorText(vendors.error)}</p>}
    </FormDialog>
  );
}

export function UseDialog({ item, onClose, onDone }: Close & { item: SupplyItem }) {
  const stop = item.useYn === "Y";
  const [why, setWhy] = useState(""), [note, setNote] = useState("");
  const m = useSupplyAction(() => (stop ? stopSupplyItem(item.supplyItemId, { rowVer: item.rowVer, reasonCd: why, reason: note.trim() || null }) : startSupplyItem(item.supplyItemId, item.rowVer)), () => onDone(stop ? "사용을 멈췄습니다." : "사용을 시작했습니다."));
  return (
    <FormDialog id="supply-use" title={stop ? "사용 중지" : "사용 시작"} okText={stop ? "사용 중지" : "사용 시작"} ok={!stop || (!!why && (why !== "OTHER" || !!note.trim()))} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <p>{item.supplyItemCd} {item.supplyItemNm}</p>
      {stop ? (
        <>
          <p className={form.small}>새로 사거나 창고에 놓지 못합니다. 남은 {num(item.totalQty)}{label(SUPPLY_UNIT, item.stockUnitCd)}의 기록은 그대로입니다.</p>
          <SelectField label="까닭" value={why} onChange={setWhy} empty="고르세요" list={SUPPLY_ITEM_STOP.filter(([c]) => c !== "PREPARING")} />
          <MemoField label={why === "OTHER" ? "자세한 까닭 (필수)" : "자세한 까닭"} value={note} onChange={setNote} maxLength={334} />
        </>
      ) : <p className={form.small}>{item.supplyItemTypeCd === "BOX" ? "박스는 규격마다 하나만 쓸 수 있습니다. 같은 규격을 쓰는 중이면 먼저 멈추세요." : "창고에 놓고 수량을 적을 수 있게 됩니다."}</p>}
    </FormDialog>
  );
}
