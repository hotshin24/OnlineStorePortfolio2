import { useState } from "react";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { LoadingRow } from "../../components/ui/Loading";
import { Pagination } from "../../components/ui/Pagination";
import { label, RATE_TYPE, TRADE_CURRENCY } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { date, dateTime, num } from "../../lib/format";
import { fetchRates, fine, RATE_KEYS, type Rate } from "../../lib/importing";
import { can, useMe } from "../../lib/session";
import { useSearchForm } from "../../lib/useSearchForm";
import { ImportCostTabs } from "../cargo-loss/ImportCostTabs";
import { RateDialog, VerifyRateDialog } from "./ImportDialogs";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 환율 (4차, 30번, IM-1595 A, 태그 트리 관리자화면_4차확장/02 4-8). 손으로 넣고 다른 사람이 확인해야 쓴다
const COLS = 8;

export function ExchangeRatePage() {
  const { data: me } = useMe();
  const sf = useSearchForm(RATE_KEYS, () => ({}));
  const { draft, query, set, go } = sf;
  const [open, setOpen] = useState<{ k: "new" } | { k: "correct" | "verify"; r: Rate } | null>(null);
  const [notice, setNotice] = useState("");
  const { data, error, isFetching, isLoading, refetch } = useQuery({ queryKey: ["exchangeRates", query.toString()], queryFn: () => fetchRates(query), placeholderData: keepPreviousData });
  const wait = useQuery({ queryKey: ["exchangeRates", "WAIT"], queryFn: () => fetchRates(new URLSearchParams("unverifiedOnly=true&size=1")) });
  const write = can(me, "SCM_IMPORT_COST", "WRITE");
  const show = (o: typeof open) => () => { setNotice(""); setOpen(o); };
  const close = { onClose: () => setOpen(null), onDone: (t: string) => { setOpen(null); setNotice(t); } };
  return (
    <>
      <h1 className={styles.title}>환율</h1>
      <ImportCostTabs />
      <p className={form.small}>매매기준율은 외화 발주와 부대비에, 과세환율은 수입신고에 씁니다. 확인 전인 환율은 아무 데도 쓰이지 않습니다.</p>
      {!!wait.data?.totalCnt && <p className={form.notice} role="status">확인을 기다리는 환율이 {num(wait.data.totalCnt)}건 있습니다.</p>}
      <form className={styles.filters} aria-label="환율 검색" onSubmit={sf.submit(refetch)}>
        <SelectField label="통화" value={draft.currencyCd} onChange={(v) => set("currencyCd", v)} empty="전체" list={TRADE_CURRENCY.filter(([c]) => c !== "KRW")} />
        <SelectField label="종류" value={draft.typeCd} onChange={(v) => set("typeCd", v)} empty="전체" list={RATE_TYPE} />
        <label className={form.field}><span>적용일부터</span><input type="date" className={form.control} value={draft.from} onChange={(e) => set("from", e.target.value)} /></label>
        <label className={form.field}><span>적용일까지</span><input type="date" className={form.control} value={draft.to} onChange={(e) => set("to", e.target.value)} /></label>
        <label className={form.check}><input type="checkbox" checked={draft.unverifiedOnly === "true"} onChange={(e) => set("unverifiedOnly", e.target.checked ? "true" : "")} />확인을 기다리는 것만</label>
        <div className={styles.buttons}>
          <button type="submit" className={styles.search} disabled={isFetching}>{isFetching ? "검색 중…" : "검색"}</button>
          <button type="button" className={styles.reset} onClick={sf.reset}>초기화</button>
        </div>
      </form>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {error && data && <p className={form.alert} role="alert">{errorText(error)} 아래는 앞서 읽은 목록입니다.</p>}
      <div className={styles.buttons}>
        <p className={styles.count} role="status">{data && <>목록 <span>{num(data.totalCnt)}</span>건</>}</p>
        {write && <button type="button" className={styles.tool} onClick={show({ k: "new" })}>환율 넣기</button>}
      </div>
      <div className={table.wrap} tabIndex={0} role="region" aria-label="환율 목록">
        <table className={table.table}>
          <thead><tr><th scope="col">적용일</th><th scope="col">통화</th><th scope="col">종류</th><th scope="col" className={table.num}>환율</th><th scope="col">고시일</th><th scope="col">넣은 사람</th><th scope="col">상태</th><th scope="col">처리</th></tr></thead>
          <tbody>
            {isLoading ? <LoadingRow cols={COLS} /> : !data ? <tr><td colSpan={COLS} className={table.empty}><p role="alert">{errorText(error)}</p><button type="button" className={styles.tool} onClick={() => void refetch()}>다시 시도</button></td></tr>
              : data.items.length === 0 ? <tr><td colSpan={COLS} className={table.empty}>조건에 맞는 환율이 없습니다.</td></tr> : data.items.map((r) => {
                const name = `${r.currencyCd} ${date(r.applyStartDt)} ${label(RATE_TYPE, r.exchangeRateTypeCd)}`, mine = r.createdByAdminUserId != null && r.createdByAdminUserId === me?.adminUserId;
                return (
                  <tr key={r.exchangeRateId}>
                    <td className={table.nowrap}>{date(r.applyStartDt)}{r.applyEndDt !== r.applyStartDt && <><br />~ {date(r.applyEndDt)}</>}</td><td>{r.currencyCd}</td><td className={table.nowrap}>{label(RATE_TYPE, r.exchangeRateTypeCd)}</td>
                    <td className={table.num}>{num(r.rateUnitQty)} {r.currencyCd} = {fine(r.exchangeRateVal)}원</td><td className={table.nowrap}>{date(r.rateNoticeDt)}</td><td>{r.createdByNm ?? "-"}<br /><span className={styles.muted}>{dateTime(r.createdAt)}</span></td>
                    <td>{r.stateCd === "IN_USE" ? <>사용 중<br /><span className={styles.muted}>확인 {r.verifiedByNm ?? "-"}</span></> : r.stateCd === "CORRECTED" ? <span className={table.badge}>정정됨</span> : <span className={table.badgeStrong}>확인 전, 쓸 수 없음</span>}{r.correctionReasonCn && <><br /><span className={styles.muted}>정정: {r.correctionReasonCn}</span></>}</td>
                    <td>{!write || r.stateCd === "CORRECTED" ? "-" : (
                      <div className={styles.buttons}>
                        {r.stateCd === "UNVERIFIED" && <button type="button" className={styles.toolSmall} disabled={mine} aria-label={`${name} 확인`} onClick={show({ k: "verify", r })}>확인</button>}
                        <button type="button" className={styles.toolSmall} aria-label={`${name} 정정`} onClick={show({ k: "correct", r })}>정정</button>
                        {r.stateCd === "UNVERIFIED" && mine && <span className={styles.muted}>내가 넣어 다른 사람이 확인해야 함</span>}
                      </div>
                    )}</td>
                  </tr>
                );
              })}
          </tbody>
        </table>
      </div>
      {data && <Pagination page={data.page} size={data.size} total={data.totalCnt} onPage={(p) => go({ page: String(p) })} onSize={(n) => go({ size: String(n), page: "" })} />}
      {open?.k === "new" ? <RateDialog {...close} /> : open?.k === "correct" ? <RateDialog old={open.r} {...close} /> : open?.k === "verify" && <VerifyRateDialog r={open.r} {...close} />}
    </>
  );
}
