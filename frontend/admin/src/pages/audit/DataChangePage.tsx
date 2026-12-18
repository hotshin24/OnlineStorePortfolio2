import { Link } from "react-router";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { SectionCard, SplitView } from "../../components/ui/SectionCard";
import { Pagination } from "../../components/ui/Pagination";
import { SelectField } from "../../components/ui/DialogParts";
import { useSearchForm } from "../../lib/useSearchForm";
import { errorText } from "../../lib/errors";
import { AUDIT_NOTE, dt, fetchDataChange, fetchDataChanges, type Row } from "../../lib/audit";
import { ADMIN_ACTION_TYPE, CHANGE_CHANNEL, label } from "../../config/codes";
import { ActionTabs } from "./AuditTabs";
import { PeriodField } from "./AuditParts";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";
import split from "../../components/ui/Split.module.css";
import { Loading } from "../../components/ui/Loading";

// 관리자 16 데이터 변경 로그 (설계 시스템 ② 8·9, SY-5 A·SY-6 A·SY-36 A, 구현 IM-522~IM-526, 화면 IM-729·IM-730 A). 목록에는 값이 없고 상세에서 연다
const KEYS = ["from", "to", "targetTableNm", "targetId", "changedColumn", "adminActionLogId", "changeChannelCd", "page", "size", "id"] as const;
const s = (v: unknown) => (v === null || v === undefined || v === "" ? "-" : String(v));
const target = (r: Row) => `${s(r.targetTableNm)} #${s(r.targetId)}`;

function parse(v: unknown): Record<string, unknown> | unknown[] | null {
  try {
    return v ? JSON.parse(String(v)) : null;
  } catch {
    return null;
  }
}
const columns = (v: unknown) => ((parse(v) as string[] | null) ?? []).join(", ") || "-";
/** 값: null은 "(값 없음)": 원래 빈 값이거나, 암호화 항목·실명처럼 값을 남기지 않는 항목 (설계 ② 8) */
const val = (o: Record<string, unknown> | null, k: string) => {
  if (!o || !(k in o)) return "-";
  const x = o[k];
  return x === null ? "(값 없음)" : typeof x === "object" ? JSON.stringify(x) : String(x);
};

export function DataChangePage() {
  const sf = useSearchForm(KEYS, () => ({}));
  const { draft, query, set, go } = sf;
  const id = Number(query.get("id") ?? 0);
  const list = useQuery({ queryKey: ["dataChanges", query.toString()], queryFn: () => fetchDataChanges(query), placeholderData: keepPreviousData });
  const one = useQuery({ queryKey: ["dataChange", id], queryFn: () => fetchDataChange(id), enabled: id > 0 });
  const page = list.data;

  return (
    <>
      <div className={styles.pageHead}><h1 className={styles.title}>작업 로그·데이터 변경 로그</h1></div>
      <ActionTabs />
      <p className={form.small}>{AUDIT_NOTE} 변경 전·후 값은 상세를 열 때만 보이고, 연 것도 접속 기록(조회)에 남습니다.</p>
      <form className={styles.filters} onSubmit={sf.submit(list.refetch)} aria-label="데이터 변경 로그 검색">
        <div className={styles.filterRow}>
          <PeriodField from={draft.from} to={draft.to} set={set} hint="비우면 최근 1개월, 최대 3개월, 대상 행·작업 로그 지정 때 3년" />
          <label className={form.field}><span>대상 테이블 (예: MBR_MEMBER)</span>
            <input className={form.control} value={draft.targetTableNm} onChange={(e) => set("targetTableNm", e.target.value.toUpperCase())} /></label>
          <label className={form.field}><span>대상 ID</span>
            <input className={form.control} inputMode="numeric" value={draft.targetId} onChange={(e) => set("targetId", e.target.value.replace(/\D/g, ""))} /></label>
        </div>
        <div className={styles.filterRow}>
          <label className={form.field}><span>바뀐 컬럼 (예: NICKNAME_NM)</span>
            <input className={form.control} value={draft.changedColumn} onChange={(e) => set("changedColumn", e.target.value.toUpperCase())} /></label>
          <label className={form.field}><span>작업 로그 ID</span>
            <input className={form.control} inputMode="numeric" value={draft.adminActionLogId} onChange={(e) => set("adminActionLogId", e.target.value.replace(/\D/g, ""))} /></label>
          <SelectField label="경로" value={draft.changeChannelCd} onChange={(v) => set("changeChannelCd", v)} list={CHANGE_CHANNEL} empty="전체" />
          <button type="submit" className={styles.search}>{list.isFetching ? "검색 중…" : "검색"}</button>
        </div>
      </form>
      {list.isError && <p className={form.alert} role="alert">{errorText(list.error)}</p>}
      <SplitView
        list={
          <>
            <div className={styles.countRow}><span className={styles.count}>{page ? `${page.totalCnt.toLocaleString()}건 · ${page.from} ~ ${page.to}` : ""}</span></div>
            <div className={table.wrap}>
              <table className={table.table}>
                <thead><tr><th className={table.nowrap}>일시</th><th>대상</th><th>바뀐 컬럼</th><th>경로</th></tr></thead>
                <tbody>
                  {page?.items.length === 0 && <tr><td colSpan={4} className={table.empty}>조건에 맞는 기록이 없습니다.</td></tr>}
                  {(page?.items ?? []).map((r) => {
                    const rid = Number(r.dataChangeLogId);
                    return (
                      <tr key={rid} className={`${table.clickable} ${rid === id ? split.selected : ""}`} aria-selected={rid === id} onClick={() => go({ id: String(rid) })}>
                        <td className={table.nowrap}>{dt(r.loggedAt)}</td><td>{target(r)}</td><td>{columns(r.changedColumnJson)}</td>
                        <td className={table.nowrap}>{label(CHANGE_CHANNEL, r.changeChannelCd) || s(r.changeChannelCd)}</td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
            {page && page.totalCnt > 0 && <Pagination page={page.page} size={page.size} total={page.totalCnt} onPage={(p) => go({ page: String(p) })} onSize={(z) => go({ size: String(z), page: "" })} />}
          </>
        }
        detail={!id ? <p className={styles.muted}>목록에서 기록을 고르세요.</p> : !one.data ? (one.isError ? <p className={styles.muted}>{errorText(one.error)}</p> : <Loading />) : <ChangeDetail r={one.data} />}
      />
    </>
  );
}

function ChangeDetail({ r }: { r: Row }) {
  const cols = (parse(r.changedColumnJson) as string[] | null) ?? [];
  const before = parse(r.beforeValueJson) as Record<string, unknown> | null;
  const after = parse(r.afterValueJson) as Record<string, unknown> | null;
  const act = r.adminAction as Row | null;
  return (
    <>
      <div className={styles.head}>
        <h2 className={styles.title}>{target(r)} · {dt(r.loggedAt)}</h2>
        <p className={styles.sub}>변경 로그 #{s(r.dataChangeLogId)} · {label(CHANGE_CHANNEL, r.changeChannelCd)} · 바꾼 주체 {s(r.changedByTypeCd)} {s(r.changedBy)}</p>
      </div>
      <SectionCard title="바뀐 값">
        <div className={table.wrap}>
          <table className={table.table}>
            <thead><tr><th>컬럼</th><th>변경 전</th><th>변경 후</th></tr></thead>
            <tbody>
              {cols.map((c) => <tr key={c}><td>{c}</td><td>{val(before, c)}</td><td>{val(after, c)}</td></tr>)}
            </tbody>
          </table>
        </div>
        <p className={form.small}>"(값 없음)"은 원래 비어 있던 값이거나, 암호화 항목·실명처럼 바뀐 사실만 남기는 항목입니다.</p>
        {r.changeReasonDesc ? <p className={form.small}>변경 사유: {String(r.changeReasonDesc)}</p> : null}
      </SectionCard>
      <SectionCard title="이 변경을 한 작업">
        {act ? (
          <dl className={table.dl}>
            <dt>작업 로그</dt><dd><Link to={`/action-logs?id=${String(act.adminActionLogId)}`}>#{String(act.adminActionLogId)}</Link> · {dt(act.loggedAt)}</dd>
            <dt>관리자</dt><dd>{s(act.adminNm)} ({s(act.adminUserId)})</dd>
            <dt>작업</dt><dd>{label(ADMIN_ACTION_TYPE, act.actionTypeCd) || s(act.actionTypeCd)}{act.actionReasonDesc ? ` · ${String(act.actionReasonDesc)}` : ""}</dd>
          </dl>
        ) : <p className={styles.muted}>연결된 작업 로그가 없습니다 (배치·고객 화면 변경 등).</p>}
      </SectionCard>
    </>
  );
}
