import { Link } from "react-router";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { Pagination } from "../../components/ui/Pagination";
import { BANK_DIRECTION, BANK_MATCH_TARGET, label, SETTLEMENT_MATCH_STATUS } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { dateTime, num, won } from "../../lib/format";
import { can, useMe } from "../../lib/session";
import { BANK_KEYS, fetchBank } from "../../lib/settlementRecon";
import { useSearchForm } from "../../lib/useSearchForm";
import { ReconTabs } from "./ReconTabs";
import { DataTable, EmptyRow, NotReady, SourceNote } from "./SettlementParts";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 회사 은행 거래 (4차 정산, 30번). 시스템은 돈을 보내지 않고, 은행이 알려 온 입금과 출금을 우리 기록과 맞춘다.
const HEADS = [["일시"], ["회사 계좌"], ["구분"], ["금액", true], ["적요"], ["상대 계좌"], ["이체 번호"], ["맞춘 것"], ["상태"]] as const;

export function BankPage() {
  const { data: me } = useMe();
  const sf = useSearchForm(BANK_KEYS, () => ({}));
  const { draft, query, set, go } = sf;
  const { data, error, isFetching, isLoading, refetch } = useQuery({ queryKey: ["bankTransactions", query.toString()], queryFn: () => fetchBank(query), placeholderData: keepPreviousData });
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
              </tr>
            ))}
          </DataTable>
          <Pagination page={data.page} size={data.size} total={data.totalCnt} onPage={(p) => go({ page: String(p) })} onSize={(s) => go({ size: String(s), page: "" })} />
        </>
      )}
    </>
  );
}

