import { useState } from "react";
import { Link, useSearchParams } from "react-router";
import { keepPreviousData, useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { MemoField } from "../../components/ui/DialogParts";
import { Loading, LoadingRow } from "../../components/ui/Loading";
import { Pagination } from "../../components/ui/Pagination";
import { errorText } from "../../lib/errors";
import { dateTime, num } from "../../lib/format";
import type { Row } from "../../lib/orders";
import { can, useMe } from "../../lib/session";
import { countQty } from "../../lib/stockMoves";
import { confirmShortage, fetchShortage, fetchShortages, type ShortageLine } from "../../lib/transferShortages";
import { OrderTabs } from "./OrderTabs";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 부족 도착 (STB-109, 이동불량 B, IM-1598 A): 물류 담당은 도착과 불량만 적고, 주문을 취소할지는 주문 담당이 여기서 정한다.
const COLS = 9;
const item = (t: Row) => `${t.STYLE_NM} ${t.COLOR_DISPLAY_NM} / ${t.SIZE_CD}`;

export function TransferShortagePage() {
  const [sp, setSp] = useSearchParams();
  const page = Number(sp.get("page") ?? "1") || 1, size = Number(sp.get("size") ?? "50") || 50;
  const q = new URLSearchParams({ page: String(page), size: String(size) });
  const { data, error, isLoading, refetch } = useQuery({ queryKey: ["transferShortages", q.toString()], queryFn: () => fetchShortages(q), placeholderData: keepPreviousData });
  const { data: me } = useMe();
  const [picked, setPicked] = useState<Row | null>(null);
  const [notice, setNotice] = useState("");
  const write = can(me, "ORD_ORDER", "WRITE"), stock = can(me, "INV_STOCK");
  return (
    <>
      <div className={styles.pageHead}><h1 className={styles.title}>주문 목록·상세</h1></div>
      <OrderTabs />
      <p className={form.small}>창고 이동이 모자라게 도착해 주문을 취소할지 정해야 하는 상품입니다. 정하기 전에는 취소되지 않습니다.</p>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {error && data && <p className={form.alert} role="alert">{errorText(error)} 아래는 앞서 읽은 목록입니다.</p>}
      <div className={table.wrap} tabIndex={0} role="region" aria-label="확정을 기다리는 부족 도착">
        <table className={table.table}>
          <thead>
            <tr>
              <th scope="col">상품</th><th scope="col">경로</th><th scope="col" className={table.num}>보냄</th><th scope="col" className={table.num}>도착</th><th scope="col" className={table.num}>더 올 수량</th>
              <th scope="col" className={table.num}>기다리는 주문</th><th scope="col" className={table.num}>모자란 수량</th><th scope="col">도착 확인 기한</th><th scope="col">정하기</th>
            </tr>
          </thead>
          <tbody>
            {isLoading ? <LoadingRow cols={COLS} /> : !data ? (
              <tr><td colSpan={COLS} className={table.empty}><p role="alert">{errorText(error)}</p><button type="button" className={styles.tool} onClick={() => void refetch()}>다시 시도</button></td></tr>
            ) : data.items.length === 0 ? <tr><td colSpan={COLS} className={table.empty}>정할 부족 도착이 없습니다.</td></tr> : data.items.map((t) => (
              <tr key={String(t.INBOUND_PLAN_ID)}>
                <td>{item(t)} <span className={styles.muted}>{String(t.SKU_NO)}</span>{stock && <> <Link to={`/stock-transfers/${t.INBOUND_PLAN_ID}`}>이동 #{String(t.INBOUND_PLAN_ID)}</Link></>}</td>
                <td className={table.nowrap}>{String(t.FROM_WAREHOUSE_NM)} → {String(t.TO_WAREHOUSE_NM)}</td>
                <td className={table.num}>{num(t.TRANSFER_SHIPPED_QTY)}</td><td className={table.num}>{num(t.RECEIVED_QTY)}</td><td className={table.num}>{num(t.IN_TRANSIT_QTY)}</td><td className={table.num}>{num(t.COMMITTED_QTY)}</td>
                <td className={table.num}><b>{num(t.SHORTAGE_QTY)}</b>{Number(t.SHORTAGE_QTY) === 0 && Number(t.IN_TRANSIT_QTY) > 0 && <><br /><small className={styles.muted}>나머지가 오면 채울 수 있음</small></>}</td>
                <td className={table.nowrap}>{dateTime(t.TRANSFER_ARRIVAL_DUE_AT)} {t.OVERDUE_YN === "Y" && <span className={table.badgeStrong}>기한 지남</span>}</td>
                <td className={table.nowrap}><button type="button" className={styles.toolSmall} aria-label={`${item(t)} ${write ? "정하기" : "보기"}`} onClick={() => { setNotice(""); setPicked(t); }}>{write ? "정하기" : "보기"}</button></td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      {data && data.totalCnt > 0 && <Pagination page={page} size={size} total={data.totalCnt} onPage={(p) => setSp({ page: String(p), size: String(size) })} onSize={(s) => setSp({ size: String(s) })} />}
      {picked && <ShortageDecisionDialog t={picked} write={write} onClose={() => setPicked(null)} onDone={(text) => { setPicked(null); setNotice(text); }} />}
    </>
  );
}

function Lines({ title, list }: { title: string; list: ShortageLine[] }) {
  return (
    <div className={table.wrap} tabIndex={0} role="region" aria-label={title}>
      <table className={table.table}>
        <caption className={styles.muted}>{title}</caption>
        <thead><tr><th scope="col">주문번호</th><th scope="col" className={table.num}>수량</th><th scope="col">출고 기한</th></tr></thead>
        <tbody>{list.map((x) => <tr key={x.orderItemId}><td className={table.nowrap}><Link to={`/orders/${x.orderNo}`}>{x.orderNo}</Link></td><td className={table.num}>{num(x.qty)}</td><td className={table.nowrap}>{x.shipDueDt ?? "-"}</td></tr>)}</tbody>
      </table>
    </div>
  );
}

const FORM = "shortage-decision";

function ShortageDecisionDialog({ t, write, onClose, onDone }: { t: Row; write: boolean; onClose: () => void; onDone: (text: string) => void }) {
  const id = Number(t.INBOUND_PLAN_ID);
  const qc = useQueryClient();
  const [closing, setClosing] = useState(false);
  const [why, setWhy] = useState("");
  const { data: v, error, isLoading, isFetching } = useQuery({ queryKey: ["transferShortage", id, closing], queryFn: () => fetchShortage(id, closing), gcTime: 0 });
  // 성공해도 실패해도 최신 값을 다시 읽는다. 수량이 바뀌었으면(409) 새 수량을 보고 사람이 다시 누른다
  const refresh = () => { for (const k of ["transferShortages", "transferShortage", "homeTodo", "orders", "order", "stockTransfers", "stockTransfer"]) void qc.invalidateQueries({ queryKey: [k] }); };
  const m = useMutation({
    mutationFn: (cancelQty: number) => confirmShortage(id, { cancelQty, closing, reason: why.trim() }),
    onSuccess: (r) => {
      refresh();
      onDone([r.shortages.length > 0 && `주문 ${countQty(r.shortages)}을 취소하고 환불을 시작했습니다.`, r.converted.length > 0 && `주문 ${countQty(r.converted)}은 바로 출고할 수 있습니다.`].filter(Boolean).join(" ") || "정했습니다.");
    },
    onError: refresh,
  });
  const nothing = !!v && v.cancelQty === 0 && v.heldQty === 0;
  const ok = write && !!v && !isFetching && !nothing && !v.blockedReason && !!why.trim() && !m.isPending;
  const left = Number(t.IN_TRANSIT_QTY);
  return (
    <Dialog title="부족한 주문 정하기" open onClose={onClose} actions={
      <>
        <button type="button" className={styles.cancel} onClick={onClose}>닫기</button>
        {write && <button type="submit" form={FORM} className={styles.ok} disabled={!ok} aria-describedby={v?.blockedReason ? "shortage-blocked" : undefined}>{m.isPending ? "처리 중…" : v && v.cancelQty > 0 ? `${num(v.cancelQty)}장 취소 확정` : "취소 없이 확정"}</button>}
      </>
    }>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); if (ok) m.mutate(v.cancelQty); }}>
        <p className={styles.lead}>{item(t)} · 더 올 수량 {num(left)}장{v && ` · 두고 있는 양품 ${num(v.heldQty)}장`}</p>
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
        {left > 0 && (
          <fieldset className={form.fieldset}>
            <legend className={form.legend}>나머지 물건</legend>
            <label className={form.check}><input type="radio" name="rest" checked={!closing} onChange={() => { m.reset(); setClosing(false); }} />아직 올 수 있음</label>
            <label className={form.check}><input type="radio" name="rest" checked={closing} onChange={() => { m.reset(); setClosing(true); }} />더 오지 않음</label>
            <p className={form.small}>"더 오지 않음"은 물류에서 분실이나 미발송을 확인했을 때만 고르세요.</p>
          </fieldset>
        )}
        {v?.blockedReason && <p id="shortage-blocked" className={form.alert}>{v.blockedReason}</p>}
        <div aria-live="polite">
          {isLoading && <Loading />}
          {error && <p className={form.alert} role="alert">{errorText(error)}</p>}
          {v && (v.cancels.length > 0 ? <Lines title="취소될 주문" list={v.cancels} /> : <p>지금 정하면 취소될 주문이 없습니다.</p>)}
          {v && v.converts.length > 0 && <Lines title="바로 출고할 주문" list={v.converts} />}
        </div>
        {v && v.cancelQty > 0 && <p className={form.notice}>취소하면 되돌릴 수 없고 고객에게 환불됩니다. 기다리려면 이 창을 닫으세요.</p>}
        {write && !nothing && <MemoField label={v && v.cancelQty > 0 ? "취소하는 까닭 (필수)" : "까닭 (필수)"} value={why} onChange={setWhy} maxLength={334} />}
      </form>
    </Dialog>
  );
}
