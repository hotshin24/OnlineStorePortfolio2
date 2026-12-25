import { Link } from "react-router";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { LinkTabs } from "../../components/ui/LinkTabs";
import { LoadingRow } from "../../components/ui/Loading";
import { Pagination } from "../../components/ui/Pagination";
import { label, REVIEW_HIDDEN_REASON, REVIEW_REPORT_TARGET, REVIEW_STATUS } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { daysAgo, num, shortDateTime } from "../../lib/format";
import { fetchReviewCounts, fetchReviews, type ReviewRow } from "../../lib/reviews";
import { useSearchForm } from "../../lib/useSearchForm";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 상품평 목록 4개: 전체, 신고 처리, 이의 처리, 권리침해 (22번, 태그 트리 01 3-2~3-4, 8-1). 회원번호와 이름이 없어 열람 사유를 받지 않는다 (IM-1401 A).
type Mode = "all" | "reports" | "objections" | "rights";
const KEYS = ["status", "hiddenReason", "rating", "styleNo", "from", "to", "reportTarget", "page", "size"] as const;
const RATING = ["5", "4", "3", "2", "1"].map((x) => [x, `${x}점`] as const);
const TITLE: Record<Mode, string> = { all: "전체", reports: "신고 처리", objections: "이의 처리", rights: "권리침해" };
const EMPTY: Record<Mode, string> = { all: "조건에 맞는 상품평이 없습니다.", reports: "처리할 신고가 없습니다.", objections: "처리할 이의가 없습니다.", rights: "심사할 권리침해 요청이 없습니다." };
/** 처리할 것만 보는 탭은 쓴 날과 상관없이 오래된 것부터 */
const FIXED: Record<Mode, Record<string, string>> = { all: {}, reports: { reported: "true", sort: "OLDEST_REPORT" }, objections: { objectionPending: "true", sort: "OLDEST_OBJECTION" }, rights: { rightsOpen: "true", sort: "TEMP_MEASURE_END" } };

export function ReviewListPage({ mode }: { mode: Mode }) {
  const sf = useSearchForm(KEYS, (p): Partial<Record<(typeof KEYS)[number], string>> => (mode !== "all" || p.get("from") || p.get("to") || p.get("styleNo") ? {} : { from: daysAgo(30), to: daysAgo(0) }), ["styleNo"]);
  const { draft, query, set, go } = sf;
  const sent = new URLSearchParams(query);
  for (const [k, v] of Object.entries(FIXED[mode])) sent.set(k, v);
  const counts = useQuery({ queryKey: ["reviewCounts"], queryFn: fetchReviewCounts, staleTime: 60_000 });
  const { data, error, isFetching, isLoading, refetch, dataUpdatedAt } = useQuery({ queryKey: ["reviews", mode, sent.toString()], queryFn: () => fetchReviews(sent), placeholderData: keepPreviousData });

  const no = (r: ReviewRow, hash = "") => <Link to={`/reviews/${r.reviewId}${hash}`}>{r.reviewId}</Link>;
  const product = (r: ReviewRow) => <>{r.productName}<div className={styles.muted}>{r.styleNo} · {r.colorName}{r.sizeName && ` / ${r.sizeName}`}</div></>;
  const state = (r: ReviewRow) => <><span className={table.badge}>{label(REVIEW_STATUS, r.status)}</span>{r.hiddenReason && <div className={styles.muted}>{label(REVIEW_HIDDEN_REASON, r.hiddenReason)}</div>}</>;
  const reporters = (r: ReviewRow) => [["글", r.openReports.body], ["사진", r.openReports.media], ["답글", r.openReports.sellerReply]].filter(([, n]) => Number(n) > 0).map(([t, n]) => `${t} ${n}명`).join(" · ");
  const heads: Record<Mode, string[]> = {
    all: ["작성 일시", "번호", "상품", "별점", "본문", "사진", "신고한 회원", "상태"],
    reports: ["가장 오래된 신고", "번호", "상품", "본문", "신고한 회원", "상태"],
    objections: ["이의 일시", "번호", "상품", "숨긴 사람", "상태"],
    rights: ["심사 기한", "번호", "상품", "상태"],
  };
  const cells = (r: ReviewRow) =>
    mode === "all" ? (
      <>
        <td className={table.nowrap}>{shortDateTime(r.createdAt)}{r.editedAt && <div className={styles.muted}>수정됨</div>}</td>
        <td className={table.nowrap}>{no(r)}</td>
        <td>{product(r)}</td>
        <td className={table.num}>{r.rating}</td>
        <td>{r.bodyPreview ?? <span className={styles.muted}>내용 없음</span>}</td>
        <td className={table.num}>{num(r.photoCount)}</td>
        <td className={table.nowrap}>{reporters(r) ? <span className={table.badgeStrong}>{reporters(r)}</span> : "-"}</td>
        <td className={table.nowrap}>{state(r)}</td>
      </>
    ) : mode === "reports" ? (
      <>
        <td className={table.nowrap}>{shortDateTime(r.openReports.oldestAt)}</td>
        <td className={table.nowrap}>{no(r, r.openReports.sellerReply > 0 && r.openReports.body + r.openReports.media === 0 ? "#reply" : "#reports")}</td>
        <td>{product(r)}</td>
        <td>{r.bodyPreview ?? "-"}</td>
        <td className={table.nowrap}>{reporters(r)}</td>
        <td className={table.nowrap}>{state(r)}</td>
      </>
    ) : mode === "rights" ? (
      <>
        <td className={table.nowrap}>{shortDateTime(r.tempMeasureEndAt)}</td>
        <td className={table.nowrap}>{no(r, "#rights")}</td>
        <td>{product(r)}</td>
        <td className={table.nowrap}>{state(r)}</td>
      </>
    ) : (
      <>
        <td className={table.nowrap}>{shortDateTime(r.objection?.at)}</td>
        <td className={table.nowrap}>{no(r, "#moderation")}</td>
        <td>{product(r)}</td>
        <td className={table.nowrap}>{r.objection?.hiddenByAdminName ?? "자동"}</td>
        <td className={table.nowrap}>{state(r)}</td>
      </>
    );

  return (
    <>
      <h1 className={styles.title}>상품평</h1>
      <LinkTabs
        label="상품평 화면"
        tabs={[
          { to: "/reviews", text: "전체" },
          { to: "/reviews/reports", text: "신고 처리", count: counts.data?.reportPending },
          { to: "/reviews/objections", text: "이의 처리", count: counts.data?.objectionPending },
          { to: "/reviews/rights", text: "권리침해", count: counts.data?.rightsOpen },
        ]}
      />
      {mode === "rights" && counts.data && counts.data.tempMeasureOverdue > 0 && <p className={form.alert}>심사 기한이 지난 상품평이 {num(counts.data.tempMeasureOverdue)}건 있습니다. 저절로 공개하거나 지우지 않습니다.</p>}
      {(mode === "all" || mode === "reports") && (
        <form className={styles.filters} onSubmit={sf.submit(refetch)} aria-label="상품평 검색">
          <div className={styles.filterRow}>
            {mode === "reports" ? (
              <SelectField label="신고 대상" value={draft.reportTarget} onChange={(v) => set("reportTarget", v)} list={REVIEW_REPORT_TARGET} empty="전체" />
            ) : (
              <>
                <SelectField label="상태" value={draft.status} onChange={(v) => { set("status", v); if (v !== "HIDDEN" && v !== "DELETED_BY_ADMIN") set("hiddenReason", ""); }} list={REVIEW_STATUS} empty="전체" />
                <SelectField label="숨김 사유" value={draft.hiddenReason} onChange={(v) => set("hiddenReason", v)} list={REVIEW_HIDDEN_REASON} empty="전체" disabled={draft.status !== "HIDDEN" && draft.status !== "DELETED_BY_ADMIN"} />
                <SelectField label="별점" value={draft.rating} onChange={(v) => set("rating", v)} list={RATING} empty="전체" />
                <label className={form.field}>
                  <span>작성 일자</span>
                  <span className={styles.range}>
                    <input type="date" className={form.control} value={draft.from} onChange={(e) => set("from", e.target.value)} aria-label="시작일" />
                    ~
                    <input type="date" className={form.control} value={draft.to} onChange={(e) => set("to", e.target.value)} aria-label="종료일" />
                  </span>
                </label>
              </>
            )}
            <label className={form.field}>
              <span>품번</span>
              <input className={form.control} value={draft.styleNo} onChange={(e) => set("styleNo", e.target.value)} placeholder="MW26FWKN101" />
            </label>
          </div>
          <div className={styles.filterRow}>
            <div className={styles.buttons}>
              <button type="submit" className={styles.search} disabled={isFetching}>{isFetching ? "검색 중…" : "검색"}</button>
              <button type="button" className={styles.reset} onClick={sf.reset}>초기화</button>
            </div>
          </div>
        </form>
      )}
      {error && <p className={form.alert} role="alert">{errorText(error)}</p>}
      {(data || isLoading) && (
        <section aria-label={`상품평 ${TITLE[mode]} 결과`} aria-busy={isFetching}>
          {data && <p className={styles.count}>목록 <b>{num(data.totalCnt)}</b>건 <span>{mode === "all" ? "최신 순" : mode === "rights" ? "기한이 이른 순" : "오래된 순"} · 조회 {new Date(dataUpdatedAt).toLocaleTimeString("ko-KR", { hour12: false })}</span></p>}
          <div className={table.wrap}>
            <table className={table.table}>
              <thead><tr>{heads[mode].map((h) => <th key={h} className={h === "별점" || h === "사진" ? table.num : undefined}>{h}</th>)}</tr></thead>
              <tbody>
                {!data && <LoadingRow cols={heads[mode].length} />}
                {data?.items.length === 0 && <tr><td colSpan={heads[mode].length} className={table.empty}>{EMPTY[mode]}</td></tr>}
                {data?.items.map((r) => <tr key={r.reviewId}>{cells(r)}</tr>)}
              </tbody>
            </table>
          </div>
          {data && <Pagination page={data.page} size={data.size} total={data.totalCnt} onPage={(p) => go({ page: String(p) })} onSize={(s) => go({ size: String(s), page: "" })} />}
        </section>
      )}
    </>
  );
}
