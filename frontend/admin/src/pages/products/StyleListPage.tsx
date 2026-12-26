import { LinkTabs } from "../../components/ui/LinkTabs";
import { useState } from "react";
import { Link, useLocation, useNavigate } from "react-router";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { Pagination } from "../../components/ui/Pagination";
import { ColumnResizer } from "../../components/ui/ColumnResizer";
import { SelectField } from "../../components/ui/DialogParts";
import { useColumnWidths } from "../../lib/useColumnWidths";
import { useSearchForm } from "../../lib/useSearchForm";
import { errorText } from "../../lib/errors";
import { can, useMe } from "../../lib/session";
import { columnCodes, fetchStyleOptions, fetchStyles, STYLE_KEYS } from "../../lib/products";
import { date, num } from "../../lib/format";
import { label } from "../../config/codes";
import { StyleBasicDialog } from "./StyleDialogs";
import table from "../../components/ui/Table.module.css";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

// 관리자 07 스타일 목록 (설계 관리자_상품_화면.pdf, 구현 IM-593 B·IM-595 A): 담당 브랜드 범위 안 스타일만 서버가 준다. 최신 등록 먼저.
const COLUMNS: [string, number | null][] = [
  ["품번", 120], ["상품명", 200], ["브랜드", 100], ["시즌", 64], ["분류", 170], ["단계", 84], ["심사", 90], ["판매", 84], ["컬러", 56],
  ["담당 MD", 80], ["최초 공개", 96], ["등록일", null],
];
const NUMERIC = ["컬러"];

export function StyleListPage() {
  const navigate = useNavigate();
  const notice = (useLocation().state as { notice?: string } | null)?.notice;   // 상세에서 삭제한 뒤 돌아오면 안내 (관리자 08)
  const { data: me } = useMe();
  const [create, setCreate] = useState(false);
  const { data: o } = useQuery({ queryKey: ["styleOptions"], queryFn: fetchStyleOptions, staleTime: 60_000 });
  const sf = useSearchForm(STYLE_KEYS, () => ({}));
  const { draft, query, set, go } = sf;
  const { data, error, isFetching, refetch, dataUpdatedAt } = useQuery({
    queryKey: ["styles", query.toString()],
    queryFn: () => fetchStyles(query),
    placeholderData: keepPreviousData,
  });
  const cols = useColumnWidths("styles", COLUMNS.filter(([, w]) => w !== null).map(([, w]) => w as number));
  const stages = columnCodes(o, "PRD_STYLE.STYLE_STAGE_CD");
  const statuses = columnCodes(o, "PRD_STYLE.REGISTRATION_STATUS_CD");
  const sales = columnCodes(o, "PRD_STYLE.SALE_STATUS_CD");
  const brands = (o?.brands ?? []).map((b) => [String(b.BRAND_ID), String(b.BRAND_NM)] as const);
  const seasons = (o?.seasons ?? []).map((s) => [String(s.SEASON_ID), `${s.SEASON_CD} ${s.SEASON_NM}`] as const);
  const mds = (o?.mds ?? []).map((m) => [String(m.ADMIN_USER_ID), String(m.ADMIN_NM)] as const);

  return (
    <>
      <h1 className={styles.title}>상품 등록·심사</h1>
      <LinkTabs label="상품 관리" tabs={[{to:"/products/styles",text:"상품 목록"},{to:"/products/functional-claims",text:"기능성 표시"}]} />
      {notice && (
        <p className={form.notice} role="status">
          {notice}
        </p>
      )}
      <form className={styles.filters} onSubmit={sf.submit(refetch)} aria-label="스타일 검색">
        <div className={styles.filterRow}>
          <SelectField label="브랜드" value={draft.brandId} onChange={(v) => set("brandId", v)} list={brands} empty="담당 전체" />
          <SelectField label="시즌" value={draft.seasonId} onChange={(v) => set("seasonId", v)} list={seasons} empty="전체" />
          <SelectField label="단계" value={draft.stage} onChange={(v) => set("stage", v)} list={stages} empty="전체" />
          <SelectField label="심사 상태" value={draft.status} onChange={(v) => set("status", v)} list={statuses} empty="전체" />
          <SelectField label="판매 상태" value={draft.saleStatus} onChange={(v) => set("saleStatus", v)} list={sales} empty="전체" />
          <SelectField label="담당 MD" value={draft.mdAdminId} onChange={(v) => set("mdAdminId", v)} list={mds} empty="전체" />
        </div>
        <div className={styles.filterRow}>
          <label className={form.field}>
            <span>품번·상품명</span>
            <input className={form.control} value={draft.keyword} onChange={(e) => set("keyword", e.target.value)} placeholder="MW27SS 또는 Cardigan" />
          </label>
          <div className={styles.buttons}>
            <button type="submit" className={styles.search} disabled={isFetching}>
              {isFetching ? "검색 중…" : "검색"}
            </button>
            <button type="button" className={styles.reset} onClick={sf.reset}>
              초기화
            </button>
          </div>
        </div>
      </form>
      {error && (
        <p className={form.alert} role="alert">
          {errorText(error)}
        </p>
      )}
      {data && (
        <section aria-label="스타일 목록 결과" aria-busy={isFetching}>
          <div className={styles.countRow}>
            <p className={styles.count}>
              스타일 <b>{num(data.totalCnt)}</b>개 <span>조회 {new Date(dataUpdatedAt).toLocaleTimeString("ko-KR", { hour12: false })}</span>
            </p>
            <div className={styles.rowTools}>
              {cols.changed && (
                <button type="button" className={form.textLink} onClick={cols.resetAll}>
                  열 너비 처음대로
                </button>
              )}
              {can(me, "PRD_STYLE", "WRITE") && (
                <button type="button" className={styles.toolSmall} onClick={() => setCreate(true)}>
                  스타일 등록
                </button>
              )}
            </div>
          </div>
          <div className={table.wrap}>
            <table className={`${table.table} ${table.fixed}`} style={{ minWidth: cols.minWidth }}>
              <colgroup>
                {COLUMNS.map(([name, w], i) => (
                  <col key={name} style={w === null ? undefined : { width: cols.widths[i] }} />
                ))}
              </colgroup>
              <thead>
                <tr>
                  {COLUMNS.map(([name, w], i) => (
                    <th key={name} className={NUMERIC.includes(name) ? table.num : undefined}>
                      {name}
                      {w !== null && <ColumnResizer label={name} width={cols.widths[i]} onResize={(px) => cols.resize(i, px)} onReset={() => cols.resetOne(i)} />}
                    </th>
                  ))}
                </tr>
              </thead>
              <tbody>
                {data.items.length === 0 && (
                  <tr>
                    <td colSpan={COLUMNS.length} className={table.empty}>
                      {brands.length === 0 ? "담당 브랜드가 없어 볼 수 있는 스타일이 없습니다. 계정·권한 관리자에게 담당 브랜드를 요청하세요." : "조건에 맞는 스타일이 없습니다."}
                    </td>
                  </tr>
                )}
                {data.items.map((s) => (
                  <tr key={String(s.STYLE_ID)} className={table.clickable} onClick={() => navigate(`/products/styles/${s.STYLE_ID}`)}>
                    <td>
                      <Link to={`/products/styles/${s.STYLE_ID}`} onClick={(e) => e.stopPropagation()}>
                        {s.STYLE_NO}
                      </Link>
                    </td>
                    <td>{s.STYLE_NM}</td>
                    <td>{s.BRAND_NM}</td>
                    <td>{s.SEASON_CD}</td>
                    <td className={table.nowrap}>{s.CATEGORY_PATH_NM}</td>
                    <td>{label(stages, s.STYLE_STAGE_CD)}</td>
                    <td>
                      <span className={s.REGISTRATION_STATUS_CD === "REVIEW_REQUESTED" ? table.badgeStrong : table.badge}>{label(statuses, s.REGISTRATION_STATUS_CD)}</span>
                    </td>
                    <td>{label(sales, s.SALE_STATUS_CD)}</td>
                    <td className={table.num}>{num(s.COLOR_CNT)}</td>
                    <td>{s.RESPONSIBLE_MD_ADMIN_NM ?? "-"}</td>
                    <td>{date(s.FIRST_DISPLAYED_AT)}</td>
                    <td>{date(s.CREATED_AT)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <Pagination page={data.page} size={data.size} total={data.totalCnt} onPage={(p) => go({ page: String(p) })} onSize={(s) => go({ size: String(s), page: "" })} />
        </section>
      )}
      {create && <StyleBasicDialog options={o} onClose={() => setCreate(false)} onDone={(id) => navigate(`/products/styles/${id}`)} />}
    </>
  );
}
