import { useState } from "react";
import { Link, useNavigate } from "react-router";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { AccessReasonBar } from "../../components/ui/AccessReasonBar";
import { Pagination } from "../../components/ui/Pagination";
import { ColumnResizer } from "../../components/ui/ColumnResizer";
import { useColumnWidths } from "../../lib/useColumnWidths";
import { PiiDownloadDialog } from "../../components/ui/PiiDownloadDialog";
import type { PiiDownloadResult } from "../../lib/piiDownload";
import { can, useMe } from "../../lib/session";
import { useSearchForm } from "../../lib/useSearchForm";
import { reasonReady, useAccessReason } from "../../lib/accessReason";
import { errorText } from "../../lib/errors";
import { downloadMembers, fetchGrades, fetchManualGrades, fetchMembers, MEMBER_DOWNLOAD_GROUPS, MEMBER_KEYS } from "../../lib/members";
import { daysAgo, num, shortDateTime } from "../../lib/format";
import { label, MEMBER_STATUS, MEMBER_TYPE } from "../../config/codes";
import { MemberTabs } from "./MemberTabs";
import table from "../../components/ui/Table.module.css";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

// 관리자 12 회원 목록 (설계 회원 ① 1~8, 구현 IM-315~IM-318 A, 화면 IM-677~IM-679). 조회는 열람 사유가 있을 때만, 목록 BULK_VIEW 접속 기록.
// 이름 부분 검색·등급·테스트 계정 빼기·가린 연락처는 IM-678 A. 한 건 조건(회원번호·이메일·휴대폰)이면 기간 없이.
const COLUMNS: [string, number | null][] = [["회원번호", 130], ["이름", 80], ["이메일", 190], ["휴대폰", 130], ["상태", 90], ["등급", 110], ["가입일", 110], ["최근 로그인", null]];

function defaults(p: URLSearchParams) {
  if (["from", "to", "memberNo", "email", "phone"].some((k) => p.has(k))) return {};
  return { from: daysAgo(29), to: daysAgo(0) };
}

export function MemberListPage() {
  const reason = useAccessReason();
  const navigate = useNavigate();
  const sf = useSearchForm(MEMBER_KEYS, defaults, ["memberNo", "email", "phone"]);
  const { draft, query, set } = sf;
  const ready = reasonReady(reason);
  const grades = useQuery({ queryKey: ["memberGrades"], queryFn: fetchGrades, staleTime: 300_000 });
  const manual = useQuery({ queryKey: ["manualGrades"], queryFn: fetchManualGrades });
  const { data, error, isFetching, refetch, dataUpdatedAt } = useQuery({
    queryKey: ["members", query.toString(), reason?.code, reason?.desc],
    queryFn: () => fetchMembers(query, reason!),
    enabled: ready,
    placeholderData: keepPreviousData,
  });
  const { data: me } = useMe();
  const canDownload = can(me, "MBR_MEMBER", "DOWNLOAD");
  const [dl, setDl] = useState(false);
  const [dlDone, setDlDone] = useState<PiiDownloadResult | null>(null);
  const cols = useColumnWidths("members", COLUMNS.filter(([, w]) => w !== null).map(([, w]) => w as number));
  const gradeList = [...new Map((grades.data ?? []).map((g) => [g.gradeCd, g.gradeNm])).entries()];
  return (
    <>
      <div className={styles.pageHead}>
        <h1 className={styles.title}>회원 관리</h1>
        <AccessReasonBar />
      </div>
      <MemberTabs manualCnt={manual.data?.length} />
      <form className={styles.filters} onSubmit={sf.submit(refetch)} aria-label="회원 검색">
        <div className={styles.filterRow}>
          <label className={form.field}>
            <span>가입 기간 (최대 366일)</span>
            <span className={styles.range}>
              <input type="date" className={form.control} value={draft.from} onChange={(e) => set("from", e.target.value)} aria-label="시작일" />~
              <input type="date" className={form.control} value={draft.to} onChange={(e) => set("to", e.target.value)} aria-label="종료일" />
            </span>
          </label>
          <label className={form.field}><span>이름 (부분)</span><input className={form.control} value={draft.name} maxLength={16} onChange={(e) => set("name", e.target.value)} placeholder="길동" /></label>
          <label className={form.field}><span>회원번호</span><input className={form.control} value={draft.memberNo} onChange={(e) => set("memberNo", e.target.value.toUpperCase())} placeholder="M0000000000" /></label>
          <label className={form.field}><span>이메일 (전체)</span><input className={form.control} value={draft.email} onChange={(e) => set("email", e.target.value)} /></label>
          <label className={form.field}><span>휴대폰 (전체)</span><input className={form.control} inputMode="tel" value={draft.phone} onChange={(e) => set("phone", e.target.value)} /></label>
        </div>
        <div className={styles.filterRow}>
          <label className={form.field}>
            <span>상태</span>
            <select className={form.control} value={draft.status} onChange={(e) => set("status", e.target.value)}>
              <option value="">전체</option>
              {MEMBER_STATUS.map(([c, n]) => <option key={c} value={c}>{n}</option>)}
            </select>
          </label>
          <label className={form.field}>
            <span>등급</span>
            <select className={form.control} value={draft.grade} onChange={(e) => set("grade", e.target.value)}>
              <option value="">전체</option>
              {gradeList.map(([c, n]) => <option key={c} value={c}>{n}</option>)}
            </select>
          </label>
          <div className={styles.checks}>
            <label className={form.check}>
              <input type="checkbox" checked={draft.includeTest === "true"} onChange={(e) => set("includeTest", String(e.target.checked))} />
              테스트 계정 포함
            </label>
          </div>
          <div className={styles.buttons}>
            <button type="submit" className={styles.search} disabled={!ready || isFetching}>{isFetching ? "검색 중…" : "검색"}</button>
            <button type="button" className={styles.reset} onClick={sf.reset}>초기화</button>
          </div>
        </div>
        <p className={form.small}>이메일·휴대폰은 전체를 넣어야 찾습니다(해시 검색). 회원번호·이메일·휴대폰으로 찾으면 기간을 보지 않습니다.</p>
      </form>
      {error && <p className={form.alert} role="alert">{errorText(error)}</p>}
      {!ready && <p className={form.small}>오른쪽 위 열람 사유를 고르면 목록을 불러옵니다.</p>}
      {dlDone && (
        <p className={form.notice} role="status">
          <strong>{dlDone.fileName}</strong> {num(dlDone.rows)}건을 받았습니다. 개인정보 접속 기록(다운로드)에 남았습니다.
          {dlDone.marketing && " 광고에 동의하지 않은 회원의 연락처는 비워서 받았습니다."}
        </p>
      )}
      {data && (
        <section aria-label="회원 목록 결과" aria-busy={isFetching}>
          <div className={styles.countRow}>
            <p className={styles.count}>회원 <b>{num(data.totalCnt)}</b>명 <span>{data.condition} · 조회 {new Date(dataUpdatedAt).toLocaleTimeString("ko-KR", { hour12: false })}</span></p>
            {canDownload && <button type="button" className={styles.toolSmall} onClick={() => { setDlDone(null); setDl(true); }}>개인정보 다운로드</button>}
            {cols.changed && <button type="button" className={form.textLink} onClick={cols.resetAll}>열 너비 처음대로</button>}
          </div>
          <div className={table.wrap}>
            <table className={`${table.table} ${table.fixed}`} style={{ minWidth: cols.minWidth }}>
              <colgroup>{COLUMNS.map(([n, w], i) => <col key={n} style={w === null ? undefined : { width: cols.widths[i] }} />)}</colgroup>
              <thead>
                <tr>{COLUMNS.map(([n, w], i) => (
                  <th key={n}>{n}{w !== null && <ColumnResizer label={n} width={cols.widths[i]} onResize={(px) => cols.resize(i, px)} onReset={() => cols.resetOne(i)} />}</th>
                ))}</tr>
              </thead>
              <tbody>
                {data.items.length === 0 && <tr><td colSpan={8} className={table.empty}>조건에 맞는 회원이 없습니다.</td></tr>}
                {data.items.map((m) => (
                  <tr key={String(m.MEMBER_ID)} className={table.clickable} onClick={() => navigate(`/members/${m.MEMBER_NO}`)}>
                    <td className={table.nowrap}><Link to={`/members/${m.MEMBER_NO}`} onClick={(e) => e.stopPropagation()}>{m.MEMBER_NO}</Link></td>
                    <td>{m.MEMBER_NM ?? "-"}</td>
                    <td>{m.EMAIL_MASKED ?? "-"}</td>
                    <td className={table.nowrap}>{m.MOBILE_PHONE_MASKED ?? "-"}</td>
                    <td className={table.nowrap}>
                      <span className={m.MEMBER_STATUS_CD === "ACTIVE" ? undefined : table.badgeStrong}>{label(MEMBER_STATUS, m.MEMBER_STATUS_CD)}</span>
                      {m.TEST_ACCOUNT_YN === "Y" && <span className={table.badge}>테스트</span>}
                    </td>
                    <td>{m.GRADE_CD ?? "-"}{m.MANUAL_GRADE_YN === "Y" && <span className={table.badge}>수동</span>}{m.MEMBER_TYPE_CD !== "GENERAL" && <span className={table.badge}>{label(MEMBER_TYPE, m.MEMBER_TYPE_CD)}</span>}</td>
                    <td className={table.nowrap}>{String(m.JOINED_AT ?? "").slice(0, 10)}</td>
                    <td className={table.nowrap}>{shortDateTime(m.LAST_LOGIN_AT)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <Pagination page={data.page} size={data.size} total={data.totalCnt} sizes={[50, 100]} onPage={(p) => sf.go({ page: String(p) })} onSize={(s) => sf.go({ size: String(s), page: "1" })} />
        </section>
      )}
      {dl && data && (
        <PiiDownloadDialog title="회원 개인정보 다운로드" groups={MEMBER_DOWNLOAD_GROUPS} totalCnt={data.totalCnt} condition={data.condition}
          marketingNote="마케팅 사유: 문자 광고에 동의하지 않은 회원의 휴대폰, 이메일 광고에 동의하지 않은 회원의 이메일은 비워서 받습니다 (IM-694 A)."
          onDownload={(g, r, pw) => downloadMembers(query, g, r, pw)} onClose={() => setDl(false)} onDone={setDlDone} />
      )}
    </>
  );
}
