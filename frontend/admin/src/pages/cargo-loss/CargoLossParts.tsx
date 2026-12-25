import { daysLeft, type ClaimRow } from "../../lib/cargoLoss";
import { label, LOSS_CLAIM_STATUS } from "../../config/codes";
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
