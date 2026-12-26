import { Link } from "react-router";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { LoadingRow } from "../../components/ui/Loading";
import { Pagination } from "../../components/ui/Pagination";
import { label, LOSS_CLAIM_STATUS, LOSS_CLAIM_TYPE } from "../../config/codes";
import { CLAIM_KEYS, fetchClaims } from "../../lib/cargoLoss";
import { errorText } from "../../lib/errors";
import { date, money, num, won } from "../../lib/format";
import { can, useMe } from "../../lib/session";
import { useSearchForm } from "../../lib/useSearchForm";
import { ClaimState, DueNote } from "./CargoLossParts";
import { ImportCostTabs } from "./ImportCostTabs";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 해외 운송 손실 청구 목록 (4차, 30번, IM-1607 A, 태그 트리 관리자화면_4차확장/06)
const COLS = 10;

export function CargoLossListPage() {
  const { data: me } = useMe();
  const sf = useSearchForm(CLAIM_KEYS, () => ({}));
  const { draft, query, set, go } = sf;
  const { data, error, isFetching, isLoading, refetch } = useQuery({ queryKey: ["cargoLossClaims", query.toString()], queryFn: () => fetchClaims(query), placeholderData: keepPreviousData });
  const due = useQuery({ queryKey: ["cargoLossClaims", "DUE"], queryFn: () => fetchClaims(new URLSearchParams("dueWithinDays=7&size=1")), staleTime: 60_000 });
  return (
    <>
      <h1 className={styles.title}>운송 손실 청구</h1>
      <ImportCostTabs />
      <p className={form.small}>배에서 잃은 물건의 보험금, 관세 환급, 운송사 배상을 따라갑니다. 이 화면은 상대에게 아무것도 보내지 않습니다. 직접 청구한 뒤 적으세요.</p>
      {!!due.data?.totalCnt && (
        <p className={form.alert} role="alert">청구 기한이 7일 안이거나 지났는데 아직 내지 않은 청구가 {num(due.data.totalCnt)}건입니다. <Link className={form.textLink} to="/cargo-loss-claims?dueWithinDays=7">기한이 가까운 것만 보기</Link></p>
      )}
      <form className={styles.filters} aria-label="운송 손실 청구 검색" onSubmit={sf.submit(refetch)}>
        <SelectField label="상태" value={draft.status} onChange={(v) => set("status", v)} list={LOSS_CLAIM_STATUS} empty="전체" />
        <SelectField label="유형" value={draft.type} onChange={(v) => set("type", v)} list={LOSS_CLAIM_TYPE} empty="전체" />
        <label className={form.check}><input type="checkbox" checked={draft.dueWithinDays === "7"} onChange={(e) => set("dueWithinDays", e.target.checked ? "7" : "")} />아직 내지 않았고 기한이 7일 안</label>
        <div className={styles.buttons}>
          <button type="submit" className={styles.search} disabled={isFetching}>{isFetching ? "검색 중…" : "검색"}</button>
          <button type="button" className={styles.reset} onClick={sf.reset}>초기화</button>
        </div>
      </form>
      {error && data && <p className={form.alert} role="alert">{errorText(error)} 아래는 앞서 읽은 목록입니다.</p>}
      <div className={styles.buttons}>
        <p className={styles.count} role="status">{data && <>목록 <span>{num(data.totalCnt)}</span>건</>}</p>
        {can(me, "SCM_IMPORT_COST", "WRITE") && <Link className={styles.tool} to="/cargo-loss-claims/new">청구 작성</Link>}
      </div>
      <div className={table.wrap} tabIndex={0} role="region" aria-label="운송 손실 청구 목록">
        <table className={table.table}>
          <thead><tr><th scope="col">청구 번호</th><th scope="col">선적 (B/L)</th><th scope="col">유형</th><th scope="col">상대</th><th scope="col" className={table.num}>청구액</th><th scope="col" className={table.num}>인정</th><th scope="col" className={table.num}>받음</th><th scope="col">청구 기한</th><th scope="col">담당</th><th scope="col">상태</th></tr></thead>
          <tbody>
            {isLoading ? <LoadingRow cols={COLS} /> : !data ? <tr><td colSpan={COLS} className={table.empty}><p role="alert">{errorText(error)}</p><button type="button" className={styles.tool} onClick={() => void refetch()}>다시 시도</button></td></tr>
              : data.items.length === 0 ? <tr><td colSpan={COLS} className={table.empty}>조건에 맞는 청구가 없습니다.</td></tr> : data.items.map((c) => (
                <tr key={c.cargoLossClaimNo}>
                  <td className={table.nowrap}><Link to={`/cargo-loss-claims/${c.cargoLossClaimNo}`}>{c.cargoLossClaimNo}</Link></td>
                  <td className={table.nowrap}>{c.billOfLadingNo}</td><td className={table.nowrap}>{label(LOSS_CLAIM_TYPE, c.lossClaimTypeCd)}</td><td>{c.counterpartyVendorNm}</td>
                  <td className={table.num}>{money(c.claimForeignAmt, c.currencyCd)}{c.currencyCd !== "KRW" && <><br /><span className={styles.muted}>{won(c.claimKrwAmt)}</span></>}</td>
                  <td className={table.num}>{c.acceptedForeignAmt == null ? "답 전" : money(c.acceptedForeignAmt, c.currencyCd)}</td>
                  <td className={table.num}>{money(c.receivedForeignAmt, c.currencyCd)}{c.currencyCd !== "KRW" && c.receivedForeignAmt > 0 && <><br /><span className={styles.muted}>{won(c.receivedKrwAmt)}</span></>}</td>
                  <td className={table.nowrap}>{date(c.claimDueDt)} <DueNote c={c} /></td><td className={table.nowrap}>{c.responsibleAdminNm}</td><td className={table.nowrap}><ClaimState c={c} /></td>
                </tr>
              ))}
          </tbody>
        </table>
      </div>
      {data && <Pagination page={data.page} size={data.size} total={data.totalCnt} onPage={(p) => go({ page: String(p) })} onSize={(s) => go({ size: String(s), page: "" })} />}
    </>
  );
}
