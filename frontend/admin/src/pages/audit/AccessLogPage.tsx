import { useState } from "react";
import { Link } from "react-router";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { SectionCard, SplitView } from "../../components/ui/SectionCard";
import { Pagination } from "../../components/ui/Pagination";
import { SelectField } from "../../components/ui/DialogParts";
import { useSearchForm } from "../../lib/useSearchForm";
import { errorText } from "../../lib/errors";
import { AUDIT_NOTE, dt, fetchAccessLog, fetchAccessLogs, fetchAccessSubjects, menuName, type Row } from "../../lib/audit";
import { ACCESS_REASON, AUDIT_RESULT, MEMBER_STATUS, PII_ACCESS_TYPE, PII_FAILURE_REASON, PII_SUBJECT_TYPE, label } from "../../config/codes";
import { AccessTabs } from "./AuditTabs";
import { AdminSelect, PeriodField } from "./AuditParts";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";
import split from "../../components/ui/Split.module.css";
import { Loading } from "../../components/ui/Loading";

// 관리자 16 개인정보 접속 기록 (설계 시스템 ① 1·2·3·5, 구현 IM-522~IM-526, 화면 IM-729~IM-731). 고른 기록은 ?id=
const KEYS = ["from", "to", "accessTypeCd", "adminUserId", "subjectTypeCd", "subjectRefVal", "resultCd", "page", "size", "id"] as const;
const s = (v: unknown) => (v === null || v === undefined || v === "" ? "-" : String(v));

function subjectText(r: Row): string {
  const t = String(r.subjectTypeCd ?? "NONE");
  if (t === "NONE") return "-";
  return `${label(PII_SUBJECT_TYPE, t)} ${s(r.subjectRefVal)}${r.subjectCnt ? ` · ${Number(r.subjectCnt).toLocaleString()}명` : ""}`;
}

export function AccessLogPage() {
  const sf = useSearchForm(KEYS, () => ({}));
  const { draft, query, set, go } = sf;
  const id = Number(query.get("id") ?? 0);
  const list = useQuery({ queryKey: ["accessLogs", query.toString()], queryFn: () => fetchAccessLogs(query), placeholderData: keepPreviousData });
  const one = useQuery({ queryKey: ["accessLog", id], queryFn: () => fetchAccessLog(id), enabled: id > 0 });
  const page = list.data?.page;
  const counts = list.data?.typeCounts;

  return (
    <>
      <div className={styles.pageHead}><h1 className={styles.title}>개인정보 접속 기록 점검</h1></div>
      <AccessTabs />
      <p className={form.small}>{AUDIT_NOTE}</p>
      <form className={styles.filters} onSubmit={sf.submit(list.refetch)} aria-label="접속 기록 검색">
        <div className={styles.filterRow}>
          <PeriodField from={draft.from} to={draft.to} set={set} hint="비우면 최근 1개월, 최대 3개월, 관리자·정보주체 지정 때 3년" />
          <SelectField label="업무 유형" value={draft.accessTypeCd} onChange={(v) => set("accessTypeCd", v)} list={PII_ACCESS_TYPE} empty="전체" />
          <AdminSelect value={draft.adminUserId} onChange={(v) => set("adminUserId", v)} />
          <SelectField label="결과" value={draft.resultCd} onChange={(v) => set("resultCd", v)} list={AUDIT_RESULT} empty="전체" />
        </div>
        <div className={styles.filterRow}>
          <SelectField label="정보주체 유형" value={draft.subjectTypeCd} onChange={(v) => set("subjectTypeCd", v)} list={PII_SUBJECT_TYPE} empty="전체" />
          <label className={form.field}><span>정보주체 참조 값 (회원 ID 등)</span>
            <input className={form.control} value={draft.subjectRefVal} onChange={(e) => set("subjectRefVal", e.target.value)} /></label>
          <button type="submit" className={styles.search}>{list.isFetching ? "검색 중…" : "검색"}</button>
        </div>
      </form>
      {counts && (
        <p className={form.notice} role="status">
          {label(PII_SUBJECT_TYPE, query.get("subjectTypeCd"))} {query.get("subjectRefVal")} 열람 이력 ({page?.from} ~ {page?.to}):{" "}
          {Object.keys(counts).length === 0 ? "없음" : Object.entries(counts).map(([k, v]) => `${label(PII_ACCESS_TYPE, k) || k} ${v}`).join(" · ")}
        </p>
      )}
      {list.isError && <p className={form.alert} role="alert">{errorText(list.error)}</p>}
      <SplitView
        list={
          <>
            <div className={styles.countRow}><span className={styles.count}>{page ? `${page.totalCnt.toLocaleString()}건 · ${page.from} ~ ${page.to}` : ""}</span></div>
            <div className={table.wrap}>
              <table className={table.table}>
                <thead><tr><th className={table.nowrap}>일시</th><th>관리자</th><th>유형</th><th>정보주체</th><th>결과</th></tr></thead>
                <tbody>
                  {page?.items.length === 0 && <tr><td colSpan={5} className={table.empty}>조건에 맞는 기록이 없습니다.</td></tr>}
                  {(page?.items ?? []).map((r) => {
                    const rid = Number(r.piiAccessLogId);
                    return (
                      <tr key={rid} className={`${table.clickable} ${rid === id ? split.selected : ""}`} aria-selected={rid === id} onClick={() => go({ id: String(rid) })}>
                        <td className={table.nowrap}>{dt(r.accessedAt)}</td>
                        <td className={table.nowrap}>{r.adminNm ? String(r.adminNm) : <span className={styles.muted}>{s(r.attemptedLoginId)}</span>}<br /><span className={styles.muted}>{menuName(r.screenFunctionCd)}</span></td>
                        <td className={table.nowrap}>{label(PII_ACCESS_TYPE, r.accessTypeCd) || s(r.accessTypeCd)}</td>
                        <td className={table.nowrap}>{subjectText(r)}</td>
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
        detail={!id ? <p className={styles.muted}>목록에서 기록을 고르세요.</p> : !one.data ? (one.isError ? <p className={styles.muted}>{errorText(one.error)}</p> : <Loading />) : <AccessDetail r={one.data} />}
      />
    </>
  );
}

function AccessDetail({ r }: { r: Row }) {
  const [subjects, setSubjects] = useState(0);
  return (
    <>
      <div className={styles.head}>
        <h2 className={styles.title}>{label(PII_ACCESS_TYPE, r.accessTypeCd) || s(r.accessTypeCd)} · {dt(r.accessedAt)}</h2>
        <p className={styles.sub}>기록 #{s(r.piiAccessLogId)}</p>
      </div>
      <SectionCard title="누가·어디서">
        <dl className={table.dl}>
          <dt>관리자</dt><dd>{r.adminNm ? `${String(r.adminNm)} (${s(r.adminUserId)})` : `(로그인 전) ${s(r.attemptedLoginId)}`}</dd>
          <dt>화면</dt><dd>{menuName(r.screenFunctionCd)}{r.screenFunctionCd ? <span className={styles.muted}> {String(r.screenFunctionCd)}</span> : null}</dd>
          <dt>사유</dt><dd>{[r.accessReasonCd ? label(ACCESS_REASON, r.accessReasonCd) || String(r.accessReasonCd) : "", r.accessReasonDesc ? String(r.accessReasonDesc) : ""].filter(Boolean).join(" · ") || "-"}</dd>
          <dt>결과</dt><dd>{label(AUDIT_RESULT, r.resultCd)}{r.failureReasonCd ? ` · ${label(PII_FAILURE_REASON, r.failureReasonCd) || String(r.failureReasonCd)}` : ""}</dd>
          <dt>IP</dt><dd>{s(r.accessIp)}</dd>
          <dt>브라우저</dt><dd className={styles.muted}>{s(r.userAgent)}</dd>
        </dl>
      </SectionCard>
      <SectionCard title="무엇을">
        <dl className={table.dl}>
          <dt>정보주체</dt><dd>{subjectText(r)}</dd>
          <dt>조건 원문</dt><dd>{s(r.queryConditionCn)}</dd>
          <dt>기준 시각</dt><dd>{dt(r.queryBaseAt)}</dd>
          <dt>관련 작업 로그</dt><dd>{r.adminActionLogId ? <Link to={`/action-logs?id=${String(r.adminActionLogId)}`}>#{String(r.adminActionLogId)}</Link> : "-"}</dd>
        </dl>
        {r.accessTypeCd === "DOWNLOAD" && (
          subjects ? <SubjectList id={Number(r.piiAccessLogId)} page={subjects} onPage={setSubjects} />
            : <button type="button" className={styles.toolSmall} onClick={() => setSubjects(1)}>대상 목록 보기 ({Number(r.subjectCnt ?? 0).toLocaleString()}행)</button>
        )}
      </SectionCard>
    </>
  );
}

function SubjectList({ id, page, onPage }: { id: number; page: number; onPage: (p: number) => void }) {
  const q = useQuery({ queryKey: ["accessSubjects", id, page], queryFn: () => fetchAccessSubjects(id, page), placeholderData: keepPreviousData });
  const d = q.data;
  return (
    <>
      <p className={form.small}>대상 목록을 연 것도 접속 기록 1행(대량 조회)으로 남습니다.</p>
      <div className={table.wrap}>
        <table className={table.table}>
          <thead><tr><th>유형</th><th>참조 값</th><th>회원번호</th><th>회원 상태</th></tr></thead>
          <tbody>
            {(d?.items ?? []).map((x, i) => (
              <tr key={i}>
                <td>{label(PII_SUBJECT_TYPE, x.subjectTypeCd)}</td><td>{s(x.subjectRefVal)}</td><td>{s(x.memberNo)}</td>
                <td>{label(MEMBER_STATUS, x.memberStatusCd) || s(x.memberStatusCd)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      {d && d.totalCnt > d.size && <Pagination page={d.page} size={d.size} total={d.totalCnt} sizes={[100]} onPage={onPage} onSize={() => undefined} />}
    </>
  );
}
