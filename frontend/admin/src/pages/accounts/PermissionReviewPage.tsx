import { useState } from "react";
import { Link } from "react-router";
import { useMutation, useQuery } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { DialogActions, MemoField } from "../../components/ui/DialogParts";
import { can, useMe } from "../../lib/session";
import { errorText } from "../../lib/errors";
import { completeReview, dt, fetchReview, useAccountRefresh } from "../../lib/adminAccounts";
import { RoleTabs } from "./RoleTabs";
import { StatusBadge } from "./AdminUserListPage";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";
import { LoadingRow } from "../../components/ui/Loading";

/** 서버 범위 요약 "WAREHOUSE:1, BRAND:ALL" → "창고 1, 브랜드 전체" (대상 ID는 관리자 계정 상세에서 이름으로 봄) */
const scopeText = (v: string | null) => (v ? v.replace(/WAREHOUSE:/g, "창고 ").replace(/BRAND:/g, "브랜드 ").replace(/ ALL/g, " 전체") : "-");

// 접근 권한 정기 점검 (관리자 AD-25 A 연 1회 이상, 구현 IM-447 A, 화면 IM-723 A). 대상 조회는 역할 READ, 완료는 접속 기록 WRITE
export function PermissionReviewPage() {
  const { data: me } = useMe();
  const canComplete = can(me, "SYS_PII_ACCESS_LOG", "WRITE");
  const q = useQuery({ queryKey: ["permissionReview"], queryFn: fetchReview });
  const [open, setOpen] = useState(false);
  const [notice, setNotice] = useState("");
  const r = q.data;
  return (
    <>
      <div className={styles.pageHead}>
        <h1 className={styles.title}>역할·권한</h1>
        {canComplete && <div className={styles.buttons}><button type="button" className={styles.toolSmall} disabled={!r} onClick={() => setOpen(true)}>점검 완료</button></div>}
      </div>
      <RoleTabs />
      <p className={form.small}>접근 권한은 12개월마다 한 번 이상 점검합니다. 아래 대상(회수되지 않은 역할 부여)을 보고 필요 없는 역할은 관리자 계정 화면에서 회수한 뒤 점검 완료를 남기세요.</p>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {r && (
        <p className={styles.sub}>
          관리자 {r.adminCnt}명 · 대상 {r.targets.length}건 · 개인정보 권한 보유 {r.piiHolderCnt}명 · 인터넷망 차단 권한 보유 {r.isolationHolderCnt}명 ·
          마지막 점검 {dt(r.lastReviewedAt)} · 다음 점검 기한 {r.nextDueDt ?? "-"}
        </p>
      )}
      <div className={table.wrap}>
        <table className={table.table}>
          <thead><tr><th>관리자</th><th>상태</th><th>역할</th><th>유효 기간</th><th>담당 범위</th><th>개인정보</th><th>망 차단</th></tr></thead>
          <tbody>
            {q.isPending && <LoadingRow cols={7} />}
            {q.isError && <tr><td colSpan={7} className={table.empty}>{errorText(q.error)}</td></tr>}
            {(r?.targets ?? []).map((t) => (
              <tr key={t.adminUserRoleId}>
                <td className={table.nowrap}><Link to={`/admin-users/${t.adminUserId}`}>{t.adminNm}</Link> <span className={styles.muted}>{t.loginId}</span></td>
                <td><StatusBadge st={t.adminUserStatusCd} /></td>
                <td className={table.nowrap}>{t.roleNm}{!t.effective && <span className={styles.muted}> (효력 없음)</span>}</td>
                <td className={table.nowrap}>{dt(t.validFromAt)} ~ {t.validToAt ? dt(t.validToAt) : "기한 없음"}</td>
                <td className={table.nowrap}>{scopeText(t.scopes)}</td>
                <td>{t.piiPermission ? "있음" : "-"}</td>
                <td>{t.isolationPermission ? "있음" : "-"}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      {open && r && <CompleteDialog cnt={r.targets.length} onClose={() => setOpen(false)} onDone={(t) => { setOpen(false); setNotice(t); }} />}
    </>
  );
}

function CompleteDialog({ cnt, onClose, onDone }: { cnt: number; onClose: () => void; onDone: (t: string) => void }) {
  const refresh = useAccountRefresh();
  const [memo, setMemo] = useState("");
  const m = useMutation({ mutationFn: () => completeReview(memo.trim() || null), onSettled: refresh, onSuccess: () => onDone("점검 완료를 작업 로그에 남겼습니다.") });
  return (
    <Dialog title="접근 권한 점검 완료" open onClose={onClose} actions={<DialogActions busy={m.isPending} ok okText="점검 완료" onCancel={onClose} formId="review-form" />}>
      <form id="review-form" className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <p>대상 {cnt}건을 점검했다고 남깁니다. 건수는 서버가 저장할 때 다시 셉니다.</p>
        <MemoField label="점검 메모 (500자)" value={memo} onChange={setMemo} maxLength={500} />
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}
