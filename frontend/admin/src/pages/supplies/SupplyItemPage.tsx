import { useState } from "react";
import { Link, useSearchParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { InfoList } from "../../components/ui/InfoList";
import { LoadingRow } from "../../components/ui/Loading";
import { SectionCard, SplitView } from "../../components/ui/SectionCard";
import { BOX_SIZE, label, SUPPLY_ITEM_STOP, SUPPLY_TYPE, SUPPLY_UNIT } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { dateTime, num } from "../../lib/format";
import { can, useMe } from "../../lib/session";
import { fetchSupplyItems } from "../../lib/supplies";
import { ItemDialog, UseDialog } from "./SupplyDialogs";
import form from "../../components/ui/Form.module.css";
import split from "../../components/ui/Split.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 운영자재 품목 (4차, 30번, IM-1597 A, 태그 트리 관리자화면_4차확장/03 4-7). 고른 품목은 ?id=
export function SupplyItemPage() {
  const { data: me } = useMe();
  const [q, setQ] = useSearchParams();
  const type = q.get("type") ?? "", use = q.get("use") ?? "", id = Number(q.get("id") ?? 0);
  const [open, setOpen] = useState<"create" | "edit" | "use" | null>(null);
  const [notice, setNotice] = useState("");
  const { data, error, isLoading, refetch } = useQuery({ queryKey: ["supplyItems", type, use, ""], queryFn: () => fetchSupplyItems(type, use, "") });
  const set = (k: string, v: string) => setQ((p) => { const x = new URLSearchParams(p); if (v) x.set(k, v); else x.delete(k); return x; }, { replace: true });
  const i = data?.find((x) => x.supplyItemId === id), write = can(me, "INV_STOCK", "WRITE");
  const show = (o: typeof open) => () => { setNotice(""); setOpen(o); };
  return (
    <>
      <Link className={styles.back} to="/supply-stocks">운영자재 재고</Link>
      <div className={styles.pageHead}>
        <h1 className={styles.title}>운영자재 품목</h1>
        {write && <div className={styles.buttons}><button type="button" className={styles.toolSmall} onClick={show("create")}>품목 등록</button></div>}
      </div>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {error && data && <p className={form.alert} role="alert">{errorText(error)} 아래는 앞서 읽은 목록입니다.</p>}
      <SplitView
        list={
          <>
            <div className={styles.filters}><div className={styles.filterRow}>
              <SelectField label="종류" value={type} onChange={(v) => set("type", v)} empty="전체" list={SUPPLY_TYPE} />
              <SelectField label="사용" value={use} onChange={(v) => set("use", v)} empty="전체" list={[["Y", "사용 중"], ["N", "사용 안 함"]]} />
            </div></div>
            <div className={table.wrap} tabIndex={0} role="region" aria-label="운영자재 품목 목록">
              <table className={table.table}>
                <thead><tr><th scope="col">품목</th><th scope="col">종류</th><th scope="col" className={table.num}>모든 창고 수량</th><th scope="col">사용</th></tr></thead>
                <tbody>
                  {isLoading ? <LoadingRow cols={4} /> : !data ? <tr><td colSpan={4} className={table.empty}><p role="alert">{errorText(error)}</p><button type="button" className={styles.tool} onClick={() => void refetch()}>다시 시도</button></td></tr>
                    : data.length === 0 ? <tr><td colSpan={4} className={table.empty}>조건에 맞는 품목이 없습니다.</td></tr> : data.map((x) => (
                      <tr key={x.supplyItemId} className={x.supplyItemId === id ? split.selected : undefined}>
                        <th scope="row"><button type="button" className={styles.toolSmall} aria-pressed={x.supplyItemId === id} onClick={() => set("id", String(x.supplyItemId))}>{x.supplyItemCd}</button> {x.supplyItemNm}</th>
                        <td className={table.nowrap}>{label(SUPPLY_TYPE, x.supplyItemTypeCd)}</td><td className={table.num}>{num(x.totalQty)}{label(SUPPLY_UNIT, x.stockUnitCd)}</td><td className={table.nowrap}>{x.useYn === "Y" ? "사용 중" : <span className={table.badge}>{x.itemStopReasonCd === "PREPARING" ? "준비 중" : "중지"}</span>}</td>
                      </tr>
                    ))}
                </tbody>
              </table>
            </div>
          </>
        }
        detail={!i ? <p className={styles.muted}>목록에서 품목을 고르세요.</p> : (
          <SectionCard title={`${i.supplyItemCd} ${i.supplyItemNm}`} tools={write && <><button type="button" className={styles.toolSmall} onClick={show("edit")}>편집</button><button type="button" className={styles.toolSmall} onClick={show("use")}>{i.useYn === "Y" ? "사용 중지" : "사용 시작"}</button></>}>
            <InfoList rows={[
              ["종류", label(SUPPLY_TYPE, i.supplyItemTypeCd)], ...(i.boxSizeCd ? [["박스 규격", label(BOX_SIZE, i.boxSizeCd)] as [string, string]] : []), ["세는 단위", label(SUPPLY_UNIT, i.stockUnitCd)], ["한 묶음에 든 수량", i.inboundPackQty == null ? "-" : num(i.inboundPackQty)],
              ["주로 사는 곳", i.defaultVendorNm ?? "-"], ["모든 창고 수량", `${num(i.totalQty)}${label(SUPPLY_UNIT, i.stockUnitCd)}`],
              ["사용", i.useYn === "Y" ? `사용 중 (${dateTime(i.useStatusChangedAt)}부터)` : `${label(SUPPLY_ITEM_STOP, i.itemStopReasonCd)}${i.itemStopReasonCn ? `, ${i.itemStopReasonCn}` : ""}`],
            ]} />
          </SectionCard>
        )}
      />
      {open === "create" && <ItemDialog onClose={() => setOpen(null)} onDone={(t, n) => { setOpen(null); setNotice(t); set("id", String(n)); }} />}
      {open === "edit" && i && <ItemDialog item={i} onClose={() => setOpen(null)} onDone={(t) => { setOpen(null); setNotice(t); }} />}
      {open === "use" && i && <UseDialog item={i} onClose={() => setOpen(null)} onDone={(t) => { setOpen(null); setNotice(t); }} />}
    </>
  );
}
