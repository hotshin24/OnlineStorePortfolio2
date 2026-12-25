import { useState } from "react";
import { keepPreviousData, useMutation, useQuery } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { DialogActions, MemoField, SelectField } from "../../components/ui/DialogParts";
import { Pagination } from "../../components/ui/Pagination";
import { useSearchForm } from "../../lib/useSearchForm";
import { useStockRefresh } from "../../lib/useStockRefresh";
import { errorText } from "../../lib/errors";
import { can, useMe } from "../../lib/session";
import { convertSet, correctSet, CONVERSION_KEYS, fetchConversions, fetchSetInfo, fetchSetSkus, inScope, type SetKind } from "../../lib/stockMoves";
import type { Row } from "../../lib/orders";
import { dateTime, daysAgo, num } from "../../lib/format";
import { label, SET_KIND, SET_LABEL_ACTION, WAREHOUSE } from "../../config/codes";
import { StockTabs } from "./StockTabs";
import table from "../../components/ui/Table.module.css";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

// 관리자 06 세트 풀기·되묶기 (설계 관리자_재고_화면.pdf ㉓~㉖, 구현 IM-587 A·IM-590 A·IM-591 A): 위는 새 처리, 아래는 지난 처리와 정정.
export function SetConversionPage() {
  const { data: me } = useMe();
  return (
    <>
      <h1 className={styles.title}>재고</h1>
      <StockTabs />
      {can(me, "INV_STOCK", "WRITE") && <NewConversion />}
      <ConversionList />
    </>
  );
}

/** 새 처리 (㉓㉔). 성공하면 요청 키를 새로 만든다. 실패 뒤 다시 눌러도 같은 키라 두 번 반영되지 않는다 (IM-278 A) */
function NewConversion() {
  const refresh = useStockRefresh();
  const { data: me } = useMe();
  const sets = useQuery({ queryKey: ["setSkus"], queryFn: fetchSetSkus, staleTime: 300_000 });
  const mine = WAREHOUSE.filter(([id]) => inScope(me, id));
  const [sku, setSku] = useState("");
  const [wh, setWh] = useState("");
  const [kind, setKind] = useState<SetKind>("BREAKDOWN");
  const [qty, setQty] = useState("");
  const [key, setKey] = useState(() => crypto.randomUUID());
  const [notice, setNotice] = useState("");
  const warehouse = wh || (mine[0]?.[0] ?? "");
  const info = useQuery({ queryKey: ["setInfo", sku, warehouse], queryFn: () => fetchSetInfo(sku, warehouse), enabled: sku !== "" && warehouse !== "" });
  const d = info.data;
  const n = /^\d{1,5}$/.test(qty) ? Number(qty) : 0;
  const max = d ? (kind === "BREAKDOWN" ? d.maxBreakdownQty : d.maxAssemblyQty) : 0;
  const sign = kind === "BREAKDOWN" ? 1 : -1;
  const problem = d?.problem ?? (d && n > max ? `지금은 ${num(max)}세트까지 ${kind === "BREAKDOWN" ? "풀" : "묶을"} 수 있습니다.` : null);
  const m = useMutation({
    mutationFn: () => convertSet(kind, { setSkuId: Number(sku), warehouseId: Number(warehouse), setQty: n }, key),
    onSuccess: () => (refresh(), setKey(crypto.randomUUID()), setQty(""), setNotice(`${num(n)}세트 ${label(SET_KIND, kind)}를 반영했습니다.`)),
    onError: refresh,
  });
  // 입력을 바꾸면 앞 결과 문구를 지우고 새 요청으로 본다
  // 처리 중에는 받지 않는다: 늦게 온 성공이 그 사이 넣은 수량을 지우고, 바꾼 종류의 이름으로 "반영했다"고 알린다 (STB-31)
  const change = (f: () => void) => {
    if (m.isPending) return;
    f();
    setNotice("");
    setKey(crypto.randomUUID());
    m.reset();
  };
  return (
    <section className={styles.block} aria-labelledby="sec-new">
      <h2 id="sec-new">새 처리</h2>
      <form className={styles.filters} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <div className={styles.filterRow}>
          <SelectField
            label="세트 SKU"
            value={sku}
            onChange={(v) => change(() => setSku(v))}
            list={(sets.data ?? []).map((s) => [String(s.SKU_ID), `${s.STYLE_NM} ${s.COLOR_DISPLAY_NM} / ${s.SIZE_CD}${s.READY_YN === "Y" ? "" : " (구성 확인 전)"}`] as const)}
            empty={sets.data?.length === 0 ? "등록된 세트가 없습니다" : "고르세요"}
            disabled={m.isPending}
          />
          <SelectField label="창고" value={warehouse} onChange={(v) => change(() => setWh(v))} list={mine} empty={mine.length === 0 ? "담당 창고 없음" : undefined} disabled={m.isPending} />
          <div className={styles.checks} role="radiogroup" aria-label="종류">
            {SET_KIND.map(([c, name]) => (
              <label key={c} className={form.check}>
                <input type="radio" name="kind" disabled={m.isPending} checked={kind === c} onChange={() => change(() => setKind(c as SetKind))} />
                {name}
              </label>
            ))}
          </div>
          <label className={form.field}>
            <span>세트 수량{d && !d.problem && ` (최대 ${num(max)})`}</span>
            <input className={form.control} inputMode="numeric" value={qty} disabled={m.isPending} onChange={(e) => change(() => setQty(e.target.value.replace(/[^0-9]/g, "")))} />
          </label>
          <div className={styles.buttons}>
            <button type="submit" className={styles.search} disabled={m.isPending || !d || n < 1 || !!problem}>
              {m.isPending ? "처리 중…" : `${label(SET_KIND, kind)} 실행`}
            </button>
          </div>
        </div>
        {(sets.error ?? info.error ?? m.error) && (
          <p className={form.alert} role="alert">
            {errorText(sets.error ?? info.error ?? m.error)}
          </p>
        )}
        {problem && (
          <p className={form.alert} role="alert">
            {problem}
          </p>
        )}
        {notice && (
          <p className={form.notice} role="status">
            {notice}
          </p>
        )}
        {d && (
          <div className={table.wrap}>
            <table className={table.table}>
              <thead>
                <tr>
                  <th>구성</th>
                  <th className={table.num}>세트당</th>
                  <th className={table.num}>판매 가능 (지금 → 처리 뒤)</th>
                  <th>라벨 처리</th>
                  <th>작업 지시</th>
                </tr>
              </thead>
              <tbody>
                <tr>
                  <td>
                    세트: {d.set.STYLE_NM} {d.set.COLOR_DISPLAY_NM} / {d.set.SIZE_CD}
                  </td>
                  <td className={table.num}>-</td>
                  <td className={table.num}>
                    {num(d.set.AVAILABLE_QTY)} → <b>{problem ? "-" : after(d.set, -sign * n)}</b>
                  </td>
                  <td>-</td>
                  <td>-</td>
                </tr>
                {workOrder(d.components, kind).map((c, i) => (
                  <tr key={String(c.COMPONENT_SKU_ID)}>
                    <td>
                      {i + 1}. {c.COMPONENT_DISPLAY_NM ?? c.STYLE_NM}
                      <div className={styles.muted}>
                        {c.STYLE_NM} {c.COLOR_DISPLAY_NM} / {c.SIZE_CD} · {c.SKU_NO}
                      </div>
                    </td>
                    <td className={table.num}>{num(c.COMPONENT_QTY)}</td>
                    <td className={table.num}>
                      {num(c.AVAILABLE_QTY)} → <b>{problem ? "-" : after(c, sign * n * Number(c.COMPONENT_QTY))}</b>
                    </td>
                    <td>
                      {label(SET_LABEL_ACTION, kind === "BREAKDOWN" ? c.BREAKDOWN_LABEL_ACTION_CD : c.REPACK_LABEL_ACTION_CD)}
                      {kind === "BREAKDOWN" && c.BREAKDOWN_LABEL_POSITION_CN && <div className={styles.muted}>{c.BREAKDOWN_LABEL_POSITION_CN}</div>}
                    </td>
                    <td>{(kind === "BREAKDOWN" ? c.BREAKDOWN_WORK_INSTRUCTION_CN : c.REPACK_WORK_INSTRUCTION_CN) ?? "-"}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
        <p className={form.small}>구성품은 작업 순서대로 보입니다. 되묶기는 전에 풀어 둔 수량까지만 할 수 있습니다.</p>
      </form>
    </section>
  );
}

function after(r: Row, delta: number): string {
  return r.STOCK_ID ? num(Number(r.AVAILABLE_QTY) + delta) : "-";
}

/** 작업 순서 (PC-161 A): 순서 칸이 비면 구성품 순번 */
function workOrder(rows: Row[], kind: SetKind): Row[] {
  const sn = (c: Row) => Number((kind === "BREAKDOWN" ? c.BREAKDOWN_WORK_SORT_SN : c.REPACK_WORK_SORT_SN) ?? c.PIECE_SN);
  return [...rows].sort((a, b) => sn(a) - sn(b) || Number(a.PIECE_SN) - Number(b.PIECE_SN));
}

function defaults(p: URLSearchParams) {
  return { from: p.get("from") ?? daysAgo(30), to: p.get("to") ?? daysAgo(0) };
}

/** 지난 처리 (㉕㉖, IM-591 A): 요청마다 1줄, 정정은 한 번만 */
function ConversionList() {
  const { data: me } = useMe();
  const [target, setTarget] = useState<Row | null>(null);
  const [notice, setNotice] = useState("");
  const sf = useSearchForm(CONVERSION_KEYS, defaults);
  const { draft, query, set, go } = sf;
  const { data, error, isFetching, refetch, dataUpdatedAt } = useQuery({
    queryKey: ["setConversions", query.toString()],
    queryFn: () => fetchConversions(query),
    placeholderData: keepPreviousData,
  });
  const write = can(me, "INV_STOCK", "WRITE");
  return (
    <section aria-labelledby="sec-list" className={styles.block}>
      <h2 id="sec-list">처리 목록</h2>
      <form className={styles.filters} onSubmit={sf.submit(refetch)} aria-label="세트 처리 검색">
        <div className={styles.filterRow}>
          <label className={form.field}>
            <span>처리 일자</span>
            <span className={styles.range}>
              <input type="date" className={form.control} value={draft.from} onChange={(e) => set("from", e.target.value)} aria-label="처리 일자 시작" />
              ~
              <input type="date" className={form.control} value={draft.to} onChange={(e) => set("to", e.target.value)} aria-label="처리 일자 끝" />
            </span>
          </label>
          <SelectField label="종류" value={draft.kind} onChange={(v) => set("kind", v)} list={SET_KIND} empty="전체" />
          <SelectField label="창고" value={draft.warehouseId} onChange={(v) => set("warehouseId", v)} list={WAREHOUSE} empty="전체" />
          <label className={form.field}>
            <span>세트 SKU 번호</span>
            <input className={form.control} value={draft.skuNo} onChange={(e) => set("skuNo", e.target.value)} />
          </label>
          <div className={styles.buttons}>
            <button type="submit" className={styles.search} disabled={isFetching}>
              {isFetching ? "검색 중…" : "검색"}
            </button>
            <button type="button" className={styles.reset} onClick={sf.reset}>
              초기화
            </button>
          </div>
        </div>
      </form>
      {error && (
        <p className={form.alert} role="alert">
          {errorText(error)}
        </p>
      )}
      {notice && (
        <p className={form.notice} role="status">
          {notice}
        </p>
      )}
      {data && (
        <div aria-busy={isFetching}>
          <p className={styles.count}>
            처리 <b>{num(data.totalCnt)}</b>건 <span>조회 {new Date(dataUpdatedAt).toLocaleTimeString("ko-KR", { hour12: false })}</span>
          </p>
          <div className={table.wrap}>
            <table className={table.table}>
              <thead>
                <tr>
                  <th>처리 일시</th>
                  <th>종류</th>
                  <th>세트</th>
                  <th>창고</th>
                  <th className={table.num}>세트 수량</th>
                  <th>처리자</th>
                  <th>정정</th>
                </tr>
              </thead>
              <tbody>
                {data.items.length === 0 && (
                  <tr>
                    <td colSpan={7} className={table.empty}>
                      조건에 맞는 처리가 없습니다.
                    </td>
                  </tr>
                )}
                {data.items.map((c) => (
                  <tr key={String(c.STOCK_LEDGER_ID)}>
                    <td className={table.nowrap}>{dateTime(c.CREATED_AT)}</td>
                    <td className={table.nowrap}>{label(SET_KIND, c.KIND_CD)}</td>
                    <td>
                      {c.STYLE_NM}
                      <div className={`${styles.muted} ${table.nowrap}`}>
                        {c.COLOR_DISPLAY_NM} / {c.SIZE_CD} · {c.SKU_NO}
                      </div>
                    </td>
                    <td>{String(c.WAREHOUSE_NM).split(" ")[0]}</td>
                    <td className={table.num}>{c.CORRECTED_AT ? `${num(c.SET_QTY)} → ${num(c.CORRECTED_SET_QTY)}` : num(c.SET_QTY)}</td>
                    <td>{c.ADMIN_NM ?? "-"}</td>
                    <td>
                      {c.CORRECTED_AT ? (
                        <>
                          {c.CORRECTION_CN}
                          <div className={`${styles.muted} ${table.nowrap}`}>
                            {dateTime(c.CORRECTED_AT)} · {c.CORRECTED_ADMIN_NM ?? "-"}
                          </div>
                        </>
                      ) : write && inScope(me, c.WAREHOUSE_ID) ? (
                        <button type="button" className={styles.toolSmall} onClick={() => (setNotice(""), setTarget(c))}>
                          정정
                        </button>
                      ) : (
                        "-"
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <Pagination page={data.page} size={data.size} total={data.totalCnt} onPage={(p) => go({ page: String(p) })} onSize={(s) => go({ size: String(s), page: "" })} />
        </div>
      )}
      {target && <CorrectDialog target={target} onClose={() => setTarget(null)} onDone={(text) => (setTarget(null), setNotice(text))} />}
    </section>
  );
}

const FORM = "set-dialog-form";

/** 정정 (㉖, IM-280 A): 새 수량으로 다시 기록. 0이면 처리 취소. 한 처리는 한 번만 */
function CorrectDialog({ target: c, onClose, onDone }: { target: Row; onClose: () => void; onDone: (text: string) => void }) {
  const refresh = useStockRefresh();
  const before = Number(c.SET_QTY);
  const [qty, setQty] = useState("");
  const [memo, setMemo] = useState("");
  const n = /^\d{1,5}$/.test(qty) ? Number(qty) : null;
  const m = useMutation({
    mutationFn: () => correctSet(String(c.REQUEST_KEY), n!, memo.trim()),
    onSuccess: (r) => (refresh(), onDone(r.afterSetQty === 0 ? `${label(SET_KIND, c.KIND_CD)} 처리를 취소했습니다.` : `${num(before)}세트를 ${num(r.afterSetQty)}세트로 정정했습니다.`)),
    onError: refresh,
  });
  return (
    <Dialog title={`${label(SET_KIND, c.KIND_CD)} 정정`} open onClose={onClose} actions={<DialogActions formId={FORM} busy={m.isPending} ok={n !== null && n !== before && memo.trim() !== ""} okText={n === 0 ? "처리 취소로 정정" : "정정"} onCancel={onClose} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={styles.lead}>
          {c.STYLE_NM} {c.COLOR_DISPLAY_NM} / {c.SIZE_CD} · {dateTime(c.CREATED_AT)} · {num(before)}세트
        </p>
        {m.error && (
          <p className={form.alert} role="alert">
            {errorText(m.error)}
          </p>
        )}
        {n === before && <p className={form.small}>지금 수량과 같습니다.</p>}
        <label className={form.field}>
          <span>맞는 세트 수량 (0이면 처리 취소)</span>
          <input className={form.control} inputMode="numeric" value={qty} onChange={(e) => setQty(e.target.value.replace(/[^0-9]/g, ""))} />
        </label>
        <MemoField value={memo} onChange={setMemo} label="정정 사유 (필수)" maxLength={300} />
        <p className={form.small}>한 처리는 한 번만 정정할 수 있습니다. 재고에는 차이만 반영됩니다.</p>
      </form>
    </Dialog>
  );
}
