import { useState } from "react";
import { Link, useParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { can, useMe } from "../../lib/session";
import { errorText } from "../../lib/errors";
import { closeKind, fetchStockException, signed } from "../../lib/stocks";
import { date, dateTime, num } from "../../lib/format";
import { label, RECON_BUCKET, STOCK_EXCEPTION_STATUS, STOCK_EXCEPTION_TYPE } from "../../config/codes";
import { CloseDialog, CorrectionDialog, PickShortageCloseDialog, StocktakeDialog } from "./StockDialogs";
import table from "../../components/ui/Table.module.css";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import { Loading } from "../../components/ui/Loading";

// 관리자 05 재고 예외 상세 (설계 관리자_재고_화면.pdf ⑱~㉑, 구현 IM-581 B·IM-584 A·IM-586 A).
// 유형마다 할 수 있는 처리만 보인다: 현장 발견 = 실사 조정·조정 없음(결품으로 재고를 뺀 예외는 조정 없음 대신 못 찾음 닫기, STB-121 IM-1601 A), 대사 ②③ = 관리자 정정 해제·조정 없음, 대사 ⑥ = 조정 없음, 감시 신호 = 처리 완료.
export function StockExceptionDetailPage() {
  const { id = "" } = useParams();
  const { data: me } = useMe();
  const [open, setOpen] = useState<"adjust" | "correct" | "close" | "missing" | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const { data: e, error } = useQuery({ queryKey: ["stockException", id], queryFn: () => fetchStockException(id) });
  const back = (
    <Link to="/stock-exceptions" className={styles.back}>
      ← 재고 예외 목록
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
  if (!e)
    return (
      <>
        {back}
        <Loading />
      </>
    );
  const type = e.stockExceptionTypeCd;
  const checking = e.stockExceptionStatusCd === "CHECKING";
  const write = can(me, "INV_STOCK", "WRITE");
  const field = type === "FIELD_DISCOVERY";
  const correctable = type === "INTERNAL_RECONCILIATION_COMMITMENT" || type === "INTERNAL_RECONCILIATION_INBOUND_PLAN";
  const kind = closeKind(type);
  const missing = e.pickShortageQty ?? 0;
  const done = (text: string) => {
    setNotice(text);
    setOpen(null);
  };

  return (
    <>
      {back}
      <div className={styles.head}>
        <h1 className={styles.title}>
          재고 예외 #{e.stockExceptionId}
          <span className={checking ? table.badgeStrong : table.badge}>{label(STOCK_EXCEPTION_STATUS, e.stockExceptionStatusCd)}</span>
        </h1>
        <p className={styles.sub}>
          {label(STOCK_EXCEPTION_TYPE, type)} · 감지 {dateTime(e.detectedAt)}
        </p>
      </div>
      {notice && (
        <p className={form.notice} role="status">
          {notice}
        </p>
      )}
      <div className={styles.grid}>
        <section className={styles.card} aria-labelledby="sec-target">
          <h2 id="sec-target">대상 재고 (지금 수량)</h2>
          <dl className={table.dl}>
            <dt>상품</dt>
            <dd>
              {e.targetStockId ? (
                <Link to={`/stocks/${e.targetStockId}`}>
                  {e.styleNm} {e.colorDisplayNm} / {e.sizeCd}
                </Link>
              ) : (
                "-"
              )}
              {e.skuNo && <div className={styles.muted}>SKU {e.skuNo} · 품번 {e.styleNo}</div>}
            </dd>
            <dt>창고</dt>
            <dd>{e.warehouseNm ?? "-"}</dd>
            {e.inboundPlanId && (
              <>
                <dt>창고 이동</dt>
                <dd>
                  <Link to={`/stock-transfers/${e.inboundPlanId}`}>이동 #{e.inboundPlanId}</Link>
                </dd>
              </>
            )}
            <dt>정상 · 불량</dt>
            <dd>
              {num(e.normalQty)} · {num(e.defectiveQty)}
            </dd>
            <dt>예약 · 할당</dt>
            <dd>
              {num(e.reservedQty)} · {num(e.allocatedQty)}
            </dd>
          </dl>
        </section>
        <section className={styles.card} aria-labelledby="sec-diff">
          <h2 id="sec-diff">{e.lastReconciliationRunId ? "대사 차이" : "처리 상태"}</h2>
          <dl className={table.dl}>
            {e.lastReconciliationRunId && (
              <>
                <dt>수량 구분</dt>
                <dd>{label(RECON_BUCKET, e.reconciliationBucketCd)}</dd>
                <dt>처음 찾은 값</dt>
                <dd>
                  장부 {num(e.firstBookQty)} · 확보·원장 합계 {num(e.firstComparedQty)} · 차이 {signed(e.firstDifferenceQty)} (기준일 {date(e.reconciliationDt)})
                </dd>
                <dt>마지막으로 찾은 값</dt>
                <dd>
                  장부 {num(e.lastBookQty)} · 합계 {num(e.lastComparedQty)} · 차이 {signed(e.lastDifferenceQty)}
                  {e.outdated && <div className={styles.muted}>최근 대사에서는 이 차이가 보이지 않습니다.</div>}
                </dd>
              </>
            )}
            {missing > 0 && (
              <>
                <dt>피킹 결품</dt>
                <dd>{num(missing)}장. 결품을 등록할 때 재고에서 이미 뺐습니다.</dd>
              </>
            )}
            <dt>처리</dt>
            <dd>{e.processedAt ? `${dateTime(e.processedAt)} · 관리자 ${e.processedByAdminUserId}` : "아직"}</dd>
          </dl>
        </section>
      </div>

      <section className={styles.block} aria-labelledby="sec-note">
        <h2 id="sec-note">처리 내용</h2>
        <p className={`${styles.lead} ${styles.lines}`}>{e.handlingCn ?? "적힌 내용이 없습니다."}</p>
        {checking && write && (
          <div className={styles.tools}>
            {field && (
              <button type="button" className={styles.ok} onClick={() => setOpen("adjust")}>
                실사 조정
              </button>
            )}
            {correctable && (
              <button type="button" className={styles.ok} onClick={() => setOpen("correct")}>
                관리자 정정 해제
              </button>
            )}
            {missing > 0 ? (
              <button type="button" className={styles.ok} onClick={() => setOpen("missing")}>
                못 찾음, 닫기
              </button>
            ) : (
              <button type="button" className={styles.cancel} onClick={() => setOpen("close")}>
                {kind === "resolve" ? "처리 완료" : "조정 없음"}
              </button>
            )}
          </div>
        )}
        {checking && write && missing > 0 && <p className={form.small}>찾았으면 실사 조정으로 찾은 수량을 늘리고, 끝내 없으면 못 찾음으로 닫습니다.</p>}
        {checking && !write && <p className={form.small}>처리는 재고 조정 권한이 있는 관리자가 합니다.</p>}
      </section>

      {open === "adjust" && <StocktakeDialog exception={e} onClose={() => setOpen(null)} onDone={done} />}
      {open === "correct" && <CorrectionDialog exception={e} onClose={() => setOpen(null)} onDone={done} />}
      {open === "missing" && <PickShortageCloseDialog exception={e} onClose={() => setOpen(null)} onDone={done} />}
      {open === "close" && <CloseDialog exception={e} kind={kind} onClose={() => setOpen(null)} onDone={done} />}
    </>
  );
}
