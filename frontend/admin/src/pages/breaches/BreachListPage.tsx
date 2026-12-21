import { useState } from "react";
import { useNavigate } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { can, useMe } from "../../lib/session";
import { errorText } from "../../lib/errors";
import { fetchBreaches } from "../../lib/breaches";
import { dt } from "../../lib/audit";
import { Loading, LoadingRow } from "../../components/ui/Loading";
import { RegisterDialog } from "./BreachDialogs";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";

// 개인정보 유출 대응 목록 (시스템 SY-44 A, 알림 NT-31 A, API IM-898 A·IM-899 A, 화면 IM-902 A 새 메뉴). 사고 하나 = 작업 로그 단계 여러 행
export function BreachListPage() {
  const navigate = useNavigate();
  const { data: me } = useMe();
  const q = useQuery({ queryKey: ["breaches"], queryFn: fetchBreaches });
  const [open, setOpen] = useState(false);
  return (
    <>
      <div className={styles.pageHead}>
        <h1 className={styles.title}>개인정보 유출 대응</h1>
        {can(me, "SYS_PII_BREACH", "WRITE") && <div className={styles.buttons}><button type="button" className={styles.toolSmall} onClick={() => setOpen(true)}>사고 등록</button></div>}
      </div>
      <p className={form.small}>사고를 등록하고 통지 대상을 올리면, 대상을 올리지 않은 다른 최고 관리자가 확인하고 통지를 보냅니다. 단계마다 작업 로그가 남고 고치거나 지울 수 없습니다.</p>
      {q.isError && <p className={form.alert} role="alert">{errorText(q.error)}</p>}
      {!q.data && !q.isError && <Loading />}
      <div className={table.wrap}>
        <table className={table.table}>
          <thead><tr><th>사고 번호</th><th>제목</th><th className={table.nowrap}>처음 기록</th><th className={table.nowrap}>마지막 기록</th><th>단계 수</th><th className={table.nowrap}>통지 발송</th></tr></thead>
          <tbody>
            {q.isFetching && !q.data && <LoadingRow cols={6} />}
            {q.data?.length === 0 && <tr><td colSpan={6} className={table.empty}>등록된 사고가 없습니다.</td></tr>}
            {q.data?.map((r) => (
              <tr key={String(r.incidentNo)} className={table.clickable} onClick={() => navigate(`/pii-breaches/${String(r.incidentNo)}`)}>
                <td className={table.nowrap}>{String(r.incidentNo)}</td><td>{String(r.title ?? "-")}</td>
                <td className={table.nowrap}>{dt(r.firstLoggedAt)}</td><td className={table.nowrap}>{dt(r.lastLoggedAt)}</td>
                <td>{String(r.stepCnt)}</td><td className={table.nowrap}>{r.lastNoticeSentAt ? dt(r.lastNoticeSentAt) : "미발송"}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      {open && <RegisterDialog onClose={() => setOpen(false)} onDone={(no) => navigate(`/pii-breaches/${no}`)} />}
    </>
  );
}
