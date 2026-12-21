import { useState } from "react";
import { Link, useParams, useSearchParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { SectionCard } from "../../components/ui/SectionCard";
import { can, useMe } from "../../lib/session";
import { errorText } from "../../lib/errors";
import { dt, fetchUser, nowLocal, type Row } from "../../lib/adminAccounts";
import { PERMISSION_CHANGE_REASON_ALL, PERMISSION_CHANGE_TYPE, REVOKE_REASON, SCOPE_TYPE, label } from "../../config/codes";
import { ActionDialog, ContactDialog, GrantRoleDialog, GrantScopeDialog, PeriodDialog, RevokeDialog } from "./AccountDialogs";
import { StatusBadge } from "./AdminUserListPage";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";
import { Loading } from "../../components/ui/Loading";

// 관리자 15 관리자 계정 상세 (설계 계정 화면 ② 9~14, 화면 IM-723 A). 상세 조회는 접속 기록 VIEW, 정보주체 ADMIN_SELF (AD-48 A)
type Open =
  | { k: "action"; a: "suspend" | "unlock" | "password-reset" | "retire" } | { k: "contact" } | { k: "role" } | { k: "scope" }
  | { k: "period" | "revoke"; kind: "roles" | "scopes"; row: Row } | null;
const s = (v: unknown) => (v === null || v === undefined || v === "" ? "-" : String(v));

/** 지금 효력: 회수되지 않았고 기간 안 */
function state(r: Row): string {
  if (r.revokedAt) return `회수 ${dt(r.revokedAt)} (${label(REVOKE_REASON, r.revocationReasonCd) || s(r.revocationReasonCd)})`;
  const now = nowLocal();
  if (String(r.validFromAt).slice(0, 19) > now) return "시작 전";
  if (r.validToAt && String(r.validToAt).slice(0, 19) <= now) return "기간 끝남";
  return "효력 있음";
}
const open = (r: Row) => !r.revokedAt && !(r.validToAt && String(r.validToAt).slice(0, 19) <= nowLocal());
const period = (r: Row) => `${dt(r.validFromAt)} ~ ${r.validToAt ? dt(r.validToAt) : "기한 없음"}`;
const target = (r: Row) => (r.allTargetYn === "Y" ? "전체" : String(r.warehouseNm ?? r.brandNm ?? r.warehouseId ?? r.brandId ?? "-"));

export function AdminUserDetailPage() {
  const id = Number(useParams().id);
  const [sp] = useSearchParams();
  const { data: me } = useMe();
  const write = can(me, "SYS_ADMIN_USER", "WRITE");
  const self = me?.adminUserId === id;
  const q = useQuery({ queryKey: ["adminUser", id], queryFn: () => fetchUser(id) });
  const [o, setO] = useState<Open>(null);
  const [notice, setNotice] = useState(sp.get("issued") ? "계정을 발급했습니다 (대기). 임시 비밀번호는 등록한 휴대폰으로 문자 발송했습니다." : "");
  const u = q.data;
  const done = (t: string) => { setO(null); setNotice(t); };
  const btn = (text: string, k: Open) => <button type="button" className={styles.toolSmall} onClick={() => setO(k)}>{text}</button>;
  if (!u) return (q.isError ? <p className={styles.muted}>{errorText(q.error)}</p> : <Loading />);
  const retired = u.adminUserStatusCd === "RETIRED";
  const act = write && !self && !retired;
  const roles = u.roles ?? [];
  const scopes = u.scopes ?? [];

  return (
    <>
      <Link to="/admin-users" className={styles.back}>← 관리자 계정 목록</Link>
      <div className={styles.head}>
        <h1 className={styles.title}>{u.adminNm} ({u.loginId}) <StatusBadge st={u.adminUserStatusCd} lock={u.lockReasonCd} /></h1>
        <p className={styles.sub}>
          사번 {s(u.employeeNo)} · 휴대폰 {s(u.mobilePhoneMasked)} · 이메일 {s(u.emailMasked)} · 비밀번호 변경 {dt(u.passwordChangedAt)} · 마지막 로그인 {dt(u.lastLoginAt)}
        </p>
      </div>
      {self && <p className={form.small}>내 계정입니다. 본인 계정의 상태·역할·범위·연락처는 다른 계정·권한 관리자가 바꿉니다.</p>}
      {notice && <p className={form.notice} role="status">{notice}</p>}
      <div className={styles.grid}>
        <SectionCard title="계정 상태" tools={act ? (
          <>
            {u.adminUserStatusCd !== "LOCKED" && btn("정지", { k: "action", a: "suspend" })}
            {u.adminUserStatusCd === "LOCKED" && u.lockReasonCd !== "FAILED_ATTEMPT_LIMIT" && btn("잠금 해제", { k: "action", a: "unlock" })}
            {btn("비밀번호 재설정", { k: "action", a: "password-reset" })}
            {btn("퇴사", { k: "action", a: "retire" })}
          </>
        ) : null}>
          <dl className={table.dl}>
            <dt>상태</dt><dd><StatusBadge st={u.adminUserStatusCd} lock={u.lockReasonCd} /> <span className={styles.muted}>{dt(u.statusChangedAt)}</span></dd>
            <dt>연속 로그인 실패</dt><dd>{s(u.consecutiveAuthenticationFailureCnt)}회 {u.lastAuthenticationFailedAt ? `(마지막 ${dt(u.lastAuthenticationFailedAt)})` : ""}</dd>
            <dt>발급</dt><dd>{dt(u.createdAt)}</dd>
            {retired && <><dt>연락처 파기 예정</dt><dd>{s(u.piiRetentionEndDt)}</dd></>}
          </dl>
          {u.lockReasonCd === "FAILED_ATTEMPT_LIMIT" && <p className={form.small}>인증 실패 초과 잠금은 비밀번호 재설정으로 풉니다 (AD-47 A).</p>}
        </SectionCard>
        <SectionCard title="연락처" tools={act ? btn("바꾸기", { k: "contact" }) : null}>
          <dl className={table.dl}>
            <dt>휴대폰</dt><dd>{s(u.mobilePhoneMasked)}</dd>
            <dt>회사 이메일</dt><dd>{s(u.emailMasked)}</dd>
          </dl>
          <p className={form.small}>바꾸면 이 관리자의 로그인이 끊깁니다. 2차 인증번호는 바뀐 휴대폰으로 갑니다.</p>
        </SectionCard>
      </div>
      <SectionCard title="역할" tools={act ? btn("역할 부여", { k: "role" }) : null}>
        <div className={table.wrap}>
          <table className={table.table}>
            <thead><tr><th>역할</th><th>유효 기간</th><th>상태</th><th>부여자</th>{act && <th />}</tr></thead>
            <tbody>
              {roles.length === 0 && <tr><td colSpan={5} className={table.empty}>역할이 없습니다.</td></tr>}
              {roles.map((r) => (
                <tr key={String(r.adminUserRoleId)}>
                  <td>{s(r.roleNm)} <span className={styles.muted}>{s(r.roleCd)}</span></td>
                  <td className={table.nowrap}>{period(r)}</td>
                  <td>{state(r)}</td>
                  <td>{s(r.grantedByAdminNm)}</td>
                  {act && <td className={table.nowrap}>{open(r) && <>{btn("기간", { k: "period", kind: "roles", row: r })} {btn("회수", { k: "revoke", kind: "roles", row: r })}</>}</td>}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </SectionCard>
      <SectionCard title="담당 범위" tools={act ? btn("범위 부여", { k: "scope" }) : null}>
        <p className={form.small}>창고 범위는 재고·출고 화면에서, 브랜드 범위는 상품·가격 화면에서 볼 수 있는 대상을 정합니다. 상위 브랜드는 하위 라인을 포함합니다.</p>
        <div className={table.wrap}>
          <table className={table.table}>
            <thead><tr><th>유형</th><th>대상</th><th>유효 기간</th><th>상태</th><th>부여자</th>{act && <th />}</tr></thead>
            <tbody>
              {scopes.length === 0 && <tr><td colSpan={6} className={table.empty}>담당 범위가 없습니다.</td></tr>}
              {scopes.map((r) => (
                <tr key={String(r.adminUserScopeId)}>
                  <td className={table.nowrap}>{label(SCOPE_TYPE, r.scopeTypeCd) || s(r.scopeTypeCd)}</td>
                  <td>{target(r)}</td>
                  <td className={table.nowrap}>{period(r)}</td>
                  <td>{state(r)}</td>
                  <td>{s(r.grantedByAdminNm)}</td>
                  {act && <td className={table.nowrap}>{open(r) && <>{btn("기간", { k: "period", kind: "scopes", row: r })} {btn("회수", { k: "revoke", kind: "scopes", row: r })}</>}</td>}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </SectionCard>
      <SectionCard title="권한 변경 이력 (최근 50)">
        <div className={table.wrap}>
          <table className={table.table}>
            <thead><tr><th className={table.nowrap}>일시</th><th>유형</th><th>대상</th><th>사유</th><th>처리자</th></tr></thead>
            <tbody>
              {(u.hists ?? []).length === 0 && <tr><td colSpan={5} className={table.empty}>이력이 없습니다.</td></tr>}
              {(u.hists ?? []).map((h) => (
                <tr key={String(h.adminAccessRightChangeHistId)}>
                  <td className={table.nowrap}>{dt(h.processedAt)}</td>
                  <td>{label(PERMISSION_CHANGE_TYPE, h.accessRightChangeTypeCd) || s(h.accessRightChangeTypeCd)}</td>
                  <td>{h.roleNm ? String(h.roleNm) : h.scopeTypeCd ? `${label(SCOPE_TYPE, h.scopeTypeCd)} ${target(h)}` : "-"}</td>
                  <td>{label(PERMISSION_CHANGE_REASON_ALL, h.reasonCd) || s(h.reasonCd)}{h.reasonCn ? <><br /><span className={styles.muted}>{String(h.reasonCn)}</span></> : null}</td>
                  <td>{h.processedByAdminNm ? String(h.processedByAdminNm) : "시스템"}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </SectionCard>
      {o?.k === "action" && <ActionDialog u={u} action={o.a} onClose={() => setO(null)} onDone={done} />}
      {o?.k === "contact" && <ContactDialog u={u} onClose={() => setO(null)} onDone={done} />}
      {o?.k === "role" && <GrantRoleDialog u={u} onClose={() => setO(null)} onDone={done} />}
      {o?.k === "scope" && <GrantScopeDialog u={u} onClose={() => setO(null)} onDone={done} />}
      {o?.k === "period" && <PeriodDialog u={u} kind={o.kind} row={o.row} onClose={() => setO(null)} onDone={done} />}
      {o?.k === "revoke" && <RevokeDialog u={u} kind={o.kind} row={o.row} onClose={() => setO(null)} onDone={done} />}
    </>
  );
}
