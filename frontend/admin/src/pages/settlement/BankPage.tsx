import { useState } from "react";
import { Link } from "react-router";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { MemoField, SelectField } from "../../components/ui/DialogParts";
import { FormDialog } from "../../components/ui/FormDialog";
import { InfoList } from "../../components/ui/InfoList";
import { Loading } from "../../components/ui/Loading";
import { Pagination } from "../../components/ui/Pagination";
import { BANK_DIRECTION, BANK_MATCH_TARGET, label, SETTLEMENT_MATCH_STATUS } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { dateTime, num, won } from "../../lib/format";
import { can, useMe } from "../../lib/session";
import { BANK_KEYS, fetchBank, fetchCandidates, matchBank, unmatchBank, type BankTransaction } from "../../lib/settlementRecon";
import { useSafeAction } from "../../lib/useSafeAction";
import { useSearchForm } from "../../lib/useSearchForm";
import { ActionButtons } from "../purchase-orders/PurchaseOrderDetailPage";
import { ReconTabs } from "./ReconTabs";
import { DataTable, EmptyRow, NotReady, SourceNote } from "./SettlementParts";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 회사 은행 거래 (4차 정산, 30번). 시스템은 돈을 보내지 않고, 은행이 알려 온 입금과 출금을 우리 기록과 맞춘다.
const HEADS = [["일시"], ["회사 계좌"], ["구분"], ["금액", true], ["적요"], ["상대 계좌"], ["이체 번호"], ["맞춘 것"], ["상태"], ["처리"]] as const;
type Open = { k: "match" | "unmatch"; t: BankTransaction };

export function BankPage() {
  const { data: me } = useMe();
  const sf = useSearchForm(BANK_KEYS, () => ({}));
  const { draft, query, set, go } = sf;
  const [open, setOpen] = useState<Open | null>(null);
  const [notice, setNotice] = useState("");
  const { data, error, isFetching, isLoading, refetch } = useQuery({ queryKey: ["bankTransactions", query.toString()], queryFn: () => fetchBank(query), placeholderData: keepPreviousData });
  const show = (k: Open["k"], t: BankTransaction) => () => { setNotice(""); setOpen({ k, t }); };
  const close = { onClose: () => setOpen(null), onDone: (s: string) => { setOpen(null); setNotice(s); } };
  return (
    <>
      <h1 className={styles.title}>대사</h1>
      <ReconTabs />
      {data && <SourceNote data={data} />}
      <form className={styles.filters} aria-label="은행 거래 검색" onSubmit={sf.submit(refetch)}>
        <SelectField label="구분" value={draft.direction} onChange={(v) => set("direction", v)} empty="전체" list={BANK_DIRECTION} />
        <SelectField label="상태" value={draft.match} onChange={(v) => set("match", v)} empty="전체" list={SETTLEMENT_MATCH_STATUS} />
        <label className={form.field}><span>거래일 시작</span><input type="date" className={form.control} value={draft.from} onChange={(e) => set("from", e.target.value)} /></label>
        <label className={form.field}><span>거래일 끝</span><input type="date" className={form.control} value={draft.to} onChange={(e) => set("to", e.target.value)} /></label>
        <div className={styles.checks}><label className={form.check}><input type="checkbox" checked={draft.unidentified === "true"} onChange={(e) => set("unidentified", String(e.target.checked))} />우리 기록이 없는 출금만</label></div>
        <div className={styles.buttons}><button type="submit" className={styles.search} disabled={isFetching}>{isFetching ? "검색 중…" : "검색"}</button><button type="button" className={styles.reset} onClick={sf.reset}>초기화</button></div>
      </form>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {!data ? <NotReady loading={isLoading} error={error} retry={() => void refetch()} /> : (
        <>
          {error && <p className={form.alert} role="alert">{errorText(error)} 아래는 앞서 읽은 목록입니다.</p>}
          <p className={styles.count}>목록 <span>{num(data.totalCnt)}</span>건</p>
          <DataTable label="은행 거래 목록" heads={HEADS}>
            {data.items.length === 0 ? <EmptyRow cols={HEADS.length}>조건에 맞는 거래가 없습니다.</EmptyRow> : data.items.map((t) => (
              <tr key={t.bankTransactionId}>
                <td className={table.nowrap}>{dateTime(t.transactedAt)}</td><td className={table.nowrap}>{t.companyAccountNm}</td><td className={table.nowrap}>{label(BANK_DIRECTION, t.bankDirectionCd)}</td><td className={table.num}>{won(t.transactionAmt)}</td>
                <td>{t.bankSummaryCn ?? "-"}</td><td className={table.nowrap}>{t.counterpartAccountMaskedVal ?? "-"}</td><td className={table.nowrap}>{t.transferReferenceNo ?? "-"}</td>
                <td>{t.bankMatchTargetCd ? <>{label(BANK_MATCH_TARGET, t.bankMatchTargetCd)}<br />{t.supplierPaymentNo && can(me, "SCM_SUPPLIER_PAYMENT") ? <Link to={`/supplier-payments/${t.supplierPaymentNo}`}>{t.matchedText}</Link> : t.matchedText}</> : "-"}</td>
                <td className={table.nowrap}><span className={table.badge}>{label(SETTLEMENT_MATCH_STATUS, t.matchStatusCd)}</span>{t.unidentified && <> <span className={table.badgeStrong}>우리 기록 없음</span></>}</td>
                <td><ActionButtons actions={t.actions} list={[["match", "맞추기", show("match", t)], ["unmatch", "맞춤 풀기", show("unmatch", t)]]} /></td>
              </tr>
            ))}
          </DataTable>
          <Pagination page={data.page} size={data.size} total={data.totalCnt} onPage={(p) => go({ page: String(p) })} onSize={(s) => go({ size: String(s), page: "" })} />
        </>
      )}
      {open?.k === "match" && <MatchDialog t={open.t} {...close} />}
      {open?.k === "unmatch" && <UnmatchDialog t={open.t} {...close} />}
    </>
  );
}

const KEYS = ["bankTransactions", "bankCandidates", "settlementDifferences", "settlementClosing", "supplierPayments", "supplierPayment"];
const summary = (t: BankTransaction): [string, string][] => [["거래", `${dateTime(t.transactedAt)}, ${label(BANK_DIRECTION, t.bankDirectionCd)} ${won(t.transactionAmt)}`], ["적요", t.bankSummaryCn ?? "-"], ["이체 번호", t.transferReferenceNo ?? "-"]];
type Props = { t: BankTransaction; onClose: () => void; onDone: (s: string) => void };

function MatchDialog({ t, onClose, onDone }: Props) {
  const { data, error, refetch } = useQuery({ queryKey: ["bankCandidates", t.bankTransactionId], queryFn: () => fetchCandidates(t.bankTransactionId) });
  const [key, setKey] = useState("");
  const [memo, setMemo] = useState("");
  const m = useSafeAction(KEYS, () => matchBank(t.bankTransactionId, { candidateKey: key, seenMatchStatusCd: t.matchStatusCd, memoCn: memo.trim() }), () => onDone("거래를 맞췄습니다."));
  const picked = data?.find((c) => c.candidateKey === key && !c.blockedReason);
  return (
    <FormDialog id="bank-match" title="거래 맞추기" okText="맞추기" wide ok={!!picked && memo.trim() !== ""} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <InfoList rows={summary(t)} />
      {error ? <p className={form.alert} role="alert">{errorText(error)} <button type="button" className={styles.toolSmall} onClick={() => void refetch()}>다시 시도</button></p> : !data ? <Loading inline /> : (
        <fieldset className={form.fieldset}>
          <legend className={form.legend}>무엇의 {label(BANK_DIRECTION, t.bankDirectionCd)}인가</legend>
          {data.length === 0 && <p>맞을 만한 우리 기록이 없습니다. 대사를 돌리면 차이 건으로 남습니다.</p>}
          {data.map((c) => (
            <div key={c.candidateKey}>
              <label className={form.check}><input type="radio" name="candidate" disabled={!!c.blockedReason} checked={key === c.candidateKey} onChange={() => setKey(c.candidateKey)} />{c.targetNm} {c.targetText}, {won(c.amt)}{c.amt !== t.transactionAmt && ` (거래와 ${won(Math.abs(c.amt - t.transactionAmt))} 다름)`}</label>
              {c.blockedReason && <p className={form.small}>{c.blockedReason}</p>}
            </div>
          ))}
        </fieldset>
      )}
      {picked && picked.amt !== t.transactionAmt && <p className={form.alert}>금액이 달라 지급이나 환불은 끝난 것으로 바뀌지 않습니다. 차이 건으로 남습니다.</p>}
      <MemoField label="맞춘 근거 (필수)" value={memo} onChange={setMemo} maxLength={300} />
    </FormDialog>
  );
}

function UnmatchDialog({ t, onClose, onDone }: Props) {
  const [memo, setMemo] = useState("");
  const m = useSafeAction(KEYS, () => unmatchBank(t.bankTransactionId, { seenMatchStatusCd: t.matchStatusCd, memoCn: memo.trim() }), () => onDone("맞춤을 풀었습니다."));
  return (
    <FormDialog id="bank-unmatch" title="맞춤 풀기" okText="풀기" ok={memo.trim() !== ""} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <InfoList rows={[...summary(t), ["맞춘 것", `${label(BANK_MATCH_TARGET, t.bankMatchTargetCd)} ${t.matchedText ?? ""}`]]} />
      <MemoField label="푸는 까닭 (필수)" value={memo} onChange={setMemo} maxLength={300} />
    </FormDialog>
  );
}
