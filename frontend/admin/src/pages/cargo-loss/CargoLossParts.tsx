import { allReceived, daysLeft, type ClaimItem, type ClaimRow } from "../../lib/cargoLoss";
import { label, LOSS_CLAIM_STATUS } from "../../config/codes";
import form from "../../components/ui/Form.module.css";
import table from "../../components/ui/Table.module.css";

/** 작성 중은 승인을 기다리는지, 승인받고 아직 내지 않았는지를 나눠 보인다. DB의 상태는 셋 다 DRAFT다 */
export function ClaimState({ c }: { c: ClaimRow }) {
  const text = c.lossClaimStatusCd !== "DRAFT" ? label(LOSS_CLAIM_STATUS, c.lossClaimStatusCd) : c.approvedAt ? "승인됨, 아직 청구 전" : c.requestedAt ? "승인 대기" : "작성 중";
  return <span className={table.badge}>{text}</span>;
}

/** 아직 청구하지 않은 것만 기한을 재촉한다 */
export function DueNote({ c }: { c: ClaimRow }) {
  if (c.lossClaimStatusCd !== "DRAFT") return null;
  const n = daysLeft(c.claimDueDt);
  return n > 7 ? null : <span className={table.badgeStrong}>{n < 0 ? `${-n}일 지남` : n === 0 ? "오늘까지" : `${n}일 남음`}</span>;
}

/** 상세와 승인 창이 함께 쓴다. 다 받았다는 상품을 잃었다고 청구하면 승인하는 사람이 먼저 알아야 한다 */
export const ReceivedNote = ({ items }: { items: ClaimItem[] }) => (
  <>
    {items.some(allReceived) && <p className={form.alert}><strong>모두 받은 상품입니다.</strong> 파손이면 까닭과 증빙을 확인하세요. (표에 "모두 받음"으로 적은 상품)</p>}
    <p className={form.small}>받은 수량은 그 입고 예정으로 받은 모두입니다. 한 예정을 여러 배에 나눠 실었으면 그 배들의 합입니다.</p>
  </>
);
