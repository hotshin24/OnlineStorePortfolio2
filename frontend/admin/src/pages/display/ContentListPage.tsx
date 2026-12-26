import { Link, useLocation } from "react-router";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { LoadingRow } from "../../components/ui/Loading";
import { Pagination } from "../../components/ui/Pagination";
import { CONTENT_TYPE, CONTENT_USAGE, DISPLAY_STATUS, label } from "../../config/codes";
import type { ContentRow } from "../../lib/contents";
import { fetchDisplays } from "../../lib/display";
import { errorText } from "../../lib/errors";
import { date, num, shortDateTime } from "../../lib/format";
import { mediaSrc } from "../../lib/products";
import { can, useMe } from "../../lib/session";
import { useSearchForm } from "../../lib/useSearchForm";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";
import own from "./Display.module.css";

// 매거진·룩북 목록 (22번, 태그 트리 11 2-1)
const KEYS = ["status", "type", "keyword", "page", "size"] as const;
const HEADS = ["사진", "번호와 제목", "종류", "상태", "고객에게", "게시 기간", "상품", "사진 사용 기한", "쓴 사람", "고친 때"];

export function ContentListPage() {
  const { data: me } = useMe();
  const notice = (useLocation().state as { notice?: string } | null)?.notice;
  const { draft, query, set, go, submit, reset } = useSearchForm(KEYS, () => ({}));
  const { data, error, isFetching, refetch } = useQuery({ queryKey: ["displays", "display-contents", query.toString()], queryFn: () => fetchDisplays<ContentRow>("display-contents", query), placeholderData: keepPreviousData });
  return (
    <>
      <div className={styles.countRow}>
        <h1 className={styles.title}>매거진·룩북</h1>
        {can(me, "PRM_DISPLAY_CONTENT", "WRITE") && <Link to="/contents/new" className={styles.search}>새로 쓰기</Link>}
      </div>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      <form className={styles.filters} onSubmit={submit(refetch)} aria-label="매거진·룩북 검색">
        <div className={styles.filterRow}>
          <SelectField label="상태" value={draft.status} onChange={(v) => set("status", v)} list={DISPLAY_STATUS} empty="전체" />
          <SelectField label="종류" value={draft.type} onChange={(v) => set("type", v)} list={CONTENT_TYPE} empty="전체" />
          <label className={form.field}><span>제목이나 번호</span><input className={form.control} value={draft.keyword} autoComplete="off" onChange={(e) => set("keyword", e.target.value)} /></label>
          <div className={styles.buttons}>
            <button type="submit" className={styles.search} disabled={isFetching}>{isFetching ? "검색 중…" : "검색"}</button>
            <button type="button" className={styles.reset} onClick={reset}>초기화</button>
          </div>
        </div>
      </form>
      {error && <p className={form.alert} role="alert">{errorText(error)}</p>}
      <section aria-label="매거진·룩북 결과" aria-busy={isFetching}>
        {data && <p className={styles.count}>목록 <b>{num(data.totalCnt)}</b>건</p>}
        <div className={table.wrap} tabIndex={0} role="region" aria-label="매거진·룩북 목록">
          <table className={table.table}>
            <thead><tr>{HEADS.map((h) => <th key={h}>{h}</th>)}</tr></thead>
            <tbody>
              {!data && !error && <LoadingRow cols={HEADS.length} />}
              {data?.items.length === 0 && <tr><td colSpan={HEADS.length} className={table.empty}>조건에 맞는 글이 없습니다.</td></tr>}
              {data?.items.map((r) => (
                <tr key={r.contentId}>
                  <td>{r.thumbnailUrl ? <img className={own.thumb} src={mediaSrc(r.thumbnailUrl)} alt="" /> : "-"}</td>
                  <td><Link to={`/contents/${r.contentId}`}>{r.title}</Link><div className={styles.muted}>{r.contentNo}</div></td>
                  <td className={table.nowrap}>{label(CONTENT_TYPE, r.type)}</td>
                  <td className={table.nowrap}><span className={r.status === "IN_REVIEW" ? table.badgeStrong : table.badge}>{label(DISPLAY_STATUS, r.status)}</span></td>
                  <td className={table.nowrap}>{r.visible ? "보임" : "안 보임"}{r.visible && r.status !== "PUBLISHED" && <div className={styles.muted}>앞에 승인한 내용</div>}</td>
                  <td className={table.nowrap}>{r.startAt ? shortDateTime(r.startAt) : "아직 안 정함"}<div className={styles.muted}>~ {r.endAt ? shortDateTime(r.endAt) : "정하지 않음"}</div></td>
                  <td>{num(r.productCnt)}</td>
                  <td className={table.nowrap}>{r.usageUntil ? date(r.usageUntil) : "-"}{["ENDS_BEFORE_POST", "EXPIRED"].includes(r.usageState) && <div><span className={table.badgeStrong}>{label(CONTENT_USAGE, r.usageState)}</span></div>}</td>
                  <td className={table.nowrap}>{r.writtenByName ?? "-"}</td>
                  <td className={table.nowrap}>{shortDateTime(r.updatedAt)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        {data && <Pagination page={data.page} size={data.size} total={data.totalCnt} onPage={(x) => go({ page: String(x) })} onSize={(s) => go({ size: String(s), page: "" })} />}
      </section>
    </>
  );
}
