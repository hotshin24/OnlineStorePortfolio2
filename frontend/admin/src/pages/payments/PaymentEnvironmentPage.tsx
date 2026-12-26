import { PaymentTabs } from "./PaymentTabs";
import { PG } from "../../config/codes";
import { SectionCard } from "../../components/ui/SectionCard";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";
import table from "../../components/ui/Table.module.css";

export function PaymentEnvironmentPage() {
  return <>
    <div className={styles.pageHead}><h1 className={styles.title}>결제 환경·웹훅 한도</h1></div>
    <PaymentTabs />
    <SectionCard title="결제 환경">
      <p className={form.small}>실행 서버의 결제사별 데모 여부 조회가 제공되지 않았습니다. 아래 상태로 실제 결제 연결을 판단할 수 없습니다.</p>
      <table className={table.table}><thead><tr><th>결제사</th><th>현재 환경</th></tr></thead>
        <tbody>{PG.map(([code, name]) => <tr key={code}><td>{name}</td><td>미확인 · 조회 미제공</td></tr>)}</tbody>
      </table>
    </SectionCard>
    <SectionCard title="웹훅 수신 한도">
      <dl className={table.dl}>
        <dt>정해진 한도</dt><dd>한 주소당 1분 300건</dd>
        <dt>실행 서버 적용값</dt><dd>미확인 · 조회 미제공</dd>
        <dt>최근 1시간 한도 초과 거절 수</dt><dd>집계 미제공</dd>
      </dl>
      <p className={form.small}>수신 제한은 웹훅 검토 목록의 조회 건수, 처리 재시도 횟수와 별개입니다.</p>
    </SectionCard>
  </>;
}
