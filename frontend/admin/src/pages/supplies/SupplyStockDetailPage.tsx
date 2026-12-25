import { useState } from "react";
import { Link, useParams } from "react-router";
import { useInfiniteQuery, useQuery } from "@tanstack/react-query";
import { InfoList } from "../../components/ui/InfoList";
import { Loading, LoadingRow } from "../../components/ui/Loading";
import { SectionCard } from "../../components/ui/SectionCard";
import { label, STOCKTAKE_REASON, SUPPLY_LEDGER_REASON, SUPPLY_TYPE, SUPPLY_UNIT } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { date, dateTime, num } from "../../lib/format";
import { can, useMe } from "../../lib/session";
import { fetchSupplyLedgers, fetchSupplyStocks, type SupplyLedger } from "../../lib/supplies";
import { CorrectDialog, CountDialog, SettingsDialog } from "./SupplyDialogs";
import { DisposeDialog, PlanDialog, SendDialog } from "./SupplyMoveDialogs";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 운영자재 재고 하나 (4차, 30번, IM-1597 A). 하나만 주는 API가 없어 담당 창고 목록에서 찾는다
type Open = "settings" | "count" | "plan" | "send" | "dispose" | SupplyLedger | null;
const COLS = 6;

export function SupplyStockDetailPage() {
  const id = Number(useParams().stockId);
  const { data: me } = useMe();
  const [open, setOpen] = useState<Open>(null);
  const [notice, setNotice] = useState("");
  const { data, error, isLoading, refetch } = useQuery({ queryKey: ["supplyStocks", "", false], queryFn: () => fetchSupplyStocks("", false) });
  const s = data?.find((x) => x.supplyStockId === id);
  const led = useInfiniteQuery({ queryKey: ["supplyLedgers", id], queryFn: ({ pageParam }) => fetchSupplyLedgers(id, pageParam), initialPageParam: undefined as number | undefined, getNextPageParam: (last) => (last.length >= 100 ? last[last.length - 1].supplyLedgerId : undefined), enabled: !!s });
  const back = <Link className={styles.back} to="/supply-stocks">운영자재 목록</Link>;
  if (isLoading) return <Loading />;
  if (!s) return <>{back}<p className={form.alert} role="alert">{data ? "없는 운영자재이거나 내가 맡은 창고의 것이 아닙니다." : errorText(error)}</p>{!data && <button type="button" className={styles.tool} onClick={() => void refetch()}>다시 시도</button>}</>;
  const write = can(me, "INV_STOCK", "WRITE"), unit = label(SUPPLY_UNIT, s.stockUnitCd), rows = led.data?.pages.flat() ?? [];
  const show = (o: Open) => { setNotice(""); setOpen(o); };
  const close = { onClose: () => setOpen(null), onDone: (t: string) => { setOpen(null); setNotice(t); } };
  return (
    <>
      {back}
      <h1 className={styles.title}>{s.supplyItemNm} <span className={table.badge}>{s.warehouseNm}</span>{s.lowYn === "Y" && <span className={table.badgeStrong}>부족</span>}</h1>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {error && <p className={form.alert} role="alert">{errorText(error)} 아래는 앞서 읽은 내용입니다.</p>}
      <SectionCard title="지금" tools={<>{write && <><button type="button" className={styles.toolSmall} onClick={() => show("count")}>실사</button><button type="button" className={styles.toolSmall} onClick={() => show("plan")}>구매 예정 적기</button><button type="button" className={styles.toolSmall} onClick={() => show("send")}>다른 창고로 보내기</button><button type="button" className={styles.toolSmall} onClick={() => show("settings")}>구매 기준 고치기</button></>}{can(me, "INV_STOCK", "APPROVE") && <button type="button" className={styles.toolSmall} onClick={() => show("dispose")}>폐기</button>}</>}>
        <InfoList rows={[
          ["품목", <Link key="i" to={`/supply-items?id=${s.supplyItemId}`}>{s.supplyItemCd}</Link>], ["종류", label(SUPPLY_TYPE, s.supplyItemTypeCd)], ["수량", `${num(s.normalQty)}${unit}`], ["오는 중", `${num(s.incomingQty)}${unit}`],
          ["구매 기준", s.reorderPointQty == null ? "없음 (부족해도 알리지 않음)" : `${num(s.reorderPointQty)}${unit} 이하`], ["한 번에 사는 수량", s.orderLotQty == null ? "-" : `${num(s.orderLotQty)}${unit}`], ["로케이션", s.locationCd ?? "-"],
          ["마지막 사용", dateTime(s.lastUsedAt)], ["마지막 실사", dateTime(s.lastCountedAt)],
        ]} />
      </SectionCard>
      <SectionCard title="원장">
        {led.error && rows.length > 0 && <p className={form.alert} role="alert">{errorText(led.error)}</p>}
        <div className={table.wrap} tabIndex={0} role="region" aria-label="운영자재 원장">
          <table className={table.table}>
            <thead><tr><th scope="col">업무 일자</th><th scope="col">사유</th><th scope="col" className={table.num}>증감</th><th scope="col">메모</th><th scope="col">적은 사람</th><th scope="col">처리</th></tr></thead>
            <tbody>
              {led.isLoading ? <LoadingRow cols={COLS} /> : rows.length === 0 ? <tr><td colSpan={COLS} className={table.empty}>{led.error ? errorText(led.error) : "원장이 없습니다."}</td></tr> : rows.map((l) => (
                <tr key={l.supplyLedgerId}>
                  <td className={table.nowrap}>{date(l.businessDt)}</td>
                  <td>{label(SUPPLY_LEDGER_REASON, l.supplyLedgerReasonCd)}{l.adjustmentDetailReasonCd && ` (${l.adjustmentDetailReasonCd === "TRANSFER_LOSS" ? "이동 중 분실" : label(STOCKTAKE_REASON, l.adjustmentDetailReasonCd)})`}{l.reversedSupplyLedgerId != null && <> <span className={table.badge}>#{l.reversedSupplyLedgerId} 되돌림</span></>}{l.stockTransferNo && <><br /><Link to={`/supply-transfers/${l.stockTransferNo}`}>{l.stockTransferNo}</Link></>}</td>
                  <td className={table.num}>{l.normalDeltaQty > 0 ? "+" : ""}{num(l.normalDeltaQty)}</td><td>{l.reasonNoteCn ?? "-"}</td>
                  <td className={table.nowrap}>{l.createdByTypeCd === "ADMIN" ? `관리자 ${l.createdBy}번` : "자동"}{l.approvedByAdminUserId != null && <><br /><span className={styles.muted}>요청 {l.requestedByAdminUserId}번, 승인 {l.approvedByAdminUserId}번</span></>}</td>
                  <td>{write && l.correctableYn === "Y" ? <button type="button" className={styles.toolSmall} aria-label={`원장 ${l.supplyLedgerId} 정정`} onClick={() => show(l)}>정정</button> : "-"}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        {led.hasNextPage && <button type="button" className={styles.tool} disabled={led.isFetchingNextPage} onClick={() => void led.fetchNextPage()}>{led.isFetchingNextPage ? "읽는 중…" : "앞의 원장 더 보기"}</button>}
        <p className={form.small}>처음 수량과 포장에 쓴 수량만 여기서 정정합니다. 실사 조정이 틀렸으면 다시 세어 실사로 바로잡고, 구매 입고와 창고 이동은 각각 그 화면에서 정정합니다.</p>
      </SectionCard>
      {open === "plan" ? <PlanDialog s={s} {...close} /> : open === "send" ? <SendDialog s={s} {...close} /> : open === "dispose" ? <DisposeDialog s={s} {...close} /> : open === "settings" ? <SettingsDialog s={s} {...close} /> : open === "count" ? <CountDialog s={s} {...close} /> : open && <CorrectDialog s={s} l={open} {...close} />}
    </>
  );
}
