import { useState } from "react";
import { Link, useParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { can, useMe } from "../../lib/session";
import { errorText } from "../../lib/errors";
import { fetchTransfer, inScope } from "../../lib/stockMoves";
import type { Row } from "../../lib/orders";
import { signed } from "../../lib/stocks";
import { date, dateTime, num } from "../../lib/format";
import {
  ADJUSTMENT_DETAIL_REASON, DELAY_REASON, INBOUND_CLOSE_REASON, INBOUND_PLAN_STATUS, label, STOCK_COMMITMENT_STATUS, STOCK_LEDGER_REASON, STOCK_RELEASE_REASON,
} from "../../config/codes";
import { ArrivalCorrectionDialog, ArrivalDialog, CloseTransferDialog, DispatchTransferDialog, EditDialog, LossDialog, ShortageDialog } from "./TransferDialogs";
import table from "../../components/ui/Table.module.css";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import { Loading } from "../../components/ui/Loading";

// 관리자 06 창고 이동 상세 (설계 관리자_재고_입고_화면.pdf 3쪽, 구현 IM-587 A·IM-589 A): 등록부터 분실 정리까지 단계 구역, 걸린 주문 확보, 원장.
// 등록·수정·출발은 출발 창고 담당, 도착 검수·접수 종료·분실 정리는 도착 창고 담당 (IM-290 A). 담당이 아니면 단추 대신 누가 하는지 보인다.
type Open = "edit" | "dispatch" | "arrive" | "close" | "loss" | "shortage" | null;

export function TransferDetailPage() {
  const { id = "" } = useParams();
  const { data: me } = useMe();
  const [open, setOpen] = useState<Open>(null);
  const [notice, setNotice] = useState("");
  const [fix, setFix] = useState<Row | null>(null);
  const { data, error } = useQuery({ queryKey: ["stockTransfer", id], queryFn: () => fetchTransfer(id) });
  const back = (
    <Link to="/stock-transfers" className={styles.back}>
      ← 창고 이동 목록
    </Link>
  );
  if (!data)
    return (
      <>
        {back}
        {error ? (
          <p className={form.alert} role="alert">
            {errorText(error)}
          </p>
        ) : (
          <Loading />
        )}
      </>
    );

  const t = data.transfer;
  const shipped = Number(t.TRANSFER_SHIPPED_QTY);
  const received = Number(t.RECEIVED_QTY);
  const closed = !!t.CLOSED_AT;
  const undecided = closed ? 0 : Number(t.INSPECTION_PENDING_QTY ?? 0);   // 기다릴지 취소할지 정하지 않은 도착 수량 (STB-109)
  const lossPending = t.LOSS_PENDING_YN === "Y";
  const write = can(me, "INV_STOCK", "WRITE");
  const steps: { no: string; text: string; on: boolean; done: boolean; from: boolean; acts: [string, Open][]; note?: string }[] = [
    { no: "①", text: "등록", on: false, done: true, from: true, acts: !closed && shipped === 0 ? [["계획 수정", "edit"], ["등록 취소", "close"]] : [] },
    { no: "②", text: "출발", on: !closed && shipped === 0, done: shipped > 0, from: true, acts: !closed && shipped === 0 ? [["출발", "dispatch"]] : [] },
    { no: "③", text: "도착 검수", on: !closed && shipped > received, done: shipped > 0 && (closed || received === shipped), from: false, acts: [...(!closed && shipped > received ? [["도착 검수", "arrive"] as [string, Open]] : []), ...(undecided > 0 ? [["부족한 주문 정하기", "shortage"] as [string, Open]] : [])] },
    { no: "④", text: "접수 종료", on: !closed && shipped > 0, done: closed && shipped > 0, from: false, acts: !closed && shipped > 0 ? [["접수 종료", "close"]] : [] },
    {
      no: "⑤", text: "분실 정리", on: lossPending, done: Number(t.TRANSFER_LOST_QTY ?? 0) > 0, from: false, acts: lossPending ? [["분실 정리", "loss"]] : [],
      note: t.QTY_SETTLED_AT && !Number(t.TRANSFER_LOST_QTY) && shipped > 0 ? "모두 도착해 필요 없음" : undefined,
    },
  ];
  const props = { transfer: t, onClose: () => setOpen(null), onDone: (text: string) => (setOpen(null), setNotice(text)) };

  return (
    <>
      {back}
      <div className={styles.head}>
        <h1 className={styles.title}>
          창고 이동 #{t.INBOUND_PLAN_ID}
          <span className={table.badgeStrong}>
            {t.INBOUND_PLAN_STATUS_CD === "PLANNED" ? (shipped > 0 ? "이동 중" : "출발 전") : label(INBOUND_PLAN_STATUS, t.INBOUND_PLAN_STATUS_CD)}
          </span>
          {t.OVERDUE_YN === "Y" && <span className={table.badgeStrong}>기한 지남</span>}
          {undecided > 0 && <span className={table.badgeStrong}>확인 필요 {num(undecided)}장</span>}
          {lossPending && <span className={table.badgeStrong}>분실 정리 대기</span>}
        </h1>
        <p className={styles.sub}>
          <Link to={`/stocks/${inScope(me, t.TO_WAREHOUSE_ID) ? t.TO_STOCK_ID : t.FROM_STOCK_ID}`}>
            {t.STYLE_NM} {t.COLOR_DISPLAY_NM} / {t.SIZE_CD}
          </Link>{" "}
          · SKU {t.SKU_NO} · {t.FROM_WAREHOUSE_NM} → {t.TO_WAREHOUSE_NM}
        </p>
      </div>
      {notice && (
        <p className={form.notice} role="status">
          {notice}
        </p>
      )}
      {undecided > 0 && (
        <p className={form.notice}>
          도착한 {num(undecided)}장은 기다리는 주문을 채우기에 모자라 검수 대기로 두었습니다. 취소된 주문은 없습니다. 나머지가 올 때까지 기다리거나, 부족한 주문을 취소할 수 있습니다.
        </p>
      )}
      <div className={styles.grid}>
        <section className={styles.card} aria-labelledby="sec-step">
          <h2 id="sec-step">이동 작업</h2>
          <ol className={styles.steps}>
            {steps.map((s) => {
              const mine = inScope(me, s.from ? t.FROM_WAREHOUSE_ID : t.TO_WAREHOUSE_ID);
              return (
                <li key={s.no} className={s.done ? styles.stepDone : s.on ? styles.stepOn : undefined}>
                  <span>
                    {s.no} {s.text}
                    {s.done && " ✓"}
                  </span>
                  {write &&
                    mine &&
                    s.acts.map(([text, o]) => (
                      <button key={text} type="button" className={styles.toolSmall} onClick={() => setOpen(o)}>
                        {text}
                      </button>
                    ))}
                  {write && !mine && s.acts.length > 0 && <span className={styles.muted}>{s.from ? t.FROM_WAREHOUSE_NM : t.TO_WAREHOUSE_NM} 담당이 합니다</span>}
                  {s.note && <span className={styles.muted}>{s.note}</span>}
                </li>
              );
            })}
          </ol>
          {!write && <p className={form.small}>재고 조정 권한(쓰기)이 없어 보기만 합니다.</p>}
        </section>
        <section className={styles.card} aria-labelledby="sec-qty">
          <h2 id="sec-qty">수량·일정</h2>
          <dl className={table.dl}>
            <dt>이동 중</dt>
            <dd>
              <b>{num(t.IN_TRANSIT_QTY)}</b> = 출발 {num(shipped)} − 도착 {num(received)}
              {Number(t.TRANSFER_LOST_QTY ?? 0) > 0 && ` − 분실 ${num(t.TRANSFER_LOST_QTY)}`}
            </dd>
            <dt>도착 검수</dt>
            <dd>
              양품 {num(t.INSPECTED_NORMAL_QTY)} · 불량 {num(t.INSPECTED_DEFECTIVE_QTY)}
              {undecided > 0 && ` · 검수 대기 ${num(undecided)}`}
            </dd>
            <dt>예정 수량</dt>
            <dd>
              {num(t.PLANNED_QTY)}
              {Number(t.UNRECEIVED_CANCELED_QTY ?? 0) > 0 && ` (보내지 않고 취소 ${num(t.UNRECEIVED_CANCELED_QTY)})`}
            </dd>
            <dt>도착 예정일</dt>
            <dd>
              {date(t.PLANNED_DT)}
              {t.PLANNED_DT !== t.INITIAL_PLANNED_DT && ` (처음 ${date(t.INITIAL_PLANNED_DT)}, ${label(DELAY_REASON, t.DELAY_REASON_CD)})`}
            </dd>
            <dt>출발 · 도착 확인 기한</dt>
            <dd>
              {dateTime(t.SHIPPED_AT)} · {dateTime(t.TRANSFER_ARRIVAL_DUE_AT)}
            </dd>
            <dt>등록 · 담당</dt>
            <dd>
              {dateTime(t.CREATED_AT)} · {t.OWNER_ADMIN_NM ?? "-"}
            </dd>
            {closed && (
              <>
                <dt>종료</dt>
                <dd>
                  {dateTime(t.CLOSED_AT)} · {label(INBOUND_CLOSE_REASON, t.INBOUND_PLAN_CLOSE_REASON_CD)}
                </dd>
              </>
            )}
          </dl>
        </section>
      </div>

      <section className={styles.block} aria-labelledby="sec-cm">
        <h2 id="sec-cm">함께 넘어온 주문 확보</h2>
        <div className={table.wrap}>
          <table className={table.table}>
            <thead>
              <tr>
                <th>확보</th>
                <th>주문</th>
                <th>상태</th>
                <th className={table.num}>확보</th>
                <th className={table.num}>출고</th>
                <th className={table.num}>해제</th>
                <th className={table.num}>남음</th>
                <th>해제 사유 · 종결</th>
              </tr>
            </thead>
            <tbody>
              {data.commitments.length === 0 && (
                <tr>
                  <td colSpan={8} className={table.empty}>
                    {shipped > 0 ? "이 이동에 실린 주문 확보가 없습니다." : "출발할 때 출발 창고에 할당된 주문이 있으면 함께 넘어갑니다."}
                  </td>
                </tr>
              )}
              {data.commitments.map((c) => (
                <tr key={String(c.STOCK_COMMITMENT_ID)}>
                  <td>#{c.STOCK_COMMITMENT_ID}</td>
                  <td>{c.ORDER_NO && can(me, "ORD_ORDER") ? <Link to={`/orders/${c.ORDER_NO}`}>{c.ORDER_NO}</Link> : (c.ORDER_NO ?? "-")}</td>
                  <td>{label(STOCK_COMMITMENT_STATUS, c.STOCK_COMMITMENT_STATUS_CD)}</td>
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
      </section>

      <section className={styles.block} aria-labelledby="sec-ld">
        <h2 id="sec-ld">원장</h2>
        <div className={table.wrap}>
          <table className={table.table}>
            <thead>
              <tr>
                <th>처리 일시</th>
                <th>창고</th>
                <th>사유</th>
                <th className={table.num}>정상</th>
                <th className={table.num}>검수 대기</th>
                <th className={table.num}>불량</th>
                <th>메모</th>
                <th>처리</th>
              </tr>
            </thead>
            <tbody>
              {data.ledgers.length === 0 && (
                <tr>
                  <td colSpan={8} className={table.empty}>
                    아직 재고가 움직이지 않았습니다.
                  </td>
                </tr>
              )}
              {data.ledgers.map((l) => (
                <tr key={String(l.STOCK_LEDGER_ID)}>
                  <td className={table.nowrap}>{dateTime(l.CREATED_AT)}</td>
                  <td>{l.WAREHOUSE_NM}</td>
                  <td>
                    {label(STOCK_LEDGER_REASON, l.STOCK_LEDGER_REASON_CD)}
                    {l.ADJUSTMENT_DETAIL_REASON_CD && ` (${label(ADJUSTMENT_DETAIL_REASON, l.ADJUSTMENT_DETAIL_REASON_CD)})`}
                    {l.STOCK_EXCEPTION_ID && (
                      <div>
                        <Link to={`/stock-exceptions/${l.STOCK_EXCEPTION_ID}`}>예외 #{l.STOCK_EXCEPTION_ID}</Link>
                      </div>
                    )}
                  </td>
                  <td className={table.num}>{signed(l.NORMAL_DELTA_QTY)}</td>
                  <td className={table.num}>{signed(l.INSPECTION_PENDING_DELTA_QTY)}</td>
                  <td className={table.num}>{signed(l.DEFECTIVE_DELTA_QTY)}</td>
                  <td>{l.REASON_NOTE_CN ?? "-"}</td>
                  <td>
                    {l.ADMIN_NM ?? `${l.CREATED_BY_TYPE_CD} ${l.CREATED_BY}`}
                    {l.APPROVED_BY_ADMIN_USER_ID && <div className={styles.muted}>승인 관리자 {l.APPROVED_BY_ADMIN_USER_ID}</div>}
                    {l.REVERSED_STOCK_LEDGER_ID && <div className={styles.muted}>#{l.REVERSED_STOCK_LEDGER_ID} 되돌림</div>}
                    {l.REPOSTED_FROM_STOCK_LEDGER_ID && <div className={styles.muted}>#{l.REPOSTED_FROM_STOCK_LEDGER_ID} 정정 기록</div>}
                    {write && l.CORRECTABLE_YN === "Y" && !t.QTY_SETTLED_AT && inScope(me, t.TO_WAREHOUSE_ID) && (
                      <div><button type="button" className={form.textLink} onClick={() => setFix(l)}>정정</button></div>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </section>

      {open === "edit" && <EditDialog {...props} />}
      {open === "dispatch" && <DispatchTransferDialog {...props} />}
      {open === "arrive" && <ArrivalDialog {...props} />}
      {open === "close" && <CloseTransferDialog {...props} commitments={data.commitments} />}
      {open === "shortage" && <ShortageDialog {...props} commitments={data.commitments} />}
      {open === "loss" && <LossDialog {...props} />}
      {fix && <ArrivalCorrectionDialog transfer={t} ledger={fix} onClose={() => setFix(null)} onDone={(text) => (setFix(null), setNotice(text))} />}
    </>
  );
}
