import { Link } from "react-router";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { AccessReasonBar } from "../../components/ui/AccessReasonBar";
import { SelectField } from "../../components/ui/DialogParts";
import { LoadingRow } from "../../components/ui/Loading";
import { Pagination } from "../../components/ui/Pagination";
import { INQUIRY_STATUS, INQUIRY_TYPE, INQUIRY_WRITER, label } from "../../config/codes";
import { reasonReady, useAccessReason } from "../../lib/accessReason";
import { errorText } from "../../lib/errors";
import { num, shortDateTime } from "../../lib/format";
import { fetchInquiries, useInquiryCounts } from "../../lib/inquiries";
import { useSearchForm } from "../../lib/useSearchForm";
import { InquiryTabs } from "./InquiryTabs";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";
import own from "./Inquiries.module.css";

// 1:1 문의 목록 (22번, 태그 트리 09 2-2). 처음에는 답할 것만 답변 목표가 이른 순으로. 목표가 지났는지는 서버 값이다.
const KEYS = ["view", "status", "type", "inquiryNo", "memberNo", "orderNo", "from", "to", "sort", "page", "size"] as const;
const HEADS = ["답변 목표", "문의 번호", "유형", "제목", "상태", "마지막 글", "회원번호", "주문번호", "담당"];
const SORT = [["", "답변 목표 이른 순"], ["NEW", "최신순"], ["LAST_MESSAGE", "마지막 글이 오래된 순"]] as const;
const VIEWS = [["", "답할 문의", "open"], ["unassigned", "담당 없음", "unassigned"], ["mine", "내 문의", "mine"], ["overdue", "목표 지남", "overdue"], ["all", "모든 문의", null]] as const;

/** 주소의 보기를 서버 조건으로. 상태를 고르거나 번호로 찾으면 "답할 것만"은 걸지 않는다 */
function toServer(q: URLSearchParams): URLSearchParams {
  const p = new URLSearchParams(q), view = p.get("view") ?? "";
  p.delete("view");
  if (view !== "all" && !["status", "inquiryNo", "memberNo", "orderNo"].some((k) => p.get(k))) p.set("openOnly", "true");
  if (view === "unassigned" || view === "mine" || view === "overdue") p.set(view, "true");
  return p;
}

export function InquiryListPage() {
  const reason = useAccessReason();
  const ready = reasonReady(reason);
  const counts = useInquiryCounts();
  const sf = useSearchForm(KEYS, () => ({}), ["inquiryNo", "memberNo", "orderNo"]);
  const { draft, query, set, go } = sf;
  const { data, error, isFetching, isLoading, refetch, dataUpdatedAt } = useQuery({
    queryKey: ["inquiries", query.toString(), reason?.code, reason?.desc], queryFn: () => fetchInquiries(toServer(query), reason!), enabled: ready, placeholderData: keepPreviousData,
  });
  const text = (k: "inquiryNo" | "memberNo" | "orderNo", name: string) => (
    <label className={form.field}><span>{name}</span><input className={form.control} value={draft[k]} autoComplete="off" onChange={(e) => set(k, e.target.value)} /></label>
  );

  return (
    <>
      <div className={`${styles.head} ${styles.pageHead}`}>
        <h1 className={styles.title}>고객센터</h1>
        <AccessReasonBar />
      </div>
      <InquiryTabs />
      <div className={own.views} role="group" aria-label="보기">
        {VIEWS.map(([k, name, count]) => (
          <button key={k} type="button" className={own.view} aria-pressed={(query.get("view") ?? "") === k} onClick={() => go({ view: k, page: "" })}>
            {name}{count && counts && <b>{num(counts[count])}</b>}
          </button>
        ))}
      </div>
      <form className={styles.filters} onSubmit={sf.submit(refetch)} aria-label="문의 검색">
        <div className={styles.filterRow}>
          <SelectField label="상태" value={draft.status} onChange={(v) => set("status", v)} list={INQUIRY_STATUS} empty="전체" />
          <SelectField label="유형" value={draft.type} onChange={(v) => set("type", v)} list={INQUIRY_TYPE} empty="전체" />
          {text("inquiryNo", "문의 번호")}
          {text("memberNo", "회원번호")}
          {text("orderNo", "주문번호")}
          <label className={form.field}>
            <span>접수일</span>
            <span className={styles.range}>
              <input type="date" className={form.control} value={draft.from} onChange={(e) => set("from", e.target.value)} aria-label="시작일" />
              ~
              <input type="date" className={form.control} value={draft.to} onChange={(e) => set("to", e.target.value)} aria-label="종료일" />
            </span>
          </label>
          <SelectField label="정렬" value={draft.sort} onChange={(v) => set("sort", v)} list={SORT} />
          <div className={styles.buttons}>
            <button type="submit" className={styles.search} disabled={!ready || isFetching}>{isFetching ? "검색 중…" : "검색"}</button>
            <button type="button" className={styles.reset} onClick={sf.reset}>초기화</button>
          </div>
        </div>
      </form>
      {!ready && <p className={form.small}>열람 사유를 고르면 목록이 보입니다.</p>}
      {error && <p className={form.alert} role="alert">{errorText(error)}</p>}
      {ready && (data || isLoading) && (
        <section aria-label="문의 결과" aria-busy={isFetching}>
          {data && <p className={styles.count}>목록 <b>{num(data.totalCnt)}</b>건 <span>조회 {new Date(dataUpdatedAt).toLocaleTimeString("ko-KR", { hour12: false })}</span></p>}
          <div className={table.wrap} tabIndex={0} role="region" aria-label="문의 목록">
            <table className={table.table}>
              <thead><tr>{HEADS.map((h) => <th key={h}>{h}</th>)}</tr></thead>
              <tbody>
                {!data && <LoadingRow cols={HEADS.length} />}
                {data?.items.length === 0 && <tr><td colSpan={HEADS.length} className={table.empty}>조건에 맞는 문의가 없습니다.</td></tr>}
                {data?.items.map((r) => (
                  <tr key={r.inquiryId}>
                    <td className={table.nowrap}>{r.overdue && <span className={table.badgeStrong}>지남</span>}{r.dueAt ? shortDateTime(r.dueAt) : "-"}</td>
                    <td className={table.nowrap}><Link to={`/inquiries/${r.inquiryId}`}>{r.inquiryNo}</Link>{r.abuse && <> <span className={table.badge}>악성 표시</span></>}</td>
                    <td className={table.nowrap}>{label(INQUIRY_TYPE, r.type)}</td>
                    <td className={own.title}>{r.title}</td>
                    <td className={table.nowrap}><span className={table.badge}>{label(INQUIRY_STATUS, r.status)}</span>{r.autoCloseHeld && <span className={table.badge}>자동 종료 보류</span>}</td>
                    <td className={table.nowrap}>{shortDateTime(r.lastMessageAt)}<div className={styles.muted}>{label(INQUIRY_WRITER, r.lastMessageWriter)}</div></td>
                    <td className={table.nowrap}>{r.memberNo ?? "-"}</td>
                    <td className={table.nowrap}>{r.orderNo ?? "-"}</td>
                    <td className={table.nowrap}>{r.assignedAdminName ?? "없음"}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          {data && <Pagination page={data.page} size={data.size} total={data.totalCnt} onPage={(x) => go({ page: String(x) })} onSize={(s) => go({ size: String(s), page: "" })} />}
        </section>
      )}
    </>
  );
}
