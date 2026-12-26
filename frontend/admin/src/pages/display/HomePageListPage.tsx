import { Link, useLocation, useNavigate } from "react-router";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { LoadingRow } from "../../components/ui/Loading";
import { Pagination } from "../../components/ui/Pagination";
import { DISPLAY_STATUS, label } from "../../config/codes";
import { fetchDisplays, useDisplayAction } from "../../lib/display";
import { errorText } from "../../lib/errors";
import { num, shortDateTime } from "../../lib/format";
import { copyHomePage, type HomePageRow } from "../../lib/homePages";
import { can, useMe } from "../../lib/session";
import { useSearchForm } from "../../lib/useSearchForm";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";
import own from "./Display.module.css";

// 메인 화면의 판 목록 (22번, 태그 트리 17의 2장)
const KEYS = ["status", "page", "size"] as const;
const HEADS = ["판", "상태", "고객에게", "보이는 기간", "바꾼 내용과 까닭", "쓴 사람", "고친 때"];

export function HomePageListPage() {
  const { data: me } = useMe();
  const navigate = useNavigate();
  const notice = (useLocation().state as { notice?: string } | null)?.notice;
  const { query, go } = useSearchForm(KEYS, () => ({}));
  const status = query.get("status") ?? "";
  const { data, error, isFetching } = useQuery({ queryKey: ["displays", "home-pages", query.toString()], queryFn: () => fetchDisplays<HomePageRow>("home-pages", query), placeholderData: keepPreviousData });
  const create = useDisplayAction(() => copyHomePage(null), (r) => void navigate(`/home-pages/${r.pageId}/edit`));
  const first = status === "" && data?.page === 1;
  return (
    <>
      <div className={styles.countRow}>
        <h1 className={styles.title}>메인 화면</h1>
        {can(me, "PRM_DISPLAY_PAGE", "WRITE") && <button type="button" className={styles.search} disabled={create.isPending} onClick={() => create.mutate(undefined)}>{create.isPending ? "만드는 중…" : "새 판 만들기"}</button>}
      </div>
      <p className={form.small}>판 하나가 메인 화면 전체입니다. 새 판은 지금 보이는 판을 베껴 만듭니다. 승인된 판 가운데 시작한 때가 가장 늦은 판이 고객에게 보입니다.</p>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {(create.error || error) && <p className={form.alert} role="alert">{errorText(create.error ?? error)}</p>}
      <div className={own.moves} role="group" aria-label="상태">
        {[["", "모두"] as const, ...DISPLAY_STATUS].map(([c, n]) => <button key={c} type="button" className={styles.toolSmall} aria-pressed={status === c} onClick={() => go({ status: c, page: "" })}>{n}</button>)}
      </div>
      <section aria-label="메인 화면의 판" aria-busy={isFetching}>
        {data && <p className={styles.count}>목록 <b>{num(data.totalCnt)}</b>건</p>}
        {first && data.totalCnt <= data.size && !data.items.some((r) => r.visible) && <p className={form.notice}>보이는 판이 없어 고객은 앱에 정해 둔 기본 화면을 봅니다.</p>}
        <div className={table.wrap} tabIndex={0} role="region" aria-label="메인 화면 판 목록">
          <table className={table.table}>
            <thead><tr>{HEADS.map((h) => <th key={h}>{h}</th>)}</tr></thead>
            <tbody>
              {!data && !error && <LoadingRow cols={HEADS.length} />}
              {data?.items.length === 0 && <tr><td colSpan={HEADS.length} className={table.empty}>판이 없습니다.</td></tr>}
              {data?.items.map((r) => (
                <tr key={r.pageId}>
                  <td><Link to={`/home-pages/${r.pageId}`}>{r.name}</Link><div className={styles.muted}>{r.version}판</div></td>
                  <td className={table.nowrap}><span className={r.status === "IN_REVIEW" ? table.badgeStrong : table.badge}>{label(DISPLAY_STATUS, r.status)}</span></td>
                  <td className={table.nowrap}>{r.visible ? <span className={table.badgeStrong}>지금 보임</span> : "안 보임"}</td>
                  <td className={table.nowrap}>{r.startAt ? shortDateTime(r.startAt) : "아직 안 정함"}<div className={styles.muted}>~ {r.endAt ? shortDateTime(r.endAt) : "정하지 않음"}</div></td>
                  <td>{r.changeReason ?? "-"}</td>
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
