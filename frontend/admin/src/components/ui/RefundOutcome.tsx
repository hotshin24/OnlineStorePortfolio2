import { useQuery } from "@tanstack/react-query";
import { REFUND_STATE, label } from "../../config/codes";
import { won } from "../../lib/format";
import { fetchRefundStatus } from "../../lib/refundStatus";
import form from "./Form.module.css";
import styles from "./Page.module.css";

// 환불을 만든 뒤에 보이는 것 (새 공용, 환불화면 승인 조건 ⑤⑦): 요청됨 · 처리 중 · 완료 · 실패 · 결과 미확인을 나눠 보인다.

const TEXT: Record<string, string> = {
  REQUESTED: "환불을 요청했습니다. 아직 고객에게 돌려준 것은 아닙니다.",
  PROCESSING: "환불을 처리하고 있습니다. 아직 끝나지 않았습니다.",
  SUCCEEDED: "환불이 끝났습니다.",
  FAILED: "환불이 실패했습니다. 결제 담당에게 알리세요.",
  UNKNOWN: "결제사의 답을 받지 못해 돈이 돌아갔는지 아직 모릅니다. 자동으로 다시 확인합니다. 다시 환불하지 마세요.",
  ON_HOLD: "환불이 보류됐습니다. 결제 담당이 확인해야 합니다.",
};
const WAITING = ["REQUESTED", "PROCESSING", "UNKNOWN"];
const TRIES = 10;   // 3초마다, 30초까지만 다시 읽는다

export function RefundProgress({ id, amt }: { id: number | null; amt: number }) {
  const q = useQuery({
    queryKey: ["refundStatus", id], queryFn: () => fetchRefundStatus(id!), enabled: id !== null, gcTime: 0, retry: false,
    refetchInterval: (x) => (x.state.dataUpdateCount + x.state.errorUpdateCount < TRIES && (!x.state.data || WAITING.includes(x.state.data.stateCd)) ? 3000 : false),
  });
  if (id === null) return <p className={form.notice} role="status">돌려줄 금액이 없어 환불 요청은 만들지 않았습니다.</p>;
  const cd = q.data?.stateCd ?? "REQUESTED";
  const bad = cd !== "REQUESTED" && cd !== "PROCESSING" && cd !== "SUCCEEDED";
  return (
    <>
      <p className={bad ? form.alert : form.notice} role={bad ? "alert" : "status"}>
        환불 {won(amt)} · <b>{label(REFUND_STATE, cd)}</b>. {TEXT[cd] ?? "결제 담당에게 확인하세요."}
      </p>
      {q.error && <p className={form.small}>지금 상태를 다시 읽지 못했습니다. 마지막으로 확인한 상태입니다.</p>}
      {!bad && cd !== "SUCCEEDED" && <p className={form.small}>이 창을 닫아도 환불은 계속 처리됩니다. 결과는 주문 상세의 결제·환불에서 볼 수 있습니다.</p>}
    </>
  );
}

/** 저장을 보냈지만 응답을 못 받음: 다시 보내지 않고 먼저 저장됐는지 확인하게 한다 */
export function UnknownResult({ checking, failed, onCheck }: { checking: boolean; failed?: boolean; onCheck: () => void }) {
  return (
    <div className={form.alert} role="alert">
      <p>결과를 확인하지 못했습니다. 저장됐을 수도 있으니 다시 보내지 말고 먼저 확인하세요.</p>
      {failed && !checking && <p>지금은 확인하지 못했습니다. 잠시 뒤 다시 눌러 주세요.</p>}
      <button type="button" className={styles.tool} disabled={checking} onClick={onCheck}>{checking ? "확인 중…" : "저장됐는지 확인"}</button>
    </div>
  );
}

export const MAYBE_SAVED = "그 사이 이 상품의 처리 내용이 바뀌었습니다. 방금 보낸 것이 저장됐을 수 있습니다. 이 창을 닫고 처리된 수량을 확인하세요.";
export const NOT_SAVED = "저장되지 않았습니다. 내용을 다시 확인하고 저장하세요.";
