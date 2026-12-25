import { useState } from "react";
import { Link, useNavigate, useParams } from "react-router";
import { useMutation, useQuery } from "@tanstack/react-query";
import { InfoList } from "../../components/ui/InfoList";
import { Loading } from "../../components/ui/Loading";
import { SectionCard } from "../../components/ui/SectionCard";
import { label, RECEIPT_WORK_STATUS } from "../../config/codes";
import { isApiError } from "../../lib/api";
import { errorText } from "../../lib/errors";
import { date, dateTime, num } from "../../lib/format";
import { downloadReceiptFile, fetchReceipt, startInspection, useReceiptAction, type ReceiptLine } from "../../lib/receipts";
import { can, useMe } from "../../lib/session";
import { ActionButtons } from "../purchase-orders/PurchaseOrderDetailPage";
import { CountForm } from "./CountForm";
import { ArriveDialog, CancelWorkDialog, CompleteReceiptDialog, CorrectReceiptDialog, DecideDialog, NotifyDialog } from "./ReceiptDialogs";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 입고 상세 (4차, 30번, 태그 트리 관리자화면/06 4-9)
type Open = { k: "arrive" | "complete" | "cancel" | "correct" | "notify" } | { k: "decide"; line: ReceiptLine; accept: boolean };

export function ReceiptDetailPage() {
  const { receiptNo = "" } = useParams();
  // 번호가 바뀌면(받기로 해서 생긴 새 입고로 갈 때) 쓰던 수량과 안내를 버린다
  return <Receipt key={receiptNo} no={receiptNo} />;
}

function Receipt({ no }: { no: string }) {
  const { data: me } = useMe();
  const navigate = useNavigate();
  const { data: r, error, isLoading, refetch } = useQuery({ queryKey: ["receipt", no], queryFn: () => fetchReceipt(no) });
  const [open, setOpen] = useState<Open | null>(null);
  const [notice, setNotice] = useState("");
  const [created, setCreated] = useState("");
  const start = useReceiptAction(() => startInspection(no), (i) => navigate(`/receipt-inspections/${i.inspectionNo}`));
  const down = useMutation({ mutationFn: (kind: "certificate" | "inspection-notice") => downloadReceiptFile(no, kind) });
  const back = <Link className={styles.back} to="/receipts">입고·검수</Link>;
  if (isLoading) return <Loading />;
  if (!r)
    return (
      <>
        {back}
        <p className={form.alert} role="alert">{isApiError(error) && error.status === 404 ? "입고가 없습니다." : errorText(error)}</p>
        <button type="button" className={styles.tool} onClick={() => void refetch()}>다시 시도</button>
      </>
    );
  const show = (x: Open) => { setNotice(""); setCreated(""); setOpen(x); };
  const close = { r, onClose: () => setOpen(null), onDone: (t: string) => { setOpen(null); setNotice(t); } };
  const canceled = r.workStatusCd === "CANCELED";
  const left = r.lines.reduce((n, l) => n + (l.uninspectedQty ?? 0), 0);
  const at = r.workStatusCd === "WAITING" ? 0 : r.workStatusCd === "IN_PROGRESS" ? 1 : left > 0 ? 2 : 3;
  const pending = r.lines.filter((l) => l.receiptLineHandlingCd === "PENDING"), take = r.lines.filter((l) => l.receiptLineHandlingCd === "RECEIVE");
  const dr = r.deliveryReceipts[0];
  return (
    <>
      {back}
      <h1 className={styles.title}>{r.receiptNo} <span className={table.badge}>{label(RECEIPT_WORK_STATUS, r.workStatusCd)}</span></h1>
      {notice && <p className={form.notice} role="status">{notice} {created && <Link to={`/receipts/${created}`}>{created} 열기</Link>}</p>}
      {error && <p className={form.alert} role="alert">{errorText(error)} 아래는 앞서 읽은 내용입니다.</p>}
      {canceled && <p className={form.notice}>{dateTime(r.canceledAt)}에 취소한 입고입니다. {r.cancelReasonCn}</p>}
      {r.noticeOverdue && <p className={form.alert}>검사 결과를 알려야 하는 기한({dateTime(r.noticeDueAt)})이 지났습니다.</p>}
      <SectionCard title="진행">
        {!canceled && !r.originalReceiptId && (
          <ol className={styles.steps}>
            {["도착", "세기와 입고 완료", "검수", "끝"].map((t, i) => <li key={t} className={i < at || (at === 3 && i === 3) ? styles.stepDone : i === at ? styles.stepOn : undefined} aria-current={i === at ? "step" : undefined}><span>{i + 1} {t}{i < at && " ✓"}</span></li>)}
          </ol>
        )}
        {start.error ? <p className={form.alert} role="alert">{errorText(start.error)}</p> : null}
        <div className={styles.gapTop}>
          <ActionButtons actions={r.actions} list={[
            ["arrive", "도착 적기", () => show({ k: "arrive" })], ["complete", "입고 완료", () => show({ k: "complete" })], ["cancel", "입고 취소", () => show({ k: "cancel" })],
            ["startInspection", start.isPending ? "시작하는 중…" : "검수 시작", () => start.mutate(undefined)], ["notifyResult", "검사 결과 통지 적기", () => show({ k: "notify" })], ["correct", "입고 정정", () => show({ k: "correct" })],
          ]} />
        </div>
      </SectionCard>
      <SectionCard title="도착">
        <InfoList rows={[
          ["창고", r.warehouseNm], ["도착", r.arrivedAt ? dateTime(r.arrivedAt) : `예정 ${date(r.expectedArrivalDt)}`], ["상자 수", num(r.arrivedBoxCnt)], ["송장번호", r.incomingWaybillNo ?? "-"], ["담당", r.responsibleAdminNm ?? "-"], ["입고 완료", dateTime(r.completedAt)],
        ]} />
      </SectionCard>
      <SectionCard title="수량">
        {"count" in r.actions && r.actions.count === null ? <CountForm key={r.rowVer} r={r} onDone={(t) => { setNotice(t); setCreated(""); }} /> : (
          <div className={table.wrap} tabIndex={0} role="region" aria-label="받은 상품">
            <table className={table.table}>
              <thead><tr><th scope="col">상품</th><th scope="col">SKU</th><th scope="col">발주</th>{["예정", "센 수량", "받은 수량", "검수 정상", "검수 불량", "검수 남음"].map((t) => <th key={t} scope="col" className={table.num}>{t}</th>)}</tr></thead>
              <tbody>
                {take.map((l) => (
                  <tr key={l.receiptLineId}>
                    <th scope="row">{l.styleNm} <span className={styles.muted}>{l.colorNm} / {l.sizeCd}</span></th><td className={table.nowrap}>{l.skuNo}</td>
                    <td className={table.nowrap}>{l.purchaseOrderNo && can(me, "SCM_PURCHASE_ORDER") ? <Link to={`/purchase-orders/${l.purchaseOrderNo}`}>{l.purchaseOrderNo}</Link> : l.purchaseOrderNo ?? "-"}</td>
                    {[l.plannedQty, l.countedQty, l.currentReceivedQty ?? l.receivedQty, l.normalQty, l.defectiveQty, l.uninspectedQty].map((n, i) => <td key={i} className={table.num}>{num(n)}</td>)}
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
        {take.some((l) => l.currentReceivedQty != null && l.currentReceivedQty !== l.receivedQty) && <p className={form.small}>받은 수량은 정정을 반영한 지금 값입니다.</p>}
      </SectionCard>
      {pending.length > 0 && (
        <SectionCard title="처리 대기">
          <p className={form.small}>예정보다 많이 왔거나 예정에 없는 물건입니다. 정하기 전에는 재고에 들어가지 않습니다. 받을지는 입고를 완료한 뒤 발주 권한이 있는 사람이 정합니다.</p>
          {pending.map((l) => (
            <article key={l.receiptLineId} className={styles.gapTop} aria-label={`처리 대기 ${l.skuNo}`}>
              <InfoList rows={[
                ["상품", `${l.styleNm} ${l.colorNm} / ${l.sizeCd} (${l.skuNo})`], ["수량", `${num(l.countedQty)}개`], ["까닭", l.inboundPlanId == null ? "예정에 없는 상품" : "예정보다 많이 옴"],
                ["정한 일", l.decidedAt ? `${dateTime(l.decidedAt)}, ${l.decidedByAdminNm ?? "-"}` : "아직 정하지 않음"],
              ]} />
              {l.actions && <ActionButtons actions={l.actions} list={[["accept", "받기", () => show({ k: "decide", line: l, accept: true })], ["returnGoods", "돌려보내기", () => show({ k: "decide", line: l, accept: false })]]} />}
              {l.actions?.accept && l.purchaseOrderNo && <Link className={form.textLink} to={`/purchase-orders/${l.purchaseOrderNo}`}>발주에서 변경 요청하기</Link>}
            </article>
          ))}
        </SectionCard>
      )}
      <SectionCard title="검수">
        <div className={table.wrap} tabIndex={0} role="region" aria-label="이 입고의 검수">
          <table className={table.table}>
            <thead><tr><th scope="col">검수 번호</th><th scope="col">상태</th><th scope="col">완료 일시</th><th scope="col" className={table.num}>정상</th><th scope="col" className={table.num}>불량</th></tr></thead>
            <tbody>
              {r.inspections.length === 0 && <tr><td colSpan={5} className={table.empty}>검수가 없습니다.</td></tr>}
              {r.inspections.map((i) => (
                <tr key={i.inspectionNo}>
                  <td className={table.nowrap}><Link to={`/receipt-inspections/${i.inspectionNo}`}>{i.inspectionNo}</Link>{i.originalReceiptInspectionId != null && <span className={table.badge}>정정</span>}</td>
                  <td className={table.nowrap}>{label(RECEIPT_WORK_STATUS, i.workStatusCd)}</td><td className={table.nowrap}>{dateTime(i.completedAt)}</td><td className={table.num}>{num(i.normalQty)}</td><td className={table.num}>{num(i.defectiveQty)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </SectionCard>
      {dr && (
        <SectionCard title="수령증명서와 검사 결과 통지">
          {down.error && <p className={form.alert} role="alert">{errorText(down.error)}</p>}
          <InfoList rows={[
            ["수령증명서", <>{dr.receiptCertificateIssuedAt ? dateTime(dr.receiptCertificateIssuedAt) : "발급하지 않음"} {!!dr.hasCertificate && <button type="button" className={styles.toolSmall} disabled={down.isPending} onClick={() => down.mutate("certificate")}>수령증명서 받기</button>}</>],
            ["검사 결과", dr.inspectionCompletedDt ? `${date(dr.inspectionCompletedDt)} 완료` : "검수 전"],
            ["통지", <>{dr.inspectionNotifiedAt ? dateTime(dr.inspectionNotifiedAt) : "알리지 않음"} {!!dr.hasNotice && <button type="button" className={styles.toolSmall} disabled={down.isPending} onClick={() => down.mutate("inspection-notice")}>통지서 받기</button>}</>],
            ...(r.noticeDueAt ? [["통지 기한", dateTime(r.noticeDueAt)] as [string, string]] : []),
          ]} />
        </SectionCard>
      )}
      {r.corrections.length > 0 && (
        <SectionCard title="정정">
          <ul>{r.corrections.map((c) => <li key={c.receiptNo}><Link to={`/receipts/${c.receiptNo}`}>{c.receiptNo}</Link> {dateTime(c.completedAt)}</li>)}</ul>
        </SectionCard>
      )}
      {open?.k === "arrive" && <ArriveDialog {...close} />}
      {open?.k === "complete" && <CompleteReceiptDialog {...close} />}
      {open?.k === "cancel" && <CancelWorkDialog {...close} />}
      {open?.k === "correct" && <CorrectReceiptDialog {...close} />}
      {open?.k === "notify" && <NotifyDialog {...close} />}
      {open?.k === "decide" && <DecideDialog line={open.line} accept={open.accept} onClose={() => setOpen(null)} onDone={(t, c) => { setOpen(null); setNotice(t); setCreated(c ?? ""); }} />}
    </>
  );
}
