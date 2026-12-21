import { Link } from "react-router";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { SectionCard, SplitView } from "../../components/ui/SectionCard";
import { Pagination } from "../../components/ui/Pagination";
import { SelectField } from "../../components/ui/DialogParts";
import { JsonView } from "../../components/ui/JsonView";
import { useSearchForm } from "../../lib/useSearchForm";
import { errorText } from "../../lib/errors";
import { AUDIT_NOTE, dt, fetchActionLog, fetchActionLogs, menuName, type Row } from "../../lib/audit";
import { ACCESS_REASON, ADMIN_ACTION_TYPE, AUDIT_RESULT, CHANGE_CHANNEL, label, type CodeList } from "../../config/codes";
import { MENUS } from "../../config/menu";
import { ActionTabs } from "./AuditTabs";
import { AdminSelect, PeriodField } from "./AuditParts";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";
import split from "../../components/ui/Split.module.css";
import { Loading } from "../../components/ui/Loading";

// 관리자 16 관리자 작업 로그 (설계 시스템 ② 7·9, SY-7 A·SY-37 B, 구현 IM-522~IM-526, 화면 IM-729·IM-730 A). 고른 행은 ?id=
const KEYS = ["from", "to", "adminUserId", "actionTypeCd", "screenFunctionCd", "targetTableNm", "targetId", "resultCd", "page", "size", "id"] as const;
const SCREENS: CodeList = MENUS.map((m) => [m.code, m.name] as const);
const s = (v: unknown) => (v === null || v === undefined || v === "" ? "-" : String(v));
const target = (r: Row) => (r.targetTableNm ? `${String(r.targetTableNm)}${r.targetRowId ? ` #${String(r.targetRowId)}` : ""}` : "-");

export function ActionLogPage() {
  const sf = useSearchForm(KEYS, () => ({}));
  const { draft, query, set, go } = sf;
  const id = Number(query.get("id") ?? 0);
  const list = useQuery({ queryKey: ["actionLogs", query.toString()], queryFn: () => fetchActionLogs(query), placeholderData: keepPreviousData });
  const one = useQuery({ queryKey: ["actionLog", id], queryFn: () => fetchActionLog(id), enabled: id > 0 });
  const page = list.data;

  return (
    <>
      <div className={styles.pageHead}><h1 className={styles.title}>작업 로그·데이터 변경 로그</h1></div>
      <ActionTabs />
      <p className={form.small}>{AUDIT_NOTE}</p>
      <form className={styles.filters} onSubmit={sf.submit(list.refetch)} aria-label="작업 로그 검색">
        <div className={styles.filterRow}>
          <PeriodField from={draft.from} to={draft.to} set={set} hint="비우면 최근 1개월, 최대 3개월, 관리자·대상 행 지정 때 3년" />
          <AdminSelect value={draft.adminUserId} onChange={(v) => set("adminUserId", v)} />
          <SelectField label="작업 유형" value={draft.actionTypeCd} onChange={(v) => set("actionTypeCd", v)} list={ADMIN_ACTION_TYPE} empty="전체" />
          <SelectField label="결과" value={draft.resultCd} onChange={(v) => set("resultCd", v)} list={AUDIT_RESULT} empty="전체" />
        </div>
        <div className={styles.filterRow}>
          <SelectField label="화면" value={draft.screenFunctionCd} onChange={(v) => set("screenFunctionCd", v)} list={SCREENS} empty="전체" />
          <label className={form.field}><span>대상 테이블 (예: PAY_PAYMENT)</span>
            <input className={form.control} value={draft.targetTableNm} onChange={(e) => set("targetTableNm", e.target.value.toUpperCase())} /></label>
          <label className={form.field}><span>대상 ID</span>
            <input className={form.control} inputMode="numeric" value={draft.targetId} onChange={(e) => set("targetId", e.target.value.replace(/\D/g, ""))} /></label>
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
                <thead><tr><th className={table.nowrap}>일시</th><th>관리자</th><th>작업</th><th>대상</th><th>결과</th></tr></thead>
                <tbody>
                  {page?.items.length === 0 && <tr><td colSpan={5} className={table.empty}>조건에 맞는 기록이 없습니다.</td></tr>}
                  {(page?.items ?? []).map((r) => {
                    const rid = Number(r.adminActionLogId);
                    return (
                      <tr key={rid} className={`${table.clickable} ${rid === id ? split.selected : ""}`} aria-selected={rid === id} onClick={() => go({ id: String(rid) })}>
                        <td className={table.nowrap}>{dt(r.loggedAt)}</td>
                        <td className={table.nowrap}>{s(r.adminNm)}<br /><span className={styles.muted}>{menuName(r.screenFunctionCd)}</span></td>
                        <td className={table.nowrap}>{label(ADMIN_ACTION_TYPE, r.actionTypeCd) || s(r.actionTypeCd)}</td>
                        <td>{target(r)}</td>
                        <td className={table.nowrap}>{r.resultCd === "SUCCESS" ? "성공" : <span className={table.badgeStrong}>실패</span>}</td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
            {page && page.totalCnt > 0 && <Pagination page={page.page} size={page.size} total={page.totalCnt} onPage={(p) => go({ page: String(p) })} onSize={(z) => go({ size: String(z), page: "" })} />}
          </>
        }
        detail={!id ? <p className={styles.muted}>목록에서 작업을 고르세요.</p> : !one.data ? (one.isError ? <p className={styles.muted}>{errorText(one.error)}</p> : <Loading />) : <ActionDetail r={one.data} />}
      />
    </>
  );
}

function ActionDetail({ r }: { r: Row }) {
  const changes = (r.dataChanges as Row[] | undefined) ?? [];
  return (
    <>
      <div className={styles.head}>
        <h2 className={styles.title}>{label(ADMIN_ACTION_TYPE, r.actionTypeCd) || s(r.actionTypeCd)} · {dt(r.loggedAt)}</h2>
        <p className={styles.sub}>작업 로그 #{s(r.adminActionLogId)}</p>
      </div>
      <SectionCard title="작업">
        <dl className={table.dl}>
          <dt>관리자</dt><dd>{s(r.adminNm)} ({s(r.adminUserId)})</dd>
          <dt>화면</dt><dd>{menuName(r.screenFunctionCd)}{r.screenFunctionCd ? <span className={styles.muted}> {String(r.screenFunctionCd)}</span> : null}</dd>
          <dt>대상</dt><dd>{target(r)}</dd>
          <dt>사유</dt><dd>{[r.actionReasonCd ? label(ACCESS_REASON, r.actionReasonCd) || String(r.actionReasonCd) : "", r.actionReasonCn ? String(r.actionReasonCn) : ""].filter(Boolean).join(" · ") || "-"}</dd>
          <dt>결과</dt><dd>{label(AUDIT_RESULT, r.resultCd)}</dd>
          <dt>IP</dt><dd>{s(r.requestIp)}</dd>
        </dl>
      </SectionCard>
      <SectionCard title="참고 내용">
        <JsonView text={r.referenceJson as string | null} />
      </SectionCard>
      <SectionCard title={`이 작업으로 바뀐 값 (${changes.length}건)`}>
        <div className={table.wrap}>
          <table className={table.table}>
            <thead><tr><th className={table.nowrap}>일시</th><th>대상</th><th>바뀐 컬럼</th><th>경로</th></tr></thead>
            <tbody>
              {changes.length === 0 && <tr><td colSpan={4} className={table.empty}>연결된 데이터 변경 로그가 없습니다.</td></tr>}
              {changes.map((c) => (
                <tr key={String(c.dataChangeLogId)}>
                  <td className={table.nowrap}><Link to={`/action-logs/data-changes?adminActionLogId=${String(r.adminActionLogId)}&id=${String(c.dataChangeLogId)}`}>{dt(c.loggedAt)}</Link></td>
                  <td>{target(c)}</td><td>{columns(c.changedColumnJson)}</td><td>{label(CHANGE_CHANNEL, c.changeChannelCd)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </SectionCard>
    </>
  );
}

function columns(v: unknown): string {
  try {
    const a = JSON.parse(String(v ?? "[]")) as string[];
    return a.join(", ") || "-";
  } catch {
    return String(v ?? "-");
  }
}
