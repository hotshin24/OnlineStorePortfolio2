import { useState } from "react";
import { Link, useLocation, useParams } from "react-router";
import { useMutation, useQuery } from "@tanstack/react-query";
import { InfoList } from "../../components/ui/InfoList";
import { Loading } from "../../components/ui/Loading";
import { SectionCard } from "../../components/ui/SectionCard";
import { label, LOSS_CLAIM_STATUS, LOSS_CLAIM_TYPE, LOSS_EVIDENCE_KIND } from "../../config/codes";
import { isApiError } from "../../lib/api";
import { allReceived, downloadClaimEvidence, fetchClaim, fetchShipment, type ClaimAction } from "../../lib/cargoLoss";
import { errorText } from "../../lib/errors";
import { date, dateTime, money, num, won } from "../../lib/format";
import { DecisionDialog, EvidenceDialog, StepDialog, SubmitDialog, type Simple } from "./CargoLossDialogs";
import { ClaimState, DueNote, ReceivedNote } from "./CargoLossParts";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 해외 운송 손실 청구 상세 (4차, 30번, IM-1607 A, 태그 트리 관리자화면_4차확장/06)
type Open = Simple | "submit" | "decide" | "addEvidence";
const STEPS = ["작성", "승인", "청구", "답 받음", "받음"];
const BUTTONS: [Exclude<Open, "addEvidence">, string][] = [["request", "승인 요청"], ["withdraw", "요청 거두기"], ["approve", "승인"], ["reject", "돌려보내기"], ["submit", "청구한 것으로 적기"], ["decide", "답 적기"], ["cancel", "청구 취소"]];

export function CargoLossDetailPage() {
  const { claimNo = "" } = useParams();
  const [notice, setNotice] = useState((useLocation().state as { notice?: string } | null)?.notice ?? "");
  const [open, setOpen] = useState<Open | null>(null);
  const { data: c, error, isLoading, refetch } = useQuery({ queryKey: ["cargoLossClaim", claimNo], queryFn: () => fetchClaim(claimNo) });
  const ship = useQuery({ queryKey: ["cargoShipment", c?.cargoShipmentId], queryFn: () => fetchShipment(c!.cargoShipmentId), enabled: !!c });
  const file = useMutation({ mutationFn: (sn: number) => downloadClaimEvidence(claimNo, sn) });
  const back = <Link className={styles.back} to="/cargo-loss-claims">운송 손실 청구 목록</Link>;
  if (isLoading) return <Loading />;
  if (!c)
    return (
      <>
        {back}
        <p className={form.alert} role="alert">{isApiError(error) && error.status === 404 ? "운송 손실 청구가 없습니다." : errorText(error)}</p>
        <button type="button" className={styles.tool} onClick={() => void refetch()}>다시 시도</button>
      </>
    );
  const st = c.lossClaimStatusCd, cur = c.currencyCd, ended = st === "CANCELED" || st === "CLOSED_SHORT";
  const at = st === "DRAFT" ? (c.approvedAt ? 2 : c.requestedAt ? 1 : 0) : st === "SUBMITTED" ? 3 : st === "RECEIVED" ? 5 : 4;
  const may = (a: ClaimAction) => c.actions[a] === true;
  const show = (o: Open) => () => { setNotice(""); setOpen(o); };
  const close = { c, onClose: () => setOpen(null), onDone: (t: string) => { setOpen(null); setNotice(t); } };
  const product = (id: number) => ship.data?.items.find((i) => i.cargoShipmentItemId === id);
  return (
    <>
      {back}
      <h1 className={styles.title}>{c.cargoLossClaimNo} <ClaimState c={c} /> <DueNote c={c} /></h1>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {error && <p className={form.alert} role="alert">{errorText(error)} 아래는 앞서 읽은 내용입니다.</p>}
      {ended && <p className={form.notice}>{st === "CANCELED" ? "취소한 청구입니다." : "덜 받고 끝낸 청구입니다."} {c.closeReasonCn}</p>}
      <SectionCard title="진행">
        {!ended && <ol className={styles.steps}>{STEPS.map((t, i) => <li key={t} className={i < at ? styles.stepDone : i === at ? styles.stepOn : undefined} aria-current={i === at ? "step" : undefined}><span>{i + 1} {t}{i < at && " ✓"}</span></li>)}</ol>}
        <div className={styles.gapTop}>
          {st === "DRAFT" && !c.requestedAt && c.evidences.length === 0 && <p className={form.small}>증빙을 하나 이상 올려야 승인을 요청할 수 있습니다.</p>}
          {st === "DRAFT" && c.requestedAt && !c.approvedAt && c.requestedByMe && <p className={form.small}>내가 요청한 청구라 승인은 다른 사람이 해야 합니다.</p>}
          {(st === "DECIDED" || st === "PARTIALLY_RECEIVED") && <p className={form.small}>들어온 돈은 정산을 연 뒤에 이 화면에서 적을 수 있습니다. 그때까지 은행 확인서를 보관하세요.</p>}
          <div className={styles.buttons}>
            {may("change") && <Link className={styles.tool} to={`/cargo-loss-claims/${c.cargoLossClaimNo}/edit`}>내용 고치기</Link>}
            {BUTTONS.filter(([a]) => may(a)).map(([a, t]) => <button key={a} type="button" className={styles.tool} onClick={show(a)}>{t}</button>)}
          </div>
        </div>
      </SectionCard>
      <SectionCard title="금액">
        <InfoList rows={[
          ["청구", cur === "KRW" ? won(c.claimForeignAmt) : `${money(c.claimForeignAmt, cur)} × ${num(c.claimExchangeRateVal)} = ${won(c.claimKrwAmt)}`],
          ["인정", c.acceptedForeignAmt == null ? "아직 답을 받지 못함" : `${money(c.acceptedForeignAmt, cur)}${c.decisionReasonCn ? ` (${c.decisionReasonCn})` : ""}`],
          ["받음", c.receivedForeignAmt > 0 ? `${money(c.receivedForeignAmt, cur)}${cur === "KRW" ? "" : ` = ${won(c.receivedKrwAmt)}`}` : "아직 없음"],
          ...(c.acceptedForeignAmt == null ? [] : [["받을 돈이 남음", money(Math.round((c.acceptedForeignAmt - c.receivedForeignAmt) * 100) / 100, cur)] as [string, string]]),
        ]} />
      </SectionCard>
      <SectionCard title="잃은 상품">
        {ship.error && <p className={form.alert} role="alert">상품 이름을 읽지 못했습니다. {errorText(ship.error)}</p>}
        <ReceivedNote items={c.items} />
        <div className={table.wrap} tabIndex={0} role="region" aria-label="잃은 상품">
          <table className={table.table}>
            <thead><tr><th scope="col">상품</th><th scope="col">SKU</th><th scope="col">발주 번호</th><th scope="col" className={table.num}>실은 수량</th><th scope="col" className={table.num}>받은 수량</th><th scope="col" className={table.num}>잃은 수량</th><th scope="col" className={table.num}>청구액</th></tr></thead>
            <tbody>{c.items.map((i) => { const p = product(i.cargoShipmentItemId); return <tr key={i.cargoShipmentItemId}><th scope="row">{p ? `${p.styleNm} ${p.colorNm} / ${p.sizeCd}` : ship.isLoading ? "읽는 중…" : `선적 상품 #${i.cargoShipmentItemId}`}</th><td className={table.nowrap}>{p?.skuNo ?? "-"}</td><td className={table.nowrap}>{p?.purchaseOrderNo ?? "-"}</td><td className={table.num}>{num(i.shippedQty ?? p?.shippedQty)}</td><td className={table.num}>{num(i.planReceivedQty)}{allReceived(i) && <> <span className={table.badgeStrong}>모두 받음</span></>}</td><td className={table.num}>{num(i.lostQty)}</td><td className={table.num}>{money(i.claimForeignAmt, cur)}</td></tr>; })}</tbody>
          </table>
        </div>
      </SectionCard>
      {c.otherClaims.length > 0 && (
        <SectionCard title="같은 배의 다른 청구">
          <div className={table.wrap} tabIndex={0} role="region" aria-label="같은 배의 다른 청구">
            <table className={table.table}>
              <thead><tr><th scope="col">청구 번호</th><th scope="col">유형</th><th scope="col">상태</th><th scope="col" className={table.num}>청구액</th><th scope="col" className={table.num}>받음</th></tr></thead>
              <tbody>{c.otherClaims.map((o) => <tr key={o.cargoLossClaimNo}><td className={table.nowrap}><Link to={`/cargo-loss-claims/${o.cargoLossClaimNo}`}>{o.cargoLossClaimNo}</Link></td><td>{label(LOSS_CLAIM_TYPE, o.lossClaimTypeCd)}</td><td>{label(LOSS_CLAIM_STATUS, o.lossClaimStatusCd)}</td><td className={table.num}>{money(o.claimForeignAmt, o.currencyCd)}</td><td className={table.num}>{money(o.receivedForeignAmt, o.currencyCd)}</td></tr>)}</tbody>
            </table>
          </div>
          <p className={form.small}>유형이 다르면 같은 물건도 함께 청구할 수 있습니다. 두 곳에서 받은 합이 손실보다 큰지 확인하세요.</p>
        </SectionCard>
      )}
      <SectionCard title="증빙" tools={may("addEvidence") && <button type="button" className={styles.toolSmall} onClick={show("addEvidence")}>증빙 올리기</button>}>
        {file.error && <p className={form.alert} role="alert">{errorText(file.error)}</p>}
        <div className={table.wrap} tabIndex={0} role="region" aria-label="증빙">
          <table className={table.table}>
            <thead><tr><th scope="col">종류</th><th scope="col">올린 일시</th><th scope="col">파일</th></tr></thead>
            <tbody>{c.evidences.length === 0 ? <tr><td colSpan={3} className={table.empty}>올린 증빙이 없습니다.</td></tr> : c.evidences.map((e) => <tr key={e.sn}><th scope="row">{label(LOSS_EVIDENCE_KIND, e.kind)}</th><td className={table.nowrap}>{dateTime(e.uploadedAt)}</td><td><button type="button" className={styles.toolSmall} disabled={file.isPending} aria-label={`증빙 ${e.sn} PDF 받기`} onClick={() => file.mutate(e.sn)}>PDF 받기</button></td></tr>)}</tbody>
          </table>
        </div>
      </SectionCard>
      <SectionCard title="내용">
        <InfoList rows={[
          ["선적 (B/L)", c.billOfLadingNo], ["유형", label(LOSS_CLAIM_TYPE, c.lossClaimTypeCd)], ["상대", c.counterpartyVendorNm], ["상대의 접수 번호", c.counterpartyClaimNo ?? "-"], ["손실을 확인한 날", date(c.lossConfirmedDt)],
          ["청구 기한", `${date(c.claimDueDt)}, 근거: ${c.claimDueBasisCn}`], ["청구한 날", date(c.submittedDt)], ["답을 받은 날", date(c.decidedDt)], ["담당", c.responsibleAdminNm],
        ]} />
      </SectionCard>
      <SectionCard title="결재">
        <InfoList rows={[["승인 요청", c.requestedAt ? `${c.requestedByAdminNm}, ${dateTime(c.requestedAt)}` : "-"], ["승인", c.approvedAt ? `${c.approvedByAdminNm}, ${dateTime(c.approvedAt)}` : "-"]]} />
      </SectionCard>
      {open === "submit" ? <SubmitDialog {...close} /> : open === "decide" ? <DecisionDialog {...close} /> : open === "addEvidence" ? <EvidenceDialog {...close} /> : open && <StepDialog key={open} step={open} name={(id) => { const p = product(id); return p ? `${p.styleNm} ${p.colorNm} / ${p.sizeCd}` : `선적 상품 #${id}`; }} {...close} />}
    </>
  );
}
