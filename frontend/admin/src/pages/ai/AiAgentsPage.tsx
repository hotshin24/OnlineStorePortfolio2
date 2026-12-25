import { Link } from "react-router";
import { Loading } from "../../components/ui/Loading";
import { AGENT_PLACE } from "../../config/aiMenu";
import { useAgentsQuery } from "../../lib/ai";
import { errorText } from "../../lib/errors";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// AI 업무 도우미 안내 (AI메뉴-4 A): 내가 쓸 수 있는 도우미가 무슨 일을 하고 어느 화면에 있는지. 목록은 서버가 권한으로 정한다
export function AiAgentsPage() {
  const { data, error } = useAgentsQuery();
  return (
    <>
      <h1 className={styles.title}>AI 업무 도우미 안내</h1>
      <p className={form.notice}>AI의 답은 틀릴 수 있습니다. 저장, 승인, 환불은 언제나 사람이 합니다. 여기에는 내 권한으로 쓸 수 있는 도우미만 나옵니다.</p>
      {error ? <p className={form.alert} role="alert">{errorText(error)}</p> : !data ? <Loading /> : data.length === 0 ? <p>쓸 수 있는 도우미가 없습니다.</p> : (
        <div className={table.wrap}>
          <table className={table.table}>
            <caption className={form.srOnly}>내가 쓸 수 있는 AI 도우미</caption>
            <thead><tr><th scope="col">도우미</th><th scope="col">하는 일</th><th scope="col">있는 곳</th></tr></thead>
            <tbody>
              {data.map((a) => {
                const p = AGENT_PLACE[a.agentCd];
                return (
                  <tr key={a.agentCd}>
                    <th scope="row">{a.agentNm}</th>
                    <td>{p?.does ?? "-"}</td>
                    <td>{p?.to ? <Link to={p.to}>{p.where}</Link> : (p?.where ?? "-")}</td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      )}
    </>
  );
}
