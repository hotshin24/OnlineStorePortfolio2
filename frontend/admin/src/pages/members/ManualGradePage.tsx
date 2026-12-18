import { useState } from "react";
import { Link, useSearchParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { can, useMe } from "../../lib/session";
import { errorText } from "../../lib/errors";
import { fetchGradeState, fetchManualGrades, type GradeState } from "../../lib/members";
import { shortDateTime } from "../../lib/format";
import { label, MEMBER_STATUS } from "../../config/codes";
import { MemberTabs } from "./MemberTabs";
import { EndGradeDialog, ManualGradeDialog } from "./MemberDialogs";
import table from "../../components/ui/Table.module.css";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import { LoadingRow } from "../../components/ui/Loading";

// 관리자 12 수동 등급 쪽 (IM-680 C): 수동 등급 회원을 모아 보고 지정·연장·끝내기. 이름·연락처가 없어 열람 사유·접속 기록이 없다.
// 회원 상세 등급 카드의 단추가 ?memberNo= 로 이 쪽 지정 창을 바로 연다. 쓰기는 (MBR_MEMBER, WRITE) = 최고 관리자 (AD-40 B).
type Open = { k: "assign"; state?: GradeState } | { k: "end"; state: GradeState } | null;

export function ManualGradePage() {
  const { data: me } = useMe();
  const write = can(me, "MBR_MEMBER", "WRITE");
  const [sp, setSp] = useSearchParams();
  const fromDetail = sp.get("memberNo");
  const list = useQuery({ queryKey: ["manualGrades"], queryFn: fetchManualGrades });
  const linked = useQuery({ queryKey: ["gradeState", fromDetail], queryFn: () => fetchGradeState(fromDetail!), enabled: !!fromDetail && write });
  const [open, setOpen] = useState<Open>(null);
  const [notice, setNotice] = useState("");
  const close = () => { setOpen(null); if (fromDetail) setSp({}); };
  const done = (t: string) => { close(); setNotice(t); };
  const current: Open = open ?? (fromDetail && linked.data ? { k: "assign", state: linked.data } : null);
  return (
    <>
      <div className={styles.pageHead}><h1 className={styles.title}>회원 관리</h1></div>
      <MemberTabs manualCnt={list.data?.length} />
      <p className={form.small}>원래 등급보다 높은 등급을 기간을 정해 줍니다. 만료일 다음 날 00:10 배치가 원래 등급으로 되돌립니다 (회원 C-302·C-303). 지정·끝내기는 최고 관리자가 합니다.</p>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {linked.error && <p className={form.alert} role="alert">{errorText(linked.error)}</p>}
      <div className={styles.countRow}>
        <p className={styles.count}>수동 등급 회원 <b>{list.data?.length ?? 0}</b>명 (만료일 이른 순)</p>
        {write && <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "assign" })}>수동 등급 지정</button>}
      </div>
      {list.error && <p className={form.alert} role="alert">{errorText(list.error)}</p>}
      <div className={table.wrap}>
        <table className={table.table}>
          <thead><tr><th>회원번호</th><th>상태</th><th>지금 등급</th><th>원래 등급</th><th>적용</th><th>만료일</th><th>사유</th>{write && <th>처리</th>}</tr></thead>
          <tbody>
            {list.isPending && <LoadingRow cols={8} />}
            {list.data?.length === 0 && <tr><td colSpan={8} className={table.empty}>수동 등급 회원이 없습니다.</td></tr>}
            {(list.data ?? []).map((s) => (
              <tr key={s.memberNo}>
                <td className={table.nowrap}>{can(me, "MBR_MEMBER") ? <Link to={`/members/${s.memberNo}`}>{s.memberNo}</Link> : s.memberNo}</td>
                <td>{label(MEMBER_STATUS, s.memberStatusCd)}</td>
                <td><b>{s.gradeCd}</b></td>
                <td>{s.baseGradeCd ?? "-"}</td>
                <td className={table.nowrap}>{shortDateTime(s.gradeAppliedAt)}</td>
                <td className={table.nowrap}>{s.manualGradeEndDt}</td>
                <td className={table.nowrap}>{s.manualGradeReasonDesc ?? "-"}</td>
                {write && (
                  <td><div className={styles.rowTools}>
                    <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "assign", state: s })}>연장·바꾸기</button>
                    <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "end", state: s })}>끝내기</button>
                  </div></td>
                )}
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      {current?.k === "assign" && <ManualGradeDialog key={current.state?.memberNo ?? "new"} start={current.state} onClose={close} onDone={done} />}
      {current?.k === "end" && <EndGradeDialog state={current.state} onClose={close} onDone={done} />}
    </>
  );
}
