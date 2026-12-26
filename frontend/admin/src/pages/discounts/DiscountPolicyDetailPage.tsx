import { useState } from "react";
import { Link, useLocation, useParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { InfoList } from "../../components/ui/InfoList";
import { Loading } from "../../components/ui/Loading";
import { SectionCard } from "../../components/ui/SectionCard";
import {
  COUPON_ISSUE_METHOD, COUPON_LIMIT_PERIOD, DISCOUNT_APPROVAL_STATUS, DISCOUNT_APPROVAL_TRIGGER, DISCOUNT_APPROVAL_TYPE, DISCOUNT_EXCLUSION_REASON, DISCOUNT_INCLUSION, DISCOUNT_REJECTION_REASON, DISCOUNT_STATUS, DISCOUNT_STOP_REASON,
  DISCOUNT_TARGET_TYPE, DISCOUNT_TYPE, label,
} from "../../config/codes";
import { isApiError } from "../../lib/api";
import { benefitText, costText, fetchPolicy, issuedText, requestedChanges, targetName, usageText, who, type PolicyAction } from "../../lib/discounts";
import { errorText } from "../../lib/errors";
import { dateTime, num, won } from "../../lib/format";
import { ChangeDialog, ChangeTable, DecideDialog, GrantDialog, RevokeRequestDialog, StopDialog } from "./DiscountDialogs";
import { can, useMe } from "../../lib/session";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";
import own from "../../components/ui/FormSections.module.css";

// 할인 정책 상세 (22번, 태그 트리 05 3-4). actions에 없는 단추는 권한이 없는 것이라 숨기고, 글이 있으면 끈 채 까닭을 보인다.
export function DiscountPolicyDetailPage() {
  const { policyNo = "" } = useParams();
  const passed = (useLocation().state as { notice?: string } | null)?.notice ?? "";
  const [open, setOpen] = useState<PolicyAction | null>(null);
  const [notice, setNotice] = useState(passed);
  const { data: me } = useMe();
  const { data: d, error } = useQuery({ queryKey: ["discountPolicy", policyNo], queryFn: () => fetchPolicy(policyNo) });

  const back = <Link to="/discounts" className={styles.back}>← 할인 정책 목록</Link>;
  if (error && !d) return <>{back}<h1 className={styles.title}>할인 정책 {policyNo}</h1><p className={form.alert} role="alert">{isApiError(error) && error.status === 404 ? "할인 정책을 찾을 수 없습니다." : errorText(error)}</p></>;
  if (!d) return <>{back}<h1 className={styles.title}>할인 정책 {policyNo}</h1><Loading /></>;

  const p = d.policy;
  const pending = d.approvals.find((a) => a.approvalStatusCd === "PENDING");
  const past = d.approvals.filter((a) => a !== pending);
  const why = (a: PolicyAction) => d.actions[a];
  const button = (a: PolicyAction, text: string) =>
    a in d.actions && <button key={a} type="button" className={styles.toolSmall} disabled={why(a) !== null} aria-describedby={why(a) === null ? undefined : `why-${a}`} onClick={() => setOpen(a)}>{text}</button>;
  const blocked = (list: [PolicyAction, string][]) => list.map(([a, text]) => why(a) && <p key={a} id={`why-${a}`} className={`${form.small} ${own.why}`}>{text}: {why(a)}</p>);
  const dialog = { d, onClose: () => setOpen(null), onDone: (t: string) => { setNotice(t); setOpen(null); } };
  // 시작한 뒤에는 고칠 수 있는 칸이 적은 창으로 (서버가 둘 중 하나만 허락한다)
  const running = d.actions.change === null;
  const stopText = p.useYn === "Y" ? "사용 중지" : "남은 쿠폰 거두기";
  const canStop = p.useYn === "Y" || ("stopAndRevoke" in d.actions && p.issuedCouponRevokedYn === "Y" && d.availableCouponCnt > 0);

  return (
    <>
      {back}
      <h1 className={styles.title}>{p.managementNm} <span className={table.badge}>{label(DISCOUNT_STATUS, p.displayStatusCd)}</span></h1>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {error && <p className={form.alert} role="alert">{errorText(error)}</p>}
      {p.budgetExhaustedAt && <p className={form.alert}>예산을 다 써서 새 주문에 적용하지 않습니다. ({dateTime(p.budgetExhaustedAt)})</p>}
      <div className={own.stack}>
        {d.approvals.length > 0 && (
          <SectionCard title="결재" tools={pending && <>{button("approve", "승인")}{button("reject", "반려")}{button("revokeRequest", "요청 거두기")}</>}>
            {pending ? (
              <>
                {blocked([["approve", "승인·반려"], ...(why("approve") ? [] : [["reject", "반려"] as [PolicyAction, string]]), ["revokeRequest", "요청 거두기"]])}
                <InfoList rows={[
                  ["요청", `${label(DISCOUNT_APPROVAL_TYPE, pending.approvalRequestTypeCd)} · ${who(pending.requestedByAdminUserId, pending.requestedByAdminNm)} · ${dateTime(pending.requestedAt)}`], ["요청 사유", pending.requestReasonDesc],
                  ["결재가 필요한 까닭", label(DISCOUNT_APPROVAL_TRIGGER, pending.approvalTriggerCd)], ["최대 할인 비용", costText(pending.maxDiscountCostAmt, pending.discountCostBasisCd)],
                ]} />
                {pending.approvalRequestTypeCd === "CHANGE_AFTER_START" && <div className={styles.gapTop}><ChangeTable rows={requestedChanges(d, pending)} /></div>}
              </>
            ) : <p className={styles.muted}>기다리는 결재가 없습니다.</p>}
            {past.length > 0 && (
              <div className={`${table.wrap} ${styles.gapTop}`} tabIndex={0} role="region" aria-label="지난 결재">
                <table className={table.table}>
                  <thead><tr><th>회차</th><th>요청</th><th>요청 사유</th><th>최대 할인 비용</th><th>결정</th><th>까닭과 의견</th></tr></thead>
                  <tbody>
                    {past.map((a) => (
                      <tr key={a.discountPolicyApprovalHistId}>
                        <td className={table.nowrap}>{a.approvalRoundSn}회</td>
                        <td>{label(DISCOUNT_APPROVAL_TYPE, a.approvalRequestTypeCd)}<div className={styles.muted}>{who(a.requestedByAdminUserId, a.requestedByAdminNm)} · {dateTime(a.requestedAt)}</div></td>
                        <td>{a.requestReasonDesc}</td>
                        <td>{costText(a.maxDiscountCostAmt, a.discountCostBasisCd)}</td>
                        <td>{label(DISCOUNT_APPROVAL_STATUS, a.approvalStatusCd)}<div className={styles.muted}>{who(a.decidedByAdminUserId, a.decidedByAdminNm)} · {dateTime(a.decidedAt)}</div></td>
                        <td>{a.rejectionReasonCd && `${label(DISCOUNT_REJECTION_REASON, a.rejectionReasonCd)}. `}{a.decisionCommentDesc ?? (a.rejectionReasonCd ? "" : "-")}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </SectionCard>
        )}

        <SectionCard title="혜택과 발급" tools={<>{running ? button("change", "고치기") : "update" in d.actions && (why("update") === null ? <Link to={`/discounts/${p.discountPolicyNo}/edit`} className={styles.toolSmall}>고치기</Link> : button("update", "고치기"))}{button("grant", "쿠폰 지급")}</>}>
          {blocked([...(running ? [] : [["update", "고치기"] as [PolicyAction, string]]), ["grant", "쿠폰 지급"]])}
          <InfoList rows={[
            ["정책 번호", p.discountPolicyNo], ["종류", label(DISCOUNT_TYPE, p.discountPolicyTypeCd)], ["혜택", benefitText(p)], ["최소 구매 금액", p.minPurchaseAmt ? won(p.minPurchaseAmt) : "없음"],
            ["함께 쓰기", `등급 할인 ${p.gradeDiscountStackableYn === "Y" ? "됨" : "안 됨"} · 임직원 할인 ${p.employeeDiscountStackableYn === "Y" ? "됨" : "안 됨"}`],
            ["발급 기간", `${dateTime(p.policyStartAt)} ~ ${dateTime(p.policyEndAt)}`], ["사용 기간", usageText(p)], ["발급 방법", `${label(COUPON_ISSUE_METHOD, p.defaultIssueMethodCd)}${p.publicCouponCd ? ` · 코드 ${p.publicCouponCd}` : ""}`],
            ["발급 / 한도", issuedText(p)], ["1인 한도", p.perMemberIssueLimitQty ? `${label(COUPON_LIMIT_PERIOD, p.perMemberLimitPeriodCd)} ${num(p.perMemberIssueLimitQty)}장` : "없음"], ["고객이 지금 가진 쿠폰", <>{num(d.availableCouponCnt)}장 · {can(me, "PRM_MEMBER_COUPON") && <Link to={`/discounts/member-coupons?policyNo=${p.discountPolicyNo}`}>회원 쿠폰 보기</Link>}</>],
            ["예산", p.budgetAmt === null ? "정하지 않음" : won(p.budgetAmt)],
          ]} />
        </SectionCard>

        <SectionCard title="대상과 회원 조건">
          <InfoList rows={[
            ["가입 일수", p.newMemberJoinDayCnt ? `가입 ${p.newMemberJoinDayCnt}일 안` : "조건 없음"], ["첫 구매", p.firstPurchaseOnlyYn === "Y" ? "첫 구매 회원만" : "조건 없음"], ["다시 가입한 회원", p.rejoinRestrictionAppliedYn === "Y" ? "신규 혜택 제한 기간이면 제외" : "제한 없음"],
          ]} />
          {d.targets.length === 0 ? <p className={styles.muted}>모든 상품에 씁니다.</p> : (
            <div className={`${table.wrap} ${styles.gapTop}`} tabIndex={0} role="region" aria-label="대상">
              <table className={table.table}>
                <thead><tr><th>구분</th><th>유형</th><th>대상</th><th>제외 까닭</th></tr></thead>
                <tbody>{d.targets.map((t) => <tr key={t.discountPolicyTargetId}><td className={table.nowrap}>{label(DISCOUNT_INCLUSION, t.inclusionTypeCd)}</td><td className={table.nowrap}>{label(DISCOUNT_TARGET_TYPE, t.targetTypeCd)}</td><td>{targetName(t)}</td><td>{t.exclusionReasonCd ? label(DISCOUNT_EXCLUSION_REASON, t.exclusionReasonCd) : "-"}</td></tr>)}</tbody>
              </table>
            </div>
          )}
        </SectionCard>

        <SectionCard title="고객에게 보이는 글"><InfoList rows={[["표시 이름", p.customerDisplayNm], ["유의 사항", p.noticeDesc ?? "없음"]]} /></SectionCard>

        <SectionCard title="운영" tools={canStop && button("stop", stopText)}>
          {canStop && blocked([["stop", stopText]])}
          <InfoList rows={[
            ["등록", who(p.registeredByAdminUserId, p.registeredByAdminNm)],
            ...(p.stoppedAt ? ([["중지", `${dateTime(p.stoppedAt)} · ${label(DISCOUNT_STOP_REASON, p.stopReasonCd)}${p.stopDetailDesc ? ` · ${p.stopDetailDesc}` : ""}`], ["준 쿠폰", p.issuedCouponRevokedYn === "Y" ? `거둠${d.availableCouponCnt > 0 ? ` (아직 ${num(d.availableCouponCnt)}장 남음)` : ""}` : "기한까지 쓸 수 있음"]] as [string, string][]) : []),
          ]} />
        </SectionCard>
      </div>
      {(open === "approve" || open === "reject") && pending && <DecideDialog {...dialog} pending={pending} reject={open === "reject"} />}
      {open === "revokeRequest" && <RevokeRequestDialog {...dialog} />}
      {open === "change" && <ChangeDialog {...dialog} />}
      {open === "stop" && <StopDialog {...dialog} />}
      {open === "grant" && <GrantDialog {...dialog} />}
    </>
  );
}
