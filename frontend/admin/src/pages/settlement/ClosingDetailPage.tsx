import { useState } from "react";
import { Link, useParams } from "react-router";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { InfoList } from "../../components/ui/InfoList";
import { LoadingRow } from "../../components/ui/Loading";
import { Pagination } from "../../components/ui/Pagination";
import { SectionCard } from "../../components/ui/SectionCard";
import { COST_BASIS_STATUS, label, SALES_CHANNEL, SETTLEMENT_BALANCE_TYPE, SETTLEMENT_CLOSING_STATUS, TAXATION, VAT_EVIDENCE_TYPE, VAT_LINE_KIND } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { dateTime, num, won } from "../../lib/format";
import { can, useMe } from "../../lib/session";
import { fetchClosing, fetchItemCosts, lastDay, ymText, type ClosingCheck, type ClosingDetail, type ClosingStep } from "../../lib/settlement";
import { ActionButtons } from "../purchase-orders/PurchaseOrderDetailPage";
import { ReopeningPanel } from "./ReopeningPanel";
import { ClosingStepDialog } from "./ClosingDialogs";
import { Cost, DataTable, EmptyRow, NotReady, SourceNote } from "./SettlementParts";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 한 달의 마감 (4차 정산, 30번, IM-1602 A). 한 쪽에 모두 두고, 닫기 전에 볼 것을 맨 위에 둔다.
const LEVEL: Record<ClosingCheck["levelCd"], string> = { CLOSE: "마감 막음", FINALIZE: "결산 확정 막음", MEMO: "까닭 필요", NOTE: "알림", OK: "통과" };
const ORDER: ClosingCheck["levelCd"][] = ["CLOSE", "FINALIZE", "MEMO", "NOTE", "OK"];
const n = true;

const steps = (c: ClosingDetail) => [
  ["가마감", !!c.preClosedAt], ["마감", !!c.closedAt], ["회계 전달", !!c.handedOverAt], ["결산 확정", !!c.finalizedAt],
] as const;

export function ClosingDetailPage() {
  const { ym = "" } = useParams();
  const { data: me } = useMe();
  const { data: c, error, isLoading, refetch } = useQuery({ queryKey: ["settlementClosing", ym], queryFn: () => fetchClosing(ym) });
  const [step, setStep] = useState<ClosingStep | null>(null);
  const [notice, setNotice] = useState("");
  const back = <Link className={styles.back} to="/settlement-closings">월 마감 목록</Link>;
  if (!c) return <>{back}<NotReady loading={isLoading} error={error} retry={() => void refetch()} /></>;
  const open = (s: ClosingStep) => () => { setNotice(""); setStep(s); };
  const at = steps(c).findIndex(([, d]) => !d);
  const checks = [...c.checks].sort((a, b) => ORDER.indexOf(a.levelCd) - ORDER.indexOf(b.levelCd));
  const blocks = checks.filter((x) => x.levelCd === "CLOSE" || x.levelCd === "FINALIZE").length;
  const differences = `${num(c.openDifferenceCnt)}건, ${won(c.openDifferenceAmt)}`;
  return (
    <>
      {back}
      <h1 className={styles.title}>{ymText(c.closingYm)} <span className={table.badge}>{label(SETTLEMENT_CLOSING_STATUS, c.settlementClosingStatusCd)}</span></h1>
      <SourceNote data={c} />
      {c.accountingReviewedYn !== "Y" && <p className={form.alert}><strong>회계 검토 전, 제출 금지</strong>. 임시 계정 기준{c.accountingPolicyVer ? `(${c.accountingPolicyVer})` : ""}으로 만든 자료입니다. 회계 검토가 끝날 때까지 회계에 넘기거나 결산을 확정할 수 없습니다.</p>}
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {error && <p className={form.alert} role="alert">{errorText(error)} 아래는 앞서 읽은 내용입니다.</p>}
      <ol className={styles.steps} aria-label="진행">
        {steps(c).map(([t, d], i) => <li key={t} className={d ? styles.stepDone : i === at ? styles.stepOn : undefined} aria-current={i === at ? "step" : undefined}><span>{i + 1} {t}{d && " ✓"}</span></li>)}
      </ol>
      <SectionCard title="닫기 전에 볼 것">
        <InfoList rows={[
          ["풀리지 않은 대사 차이", c.openDifferenceCnt > 0 && can(me, "SCM_SETTLEMENT_RECONCILIATION") ? <Link to={`/settlement-differences?from=${ym}-01&to=${lastDay(ym)}`}>{differences}</Link> : differences],
          ["확정되지 않은 원가", `모르는 품목 ${num(c.unknownCostItemCnt)}개, 임시 원가로 들어온 입고 ${num(c.provisionalReceiptCnt)}건, 추정한 품목 ${num(c.estimatedCostItemCnt)}개`],
          ["승인 대기", `손실·조정 요청 ${num(c.pendingAdjustmentCnt)}건, 처음 값 ${num(c.pendingOpeningBalanceCnt)}건`],
          ["막는 까닭", blocks > 0 ? <strong>{num(blocks)}개</strong> : "없음"],
        ]} />
        <div className={styles.gapTop}>
          <DataTable label="마감 확인" heads={[["결과"], ["내용"]]}>
            {checks.length === 0 ? <EmptyRow cols={2}>아직 확인하지 않았습니다. 가마감을 계산하면 보입니다.</EmptyRow> : checks.map((x) => (
              <tr key={x.checkCd}><td className={table.nowrap}><span className={x.levelCd === "CLOSE" || x.levelCd === "FINALIZE" ? table.badgeStrong : table.badge}>{LEVEL[x.levelCd]}</span></td><td>{x.messageCn}</td></tr>
            ))}
          </DataTable>
        </div>
        <div className={styles.gapTop}>
          <ActionButtons actions={c.actions} list={[["preClose", "가마감 계산", open("pre-close")], ["close", "마감", open("close")], ["handOver", "회계에 넘김", open("hand-over")], ["cancelClose", "마감 취소", open("cancel-close")], ["finalize", "결산 확정", open("finalize")]]} />
        </div>
        {c.closingNoteCn && <p className={form.notice}>마감하며 남긴 까닭: {c.closingNoteCn}</p>}
        {c.calculatedAt && <p className={form.small}>아래 숫자는 {dateTime(c.calculatedAt)}에 계산했습니다.</p>}
      </SectionCard>

      {!error && <ReopeningPanel key={ym} ym={ym} c={c} />}
      <SectionCard title="매출과 원가">
        <DataTable label="매출과 원가" heads={[["판매 채널"], ["브랜드"], ["과세"], ["판매 금액", n], ["할인", n], ["적립금", n], ["순매출", n], ["부가세", n], ["반품", n], ["매출원가", n], ["운임", n]]}>
          {c.revenues.length === 0 ? <EmptyRow cols={11}>가마감 전이라 계산한 매출이 없습니다.</EmptyRow> : c.revenues.map((r) => (
            <tr key={`${r.salesChannelCd}${r.brandNm}${r.taxationTypeCd}`}>
              <th scope="row" className={table.nowrap}>{label(SALES_CHANNEL, r.salesChannelCd)}</th><td className={table.nowrap}>{r.brandNm}</td><td className={table.nowrap}>{label(TAXATION, r.taxationTypeCd)}</td>
              {[r.salesAmt, r.discountAmt, r.pointAmt, r.netSalesAmt, r.vatAmt, r.returnAmt].map((v, i) => <td key={i} className={table.num}>{won(v)}</td>)}
              <td className={table.num}><Cost n={r.costOfGoodsSoldAmt} />{r.unknownCostItemCnt > 0 && ` 품목 ${num(r.unknownCostItemCnt)}개`}</td><td className={table.num}>{won(r.freightAmt)}</td>
            </tr>
          ))}
        </DataTable>
      </SectionCard>
      <ItemCosts ym={ym} />
      <SectionCard title="잔액">
        <DataTable label="잔액" heads={[["종류"], ["월초", n], ["생김", n], ["되돌아옴", n], ["씀", n], ["출금", n], ["회수", n], ["소멸", n], ["조정", n], ["월말", n], ["장부와 같은지"]]}>
          {c.balances.length === 0 ? <EmptyRow cols={11}>계산한 잔액이 없습니다.</EmptyRow> : c.balances.map((b) => (
            <tr key={b.balanceTypeCd}>
              <th scope="row" className={table.nowrap}>{label(SETTLEMENT_BALANCE_TYPE, b.balanceTypeCd)}</th>
              {[b.openingBalanceAmt, b.earnedAmt, b.restoredAmt, b.usedAmt, b.withdrawnAmt, b.revokedAmt, b.expiredAmt, b.adjustedAmt, b.closingBalanceAmt].map((v, i) => <td key={i} className={table.num}>{won(v)}</td>)}
              <td className={table.nowrap}>{b.ledgerVerifiedAt ? `확인 ${dateTime(b.ledgerVerifiedAt)}` : <span className={table.badgeStrong}>확인 전</span>}</td>
            </tr>
          ))}
        </DataTable>
      </SectionCard>
      <SectionCard title="부가세">
        <p className={form.small}>신고 전에 세무 담당이 확인합니다.</p>
        <DataTable label="부가세" heads={[["증빙"], ["줄"], ["과세"], ["공급가액", n], ["부가세", n], ["건수", n], ["합계에 넣음"]]}>
          {c.vats.length === 0 ? <EmptyRow cols={7}>계산한 부가세가 없습니다.</EmptyRow> : c.vats.map((v) => (
            <tr key={`${v.vatEvidenceTypeCd}${v.vatLineKindCd}${v.taxationTypeCd}`}>
              <th scope="row" className={table.nowrap}>{label(VAT_EVIDENCE_TYPE, v.vatEvidenceTypeCd)}</th><td className={table.nowrap}>{label(VAT_LINE_KIND, v.vatLineKindCd)}</td><td className={table.nowrap}>{label(TAXATION, v.taxationTypeCd)}</td>
              <td className={table.num}>{won(v.supplyAmt)}</td><td className={table.num}>{won(v.vatAmt)}</td><td className={table.num}>{num(v.transactionCnt)}</td><td className={table.nowrap}>{v.includedInTotalYn === "Y" ? "넣음" : "넣지 않음"}</td>
            </tr>
          ))}
        </DataTable>
      </SectionCard>
      <SectionCard title="회계 자료">
        <DataTable label="회계 자료" heads={[["계정"], ["판매 채널"], ["브랜드"], ["적요"], ["차변", n], ["대변", n]]}
          foot={<tr><th scope="row" colSpan={4}>합계{c.debitTotalAmt !== c.creditTotalAmt && <span className={table.badgeStrong}>차변과 대변이 다름</span>}</th><td className={table.num}>{won(c.debitTotalAmt)}</td><td className={table.num}>{won(c.creditTotalAmt)}</td></tr>}>
          {c.journals.length === 0 ? <EmptyRow cols={6}>계산한 회계 자료가 없습니다.</EmptyRow> : c.journals.map((j) => (
            <tr key={j.journalSummaryId}>
              <th scope="row" className={table.nowrap}>{j.accountNm}</th><td className={table.nowrap}>{j.salesChannelCd ? label(SALES_CHANNEL, j.salesChannelCd) : "-"}</td><td className={table.nowrap}>{j.brandNm ?? "-"}</td><td>{j.journalDesc ?? "-"}</td>
              <td className={table.num}>{j.debitCreditCd === "DEBIT" ? won(j.journalAmt) : ""}</td><td className={table.num}>{j.debitCreditCd === "CREDIT" ? won(j.journalAmt) : ""}</td>
            </tr>
          ))}
        </DataTable>
      </SectionCard>
      <SectionCard title="이력">
        <DataTable label="이력" heads={[["일시"], ["상태"], ["처리한 사람"], ["까닭"]]}>
          {c.history.length === 0 ? <EmptyRow cols={4}>이력이 없습니다.</EmptyRow> : c.history.map((h) => (
            <tr key={`${h.changedAt}${h.afterStatusCd}`}><td className={table.nowrap}>{dateTime(h.changedAt)}</td><td className={table.nowrap}>{h.beforeStatusCd && `${label(SETTLEMENT_CLOSING_STATUS, h.beforeStatusCd)} → `}{label(SETTLEMENT_CLOSING_STATUS, h.afterStatusCd)}</td><td className={table.nowrap}>{h.adminNm ?? "배치"}</td><td>{h.reasonCn ?? "-"}</td></tr>
          ))}
        </DataTable>
      </SectionCard>
      {step && <ClosingStepDialog c={c} step={step} onClose={() => setStep(null)} onDone={(t) => { setStep(null); setNotice(t); }} />}
    </>
  );
}

function ItemCosts({ ym }: { ym: string }) {
  const [status, setStatus] = useState("");
  const [page, setPage] = useState(1);
  const [size, setSize] = useState(50);
  const { data, error, isLoading, refetch } = useQuery({ queryKey: ["settlementItemCosts", ym, status, page, size], queryFn: () => fetchItemCosts(ym, status, page, size), placeholderData: keepPreviousData });
  return (
    <SectionCard title="품목 월 원가">
      <div className={styles.countRow}><SelectField label="원가 상태" value={status} onChange={(v) => { setStatus(v); setPage(1); }} empty="전체" list={COST_BASIS_STATUS} /></div>
      {error && <p className={form.alert} role="alert">{errorText(error)} <button type="button" className={styles.toolSmall} onClick={() => void refetch()}>다시 시도</button></p>}
      <DataTable label="품목 월 원가" heads={[["품목"], ["원가 상태"], ["월초 수량", n], ["월초 금액", n], ["입고 수량", n], ["입고 금액", n], ["평균 단가", n], ["판 수량", n], ["매출원가", n], ["월말 수량", n], ["월말 금액", n]]}>
        {isLoading ? <LoadingRow cols={11} /> : !data || data.items.length === 0 ? <EmptyRow cols={11}>{data ? "조건에 맞는 품목이 없습니다." : "읽지 못했습니다."}</EmptyRow> : data.items.map((i) => (
          <tr key={i.itemMonthlyCostId}>
            <th scope="row">{i.itemNm}<br /><span className={styles.muted}>{i.itemNo}</span></th>
            <td>{<span className={i.costBasisStatusCd === "CONFIRMED" ? table.badge : table.badgeStrong}>{label(COST_BASIS_STATUS, i.costBasisStatusCd)}</span>}{i.estimateReasonCn && <><br /><span className={styles.muted}>{i.estimateReasonCn}, 승인 {i.estimateApprovedByAdminNm ?? "대기"}</span></>}</td>
            <td className={table.num}>{num(i.openingQty)}</td><td className={table.num}><Cost n={i.openingAmt} /></td><td className={table.num}>{num(i.inboundQty)}</td><td className={table.num}><Cost n={i.inboundAmt} /></td><td className={table.num}><Cost n={i.averageUnitCostAmt} /></td>
            <td className={table.num}>{num(i.soldQty)}</td><td className={table.num}><Cost n={i.costOfGoodsSoldAmt} /></td><td className={table.num}>{num(i.closingQty)}</td><td className={table.num}><Cost n={i.closingAmt} /></td>
          </tr>
        ))}
      </DataTable>
      {data && <Pagination page={data.page} size={data.size} total={data.totalCnt} onPage={setPage} onSize={(s) => { setSize(s); setPage(1); }} />}
    </SectionCard>
  );
}
