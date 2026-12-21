import { useState } from "react";
import { Link, useNavigate, useParams } from "react-router";
import { useInfiniteQuery, useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { can, useMe, type Me } from "../../lib/session";
import { errorText } from "../../lib/errors";
import { fetchCommitments, fetchLedger, fetchStock, signed } from "../../lib/stocks";
import type { Row } from "../../lib/orders";
import { date, dateTime, num } from "../../lib/format";
import {
  ADJUSTMENT_DETAIL_REASON, INBOUND_PLAN_STATUS, label, SKU_SALE_STATUS, STOCK_COMMITMENT_STATUS, STOCK_COMPOSITION_TYPE, STOCK_EXCEPTION_TYPE,
  STOCK_LEDGER_REASON, STOCK_RELEASE_REASON,
} from "../../config/codes";
import { DiscoveryDialog } from "./StockDialogs";
import { DefectCorrectDialog, DefectMoveDialog } from "./DefectDialogs";
import { DEFECT_REASON } from "../../config/codes";
import { RegisterDialog } from "./TransferDialogs";
import { LocationPickDialog } from "./LocationPickDialog";
import table from "../../components/ui/Table.module.css";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import { Loading } from "../../components/ui/Loading";

// 관리자 05 재고 상세 (설계 관리자_재고_화면.pdf ⑯ 중 1차, 구현 IM-581 B·IM-584 A): 수량, 다른 창고, 확인 중 예외, 확보, 창고 이동, 수불 원장.
export function StockDetailPage() {
  const { stockId = "" } = useParams();
  const { data: me } = useMe();
  const navigate = useNavigate();
  const [discover, setDiscover] = useState(false);
  const [defect, setDefect] = useState<"transfer" | "release" | null>(null);
  const [move, setMove] = useState(false);
  const [pickLoc, setPickLoc] = useState(false);
  const [locNotice, setLocNotice] = useState("");
  const { data, error } = useQuery({ queryKey: ["stock", stockId], queryFn: () => fetchStock(stockId) });
  const back = (
    <Link to="/stocks" className={styles.back}>
      ← 재고 목록
    </Link>
  );
  if (error)
    return (
      <>
        {back}
        <p className={form.alert} role="alert">
          {errorText(error)}
        </p>
      </>
    );
  if (!data)
    return (
      <>
        {back}
        <Loading />
      </>
    );
  const s = data.stock;

  return (
    <>
      {back}
      <div className={styles.head}>
        <h1 className={styles.title}>
          {s.STYLE_NM} {s.COLOR_DISPLAY_NM} / {s.SIZE_CD}
          {s.SOLD_OUT_AT && <span className={table.badgeStrong}>일반 주문 품절</span>}
        </h1>
        <p className={styles.sub}>
          SKU {s.SKU_NO} · 품번 {s.STYLE_NO} · 바코드 {s.BARCODE_NO ?? "-"} · {s.WAREHOUSE_NM} · {label(SKU_SALE_STATUS, s.SKU_SALE_STATUS_CD)}
        </p>
      </div>

      {locNotice && <p className={form.notice} role="status">{locNotice}</p>}
      <div className={styles.grid}>
        <section className={styles.card} aria-labelledby="sec-qty">
          <h2 id="sec-qty">수량</h2>
          <dl className={table.dl}>
            <dt>판매 가능</dt>
            <dd>
              <b>{num(s.AVAILABLE_QTY)}</b> = 정상 {num(s.NORMAL_QTY)} − 예약 {num(s.RESERVED_QTY)} − 할당 {num(s.ALLOCATED_QTY)}
            </dd>
            <dt>일반 주문 가능</dt>
            <dd>
              <b>{num(s.GENERAL_ORDERABLE_QTY)}</b> = 판매 가능 {num(s.AVAILABLE_QTY)} − 안전 재고 {num(s.SAFETY_STOCK_QTY)}
              {s.SAFETY_STOCK_MANUAL_YN === "Y" && ` (수동 지정 ~${date(s.SAFETY_STOCK_MANUAL_END_DT)})`}
            </dd>
            <dt>실물 합계</dt>
            <dd>
              <b>{num(s.PHYSICAL_TOTAL_QTY)}</b> = 정상 {num(s.NORMAL_QTY)} + 검수 {num(s.INSPECTION_PENDING_QTY)} + 불량 {num(s.DEFECTIVE_QTY)} + 보류 {num(s.HOLD_QTY)}
            </dd>
            <dt>리오더 기준</dt>
            <dd>{num(s.REORDER_POINT_QTY)}</dd>
          </dl>
          {can(me, "INV_STOCK", "WRITE") && (
            <div className={styles.tools}>
              <button type="button" className={styles.tool} onClick={() => setDiscover(true)}>
                현장 발견 등록
              </button>
              <button type="button" className={styles.tool} onClick={() => setMove(true)}>
                창고 이동 등록
              </button>
              <button type="button" className={styles.tool} disabled={Number(s.AVAILABLE_QTY) < 1} onClick={() => setDefect("transfer")}>
                불량 전환
              </button>
              <button type="button" className={styles.tool} disabled={Number(s.DEFECTIVE_QTY) < 1} onClick={() => setDefect("release")}>
                불량 해제
              </button>
            </div>
          )}
        </section>
        <section className={styles.card} aria-labelledby="sec-info">
          <h2 id="sec-info">기본 정보·다른 창고</h2>
          <dl className={table.dl}>
            <dt>등급 · 구성</dt>
            <dd>
              {s.STOCK_GRADE_EVALUATION_YM ? `${s.STOCK_GRADE_CD ?? "판매 이력 없음"} (${s.STOCK_GRADE_EVALUATION_YM} 산정)` : "미산정"} · {label(STOCK_COMPOSITION_TYPE, s.STYLE_COMPOSITION_TYPE_CD)}
            </dd>
            <dt>품절 시작</dt>
            <dd>{dateTime(s.SOLD_OUT_AT)}</dd>
            <dt>마지막 입고 · 출고</dt>
            <dd>
              {dateTime(s.LAST_PRODUCTION_INBOUND_AT)} · {dateTime(s.LAST_OUTBOUND_AT)}
            </dd>
            <dt>대표 로케이션</dt>
            <dd>
              {s.LOCATION_CD ?? "없음"}
              {can(me, "INV_STOCK", "WRITE") && can(me, "SCM_WAREHOUSE_SETUP") && (
                <> <button type="button" className={styles.toolSmall} onClick={() => setPickLoc(true)}>대표 로케이션 바꾸기</button></>
              )}
            </dd>
            <dt>다른 창고</dt>
            <dd>
              {data.otherWarehouses.length === 0 && "없음"}
              {data.otherWarehouses.map((o) => (
                <div key={String(o.STOCK_ID)}>
                  {o.IN_SCOPE ? <Link to={`/stocks/${o.STOCK_ID}`}>{o.WAREHOUSE_NM}</Link> : o.WAREHOUSE_NM}: 판매 가능 {num(o.AVAILABLE_QTY)} · 정상 {num(o.NORMAL_QTY)} · 실물 {num(o.PHYSICAL_TOTAL_QTY)}
                </div>
              ))}
            </dd>
          </dl>
        </section>
      </div>

      {data.exceptions.length > 0 && (
        <section className={styles.block} aria-labelledby="sec-ex">
          <h2 id="sec-ex">확인 중 예외</h2>
          <div className={table.wrap}>
            <table className={table.table}>
              <thead>
                <tr>
                  <th>예외</th>
                  <th>유형</th>
                  <th>감지</th>
                  <th className={table.num}>차이</th>
                  <th>내용</th>
                </tr>
              </thead>
              <tbody>
                {data.exceptions.map((e) => (
                  <tr key={String(e.STOCK_EXCEPTION_ID)}>
                    <td>
                      <Link to={`/stock-exceptions/${e.STOCK_EXCEPTION_ID}`}>#{e.STOCK_EXCEPTION_ID}</Link>
                    </td>
                    <td>{label(STOCK_EXCEPTION_TYPE, e.STOCK_EXCEPTION_TYPE_CD)}</td>
                    <td className={table.nowrap}>{dateTime(e.DETECTED_AT)}</td>
                    <td className={table.num}>{signed(e.LAST_DIFFERENCE_QTY ?? e.FIRST_DIFFERENCE_QTY)}</td>
                    <td className={styles.lines}>{e.HANDLING_CN ?? "-"}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </section>
      )}

      <Commitments stockId={stockId} active={data.commitments} me={me} />

      {data.transfers.length > 0 && (
        <section className={styles.block} aria-labelledby="sec-tr">
          <h2 id="sec-tr">끝나지 않은 창고 이동</h2>
          <div className={table.wrap}>
            <table className={table.table}>
              <thead>
                <tr>
                  <th>이동</th>
                  <th>경로</th>
                  <th>상태</th>
                  <th>도착 예정 · 확인 기한</th>
                  <th className={table.num}>예정</th>
                  <th className={table.num}>출발</th>
                  <th className={table.num}>도착</th>
                  <th className={table.num}>이동 중</th>
                </tr>
              </thead>
              <tbody>
                {data.transfers.map((t) => (
                  <tr key={String(t.INBOUND_PLAN_ID)}>
                    <td>
                      <Link to={`/stock-transfers/${t.INBOUND_PLAN_ID}`}>#{t.INBOUND_PLAN_ID}</Link>
                    </td>
                    <td>
                      {t.FROM_WAREHOUSE_NM} → {t.TO_WAREHOUSE_NM}
                    </td>
                    <td>{label(INBOUND_PLAN_STATUS, t.INBOUND_PLAN_STATUS_CD)}</td>
                    <td className={table.nowrap}>
                      {date(t.PLANNED_DT)} · {dateTime(t.TRANSFER_ARRIVAL_DUE_AT)}
                    </td>
                    <td className={table.num}>{num(t.PLANNED_QTY)}</td>
                    <td className={table.num}>{num(t.TRANSFER_SHIPPED_QTY)}</td>
                    <td className={table.num}>{num(t.RECEIVED_QTY)}</td>
                    <td className={table.num}>{num(t.IN_TRANSIT_QTY)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </section>
      )}

      <Ledger stockId={stockId} me={me} onNotice={setLocNotice} />
      {defect && (
        <DefectMoveDialog stockId={stockId} transfer={defect === "transfer"} max={Number(defect === "transfer" ? s.AVAILABLE_QTY : s.DEFECTIVE_QTY)}
          onClose={() => setDefect(null)} onDone={(t) => { setDefect(null); setLocNotice(t); }} />
      )}

      {move && <RegisterDialog stock={s} onClose={() => setMove(false)} onDone={(id) => navigate(`/stock-transfers/${id}`)} />}
      {pickLoc && <LocationPickDialog stock={s} onClose={() => setPickLoc(false)} onDone={(t) => { setPickLoc(false); setLocNotice(t); }} />}
      {discover && <DiscoveryDialog stock={s} onClose={() => setDiscover(false)} onDone={(id) => navigate(`/stock-exceptions/${id}`)} />}
    </>
  );
}

const ACTIVE = "ACTIVE";
const COMMITMENT_FILTER = [[ACTIVE, "진행 중"], ["", "전체"], ...STOCK_COMMITMENT_STATUS] as const;

/** 확보: 처음은 상세가 준 진행 중 행, 다른 상태를 고르면 100행씩 더 읽는다 (IM-508 A). 주문번호로 주문 상세로 감 (IM-584 A) */
function Commitments({ stockId, active, me }: { stockId: string; active: Row[]; me: Me | undefined }) {
  const [status, setStatus] = useState<string>(ACTIVE);
  const more = useInfiniteQuery({
    queryKey: ["stockCommitments", stockId, status],
    queryFn: ({ pageParam }) => fetchCommitments(stockId, status, pageParam),
    initialPageParam: null as number | null,
    getNextPageParam: (p) => p.nextBefore,
    enabled: status !== ACTIVE,
  });
  const rows = status === ACTIVE ? active : (more.data?.pages.flatMap((p) => p.items) ?? []);
  return (
    <section className={styles.block} aria-labelledby="sec-cm">
      <div className={styles.countRow}>
        <h2 id="sec-cm">재고 확보</h2>
        <SelectField label="상태" value={status} onChange={setStatus} list={COMMITMENT_FILTER} />
      </div>
      {more.error && (
        <p className={form.alert} role="alert">
          {errorText(more.error)}
        </p>
      )}
      <div className={table.wrap}>
        <table className={table.table}>
          <thead>
            <tr>
              <th>확보</th>
              <th>주문 · 출고 요청</th>
              <th>상태</th>
              <th>확보 일시</th>
              <th className={table.num}>확보</th>
              <th className={table.num}>출고</th>
              <th className={table.num}>해제</th>
              <th className={table.num}>남음</th>
              <th>해제 사유 · 종결</th>
            </tr>
          </thead>
          <tbody>
            {rows.length === 0 && (
              <tr>
                <td colSpan={9} className={table.empty}>
                  {more.isFetching ? <Loading inline /> : "확보가 없습니다."}
                </td>
              </tr>
            )}
            {rows.map((c) => (
              <tr key={String(c.STOCK_COMMITMENT_ID)}>
                <td>#{c.STOCK_COMMITMENT_ID}</td>
                <td className={table.nowrap}>
                  {c.ORDER_NO ? can(me, "ORD_ORDER") ? <Link to={`/orders/${c.ORDER_NO}`}>{c.ORDER_NO}</Link> : c.ORDER_NO : "비주문"}
                  {c.SHIPMENT_REQUEST_ID && <div className={styles.muted}>출고 요청 #{c.SHIPMENT_REQUEST_ID}</div>}
                </td>
                <td>{label(STOCK_COMMITMENT_STATUS, c.STOCK_COMMITMENT_STATUS_CD)}</td>
                <td className={table.nowrap}>{dateTime(c.COMMITTED_AT)}</td>
                <td className={table.num}>{num(c.COMMITTED_QTY)}</td>
                <td className={table.num}>{num(c.SHIPPED_QTY)}</td>
                <td className={table.num}>{num(c.RELEASED_QTY)}</td>
                <td className={table.num}>{num(c.REMAINING_COMMITTED_QTY)}</td>
                <td>
                  {c.RELEASE_REASON_CD ? label(STOCK_RELEASE_REASON, c.RELEASE_REASON_CD) : "-"}
                  {c.CLOSED_AT && <div className={styles.muted}>{dateTime(c.CLOSED_AT)}</div>}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      {more.hasNextPage && status !== ACTIVE && (
        <button type="button" className={styles.tool} disabled={more.isFetchingNextPage} onClick={() => void more.fetchNextPage()}>
          더 보기
        </button>
      )}
    </section>
  );
}

/** 불량 전환·해제 원장 사유 (정정 단추를 다는 행) */
const DEFECT_KINDS = ["DEFECT_TRANSFER", "DEFECT_RELEASE"];

/** 수불 원장: 최근부터 100행씩, 업무 일자로 거름 */
function Ledger({ stockId, me, onNotice }: { stockId: string; me: Me | undefined; onNotice: (t: string) => void }) {
  const [fix, setFix] = useState<{ id: number; qty: number } | null>(null);
  const write = can(me, "INV_STOCK", "WRITE");
  const [from, setFrom] = useState("");
  const [to, setTo] = useState("");
  const q = useInfiniteQuery({
    queryKey: ["stockLedger", stockId, from, to],
    queryFn: ({ pageParam }) => fetchLedger(stockId, from, to, pageParam),
    initialPageParam: null as number | null,
    getNextPageParam: (p) => p.nextBefore,
  });
  const rows = q.data?.pages.flatMap((p) => p.items) ?? [];
  return (
    <section className={styles.block} aria-labelledby="sec-ld">
      <div className={styles.countRow}>
        <h2 id="sec-ld">수불 원장</h2>
        <span className={styles.dates}>
          <input type="date" className={form.control} value={from} max={to || undefined} onChange={(e) => setFrom(e.target.value)} aria-label="업무 일자 시작" />
          ~
          <input type="date" className={form.control} value={to} min={from || undefined} onChange={(e) => setTo(e.target.value)} aria-label="업무 일자 끝" />
        </span>
      </div>
      {q.error && (
        <p className={form.alert} role="alert">
          {errorText(q.error)}
        </p>
      )}
      <div className={table.wrap}>
        <table className={table.table}>
          <thead>
            <tr>
              <th>업무 일자</th>
              <th>사유</th>
              <th className={table.num}>정상</th>
              <th className={table.num}>검수</th>
              <th className={table.num}>불량</th>
              <th className={table.num}>보류</th>
              <th>근거</th>
              <th>메모</th>
              <th>처리</th>
            </tr>
          </thead>
          <tbody>
            {rows.length === 0 && (
              <tr>
                <td colSpan={9} className={table.empty}>
                  {q.isFetching ? <Loading inline /> : "수량 변동이 없습니다."}
                </td>
              </tr>
            )}
            {rows.map((l) => (
              <tr key={String(l.STOCK_LEDGER_ID)}>
                <td className={table.nowrap}>{date(l.BUSINESS_DT)}</td>
                <td>
                  {label(STOCK_LEDGER_REASON, l.STOCK_LEDGER_REASON_CD)}
                  {l.ADJUSTMENT_DETAIL_REASON_CD && <div className={styles.muted}>{label(ADJUSTMENT_DETAIL_REASON, l.ADJUSTMENT_DETAIL_REASON_CD)}</div>}
                  {l.DEFECT_REASON_CD && <div className={styles.muted}>{label(DEFECT_REASON, l.DEFECT_REASON_CD)}</div>}
                  {l.REVERSED_STOCK_LEDGER_ID && <div className={styles.muted}>정정 (원장 #{l.REVERSED_STOCK_LEDGER_ID})</div>}
                </td>
                <td className={table.num}>{signed(l.NORMAL_DELTA_QTY)}</td>
                <td className={table.num}>{signed(l.INSPECTION_PENDING_DELTA_QTY)}</td>
                <td className={table.num}>{signed(l.DEFECTIVE_DELTA_QTY)}</td>
                <td className={table.num}>{signed(l.HOLD_DELTA_QTY)}</td>
                <td className={table.nowrap}>
                  {l.SHIPMENT_REQUEST_ID ? (
                    can(me, "DLV_SHIPMENT") ? <Link to={`/shipments/${l.SHIPMENT_REQUEST_ID}`}>출고 요청 #{l.SHIPMENT_REQUEST_ID}</Link> : `출고 요청 #${l.SHIPMENT_REQUEST_ID}`
                  ) : l.STOCK_EXCEPTION_ID ? (
                    <Link to={`/stock-exceptions/${l.STOCK_EXCEPTION_ID}`}>예외 #{l.STOCK_EXCEPTION_ID}</Link>
                  ) : l.SHIPMENT_ID ? (
                    `출고 ${l.SHIPMENT_ID}`
                  ) : (l.TRANSFER_INBOUND_PLAN_ID ?? l.INBOUND_PLAN_ID) ? (
                    <Link to={`/stock-transfers/${l.TRANSFER_INBOUND_PLAN_ID ?? l.INBOUND_PLAN_ID}`}>이동 #{l.TRANSFER_INBOUND_PLAN_ID ?? l.INBOUND_PLAN_ID}</Link>
                  ) : (
                    "-"
                  )}
                </td>
                <td>{l.REASON_NOTE_CN ?? "-"}</td>
                <td className={table.nowrap}>
                  {dateTime(l.CREATED_AT)}
                  <div className={styles.muted}>
                    {l.CREATED_BY_TYPE_CD} {l.CREATED_BY}
                    {l.APPROVED_BY_ADMIN_USER_ID && ` · 승인 ${l.APPROVED_BY_ADMIN_USER_ID}`}
                  </div>
                  {write && DEFECT_KINDS.includes(String(l.STOCK_LEDGER_REASON_CD)) && !l.REVERSED_STOCK_LEDGER_ID && (
                    <button type="button" className={styles.toolSmall} onClick={() => setFix({ id: Number(l.STOCK_LEDGER_ID), qty: Math.abs(Number(l.DEFECTIVE_DELTA_QTY)) })}>정정</button>
                  )}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      {q.hasNextPage && (
        <button type="button" className={styles.tool} disabled={q.isFetchingNextPage} onClick={() => void q.fetchNextPage()}>
          더 보기
        </button>
      )}
      {fix && <DefectCorrectDialog ledgerId={fix.id} nowQty={fix.qty} onClose={() => setFix(null)} onDone={(t) => { setFix(null); onNotice(t); }} />}
    </section>
  );
}
