import { useQuery } from "@tanstack/react-query";
import { PaymentTabs } from "./PaymentTabs";
import { can, useMe } from "../../lib/session";
import { errorText } from "../../lib/errors";
import { fetchPaymentEnvironment, paymentEnvironmentName } from "../../lib/payments";
import { SectionCard } from "../../components/ui/SectionCard";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";
import table from "../../components/ui/Table.module.css";

const value = (v: unknown) => v == null ? "미제공" : String(v);
const configured = (v: boolean | undefined) => v == null ? "미확인" : v ? "설정됨" : "설정되지 않음";
export function PaymentEnvironmentPage() {
  const { data: me } = useMe();
  const allowed = can(me, "PAY_PAYMENT");
  const { data, error, isFetching, refetch } = useQuery({ queryKey: ["paymentEnvironment"], queryFn: fetchPaymentEnvironment, enabled: allowed, retry: false });
  return <>
    <div className={styles.pageHead}><h1 className={styles.title}>결제 환경·웹훅</h1></div>
    <PaymentTabs />
    {error && <p className={form.alert} role="alert">결제 환경 조회 실패: {errorText(error)} · 현재 연결 상태는 미확인입니다.</p>}
    {!allowed && <p className={form.small}>결제 조회 권한이 필요합니다.</p>}
    <SectionCard title="결제 환경" tools={<button type="button" className={form.textLink} onClick={() => void refetch()} disabled={!allowed || isFetching}>새로 조회</button>}>
      <p className={form.small} role="status">현재 PG: {error ? "미확인" : data ? paymentEnvironmentName(data.pg) : isFetching ? "조회 중…" : "미확인"} · 테스트 결제는 실제 금액을 청구하지 않습니다.</p>
      <dl className={table.dl}>
        <dt>토스 서버 키 설정 여부</dt><dd>{error ? "미확인" : configured(data?.keys?.secretKeyConfigured)}</dd>
        <dt>토스 클라이언트 키 설정 여부</dt><dd>{error ? "미확인" : configured(data?.keys?.clientKeyConfigured)}</dd>
        <dt>웹훅 보안 키 설정 여부</dt><dd>{error ? "미확인" : configured(data?.keys?.webhookSecurityKeyConfigured)}</dd>
      </dl>
      {!error && data && <div className={table.wrap}><table className={table.table}><thead><tr><th>PG</th><th>환경</th><th>연동 상태</th><th>마지막 성공</th><th>마지막 실패</th><th>승인</th><th>취소</th><th>실패</th><th>웹훅</th><th>마지막 호출 결과</th></tr></thead>
        <tbody>{data.providers?.map((p) => <tr key={`${p.pgCd}-${p.pgEnvironmentCd}`}><td>{p.pgCd}</td><td>{paymentEnvironmentName(p.pgEnvironmentCd)}</td><td>{value(p.connectionStatus)}</td><td>{value(p.lastSuccessAt)}</td><td>{value(p.lastFailureAt)}</td><td>{value(p.approvedCount)}</td><td>{value(p.canceledCount)}</td><td>{value(p.failedCount)}</td><td>{value(p.webhookCount)}</td><td>{value(p.lastResultCode)}</td></tr>)}</tbody>
      </table>{!data.providers?.length && <p className={form.small}>PG별 집계 미제공</p>}</div>}
    </SectionCard>
    <SectionCard title="웹훅 수신 한도"><dl className={table.dl}>
      <dt>실행 서버 적용값 (주소당 1분)</dt><dd>{error ? "미확인" : value(data?.webhook?.limitPerMinute)}</dd>
      <dt>서버를 켠 뒤 거절한 수</dt><dd>{error ? "미확인" : value(data?.webhook?.rejectedSinceStartup)}</dd>
      <dt>최근 1시간 한도 초과 거절 수</dt><dd>{error || !data ? "미확인" : data.webhook?.rejectedLastHour == null ? "집계하지 않음" : value(data.webhook.rejectedLastHour)}</dd>
    </dl><p className={form.small}>서버를 켠 뒤 거절한 수는 서버 재시작 시 초기화됩니다. 웹훅 수신 건수와 검토 대기 건수는 별개입니다. 조회 실패 시 연결 성공이나 0건으로 표시하지 않습니다.</p></SectionCard>
  </>;
}
