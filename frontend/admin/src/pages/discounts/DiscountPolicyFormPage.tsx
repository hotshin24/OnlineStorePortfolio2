import { useState, type FormEvent, type ReactNode } from "react";
import { Link, useNavigate, useParams } from "react-router";
import { useMutation, useQuery } from "@tanstack/react-query";
import { MemoField, SelectField } from "../../components/ui/DialogParts";
import { InfoList } from "../../components/ui/InfoList";
import { Loading } from "../../components/ui/Loading";
import { COUPON_ISSUE_METHOD, COUPON_ISSUE_METHOD_PICK, COUPON_LIMIT_PERIOD, COUPON_USAGE_PERIOD, DISCOUNT_APPROVAL_TRIGGER, DISCOUNT_BENEFIT, DISCOUNT_TYPE, label } from "../../config/codes";
import { isApiError } from "../../lib/api";
import {
  blanks, checkPolicy, costText, createPolicy, EMPTY_FORM, fetchPolicy, FORM_LABEL, formOf, inputOf, updatePolicy, useDiscountAction, type Checked, type PolicyDetail, type PolicyForm,
} from "../../lib/discounts";
import { errorText } from "../../lib/errors";
import { TargetEditor } from "./TargetEditor";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import own from "../../components/ui/FormSections.module.css";

// 쿠폰 정책 등록·고치기 (22번, 태그 트리 05 3-3, IM-1406 A: 한 쪽에서, 고른 종류에 맞는 칸만).
// [확인하기]로 서버의 판정(결재 필요, 최대 비용)을 본 뒤에만 저장한다. 확인 뒤 칸을 바꾸면 결과를 지운다.

export function DiscountPolicyNewPage() {
  return <PolicyFormView title="쿠폰 정책 등록" back="/discounts" start={EMPTY_FORM} />;
}

export function DiscountPolicyEditPage() {
  const { policyNo = "" } = useParams();
  const { data: d, error } = useQuery({ queryKey: ["discountPolicy", policyNo], queryFn: () => fetchPolicy(policyNo) });
  const back = `/discounts/${policyNo}`;
  const shell = (body: ReactNode) => <><Link to={back} className={styles.back}>← 할인 정책 {policyNo}</Link><h1 className={styles.title}>쿠폰 정책 고치기</h1>{body}</>;
  if (error && !d) return shell(<p className={form.alert} role="alert">{isApiError(error) && error.status === 404 ? "할인 정책을 찾을 수 없습니다." : errorText(error)}</p>);
  if (!d) return shell(<Loading />);
  // 고칠 수 없으면 폼을 열지 않는다. 고치던 중에 막히면(시작됨 등) 쓴 값을 잃지 않게 폼은 그대로 두고 저장 때 서버가 알린다
  return <PolicyFormView key={policyNo} title="쿠폰 정책 고치기" back={back} start={formOf(d)} saved={d} blocked={"update" in d.actions ? d.actions.update : "이 정책을 고칠 권한이 없습니다."} />;
}

/** 대상은 이름을 빼고 견준다 */
const sameKey = (f: PolicyForm, k: keyof PolicyForm) => JSON.stringify(k === "targets" ? inputOf(f).targets : f[k]);

function PolicyFormView({ title, back, start, saved, blocked }: { title: string; back: string; start: PolicyForm; saved?: PolicyDetail; blocked?: string | null }) {
  const navigate = useNavigate();
  const [giftType, setGiftType] = useState(false);
  const [f, setF] = useState(start);
  const [base, setBase] = useState({ form: start, rowVer: saved?.policy.rowVer });   // 고치기 시작한 때의 값
  const [closed] = useState(blocked);
  const [reason, setReason] = useState("");
  const [checked, setChecked] = useState<{ key: string; r: Checked } | null>(null);
  const key = JSON.stringify(inputOf(f));
  const result = checked?.key === key ? checked.r : null;
  const missing = blanks(f);
  const put = (x: Partial<PolicyForm>) => setF((o) => ({ ...o, ...x }));
  const no = saved?.policy.discountPolicyNo;

  const check = useMutation({ mutationFn: async () => ({ key, r: await checkPolicy(inputOf(f)) }), onSuccess: setChecked });
  const save = useDiscountAction(
    () => (no ? updatePolicy(no, base.rowVer!, inputOf(f, reason)) : createPolicy(inputOf(f, reason))),
    (r) => navigate(`/discounts/${r.policy.discountPolicyNo}`, { state: { notice: r.policy.approvalStatusCd === "PENDING" ? "저장하고 결재를 올렸습니다. 승인되어야 시작합니다." : "저장했습니다. 발급 시작 일시에 시작합니다." } }),
  );
  if (closed) return <><Link to={back} className={styles.back}>← 할인 정책 {no}</Link><h1 className={styles.title}>{title}</h1><p className={form.notice}>{closed}</p></>;

  // 고치는 사이 다른 사람이 먼저 저장했으면 무엇이 달라졌는지 보이고, 확인한 뒤에만 새 버전으로 저장한다
  const moved = saved && saved.policy.rowVer !== base.rowVer;
  const theirs = moved ? (Object.keys(FORM_LABEL) as (keyof PolicyForm)[]).filter((k) => sameKey(start, k) !== sameKey(base.form, k)) : [];
  const text = (k: keyof PolicyForm, extra: { max?: number; hint?: string; numeric?: boolean } = {}) => (
    <label className={form.field}>
      <span>{FORM_LABEL[k]}{extra.hint && ` (${extra.hint})`}</span>
      <input className={form.control} value={String(f[k])} maxLength={extra.max} inputMode={extra.numeric ? "decimal" : undefined} autoComplete="off" onChange={(e) => put({ [k]: e.target.value })} />
    </label>
  );
  const when = (k: "startAt" | "endAt" | "usageEndAt") => (
    <label className={form.field}>
      <span>{FORM_LABEL[k]} (필수)</span>
      <input type="datetime-local" className={form.control} value={f[k]} onChange={(e) => put({ [k]: e.target.value })} />
    </label>
  );
  const tick = (k: "gradeStackable" | "employeeStackable" | "firstPurchaseOnly" | "rejoinRestrictionApplied") => (
    <label className={form.check}><input type="checkbox" checked={f[k]} onChange={(e) => put({ [k]: e.target.checked })} />{FORM_LABEL[k]}</label>
  );
  const benefits = DISCOUNT_BENEFIT.filter(([c]) => c !== "FREE_SHIPPING" || f.typeCd === "DELIVERY_FEE_COUPON");
  const needReason = result?.approvalRequired && !(saved && saved.policy.approvalStatusCd === "APPROVED");
  const submit = (e: FormEvent) => {
    e.preventDefault();
    if (!result) {
      if (missing.length === 0 && !check.isPending) check.mutate();
    } else if (!moved && (!needReason || reason.trim() !== "")) save.mutate(undefined);
  };

  return (
    <>
      <Link to={back} className={styles.back}>← {no ? `할인 정책 ${no}` : "할인 정책 목록"}</Link>
      <h1 className={styles.title}>{title}</h1>
      {!no && <div className={styles.tools} aria-label="등록할 할인 유형">
        <button type="button" className={styles.cancel} aria-pressed={!giftType} onClick={() => setGiftType(false)}>쿠폰</button>
        <button type="button" className={styles.cancel} aria-pressed={giftType} onClick={() => setGiftType(true)}>사은품 유형</button>
      </div>}
      {giftType ? <section className={own.section} aria-label="사은품 유형 등록">
        <h2>사은품 유형 등록</h2>
        <p className={form.notice}>사은품 행사 등록·심사·시작은 서버 계약 확정 대기 중입니다. 현재 등록할 수 없습니다.</p>
        <fieldset disabled>
          <legend>등록에 필요한 정보 (서버 연결 전)</legend>
          <div className={own.row}>
            <label className={form.field}><span>사은품</span><select className={form.control}><option>서버 연결 대기</option></select></label>
            <label className={form.field}><span>대체 사은품</span><select className={form.control}><option>서버 연결 대기</option></select></label>
            <label className={form.field}><span>최소 구매 금액</span><input className={form.control} type="number" /></label>
            <label className={form.field}><span>예산</span><input className={form.control} type="number" /></label>
            <label className={form.field}><span>지급 한도</span><input className={form.control} type="number" /></label>
          </div>
          <button type="button" className={styles.ok}>등록 (연결 대기)</button>
        </fieldset>
        <p className={form.small}>한 주문의 사은품은 전량 함께 발송합니다. 재고가 부족해도 구매 상품의 출고를 늦추지 않으며, 사은품은 확보 후 배송비 없이 따로 발송합니다.</p>
      </section> : <form className={own.stack} onSubmit={submit}>
        <fieldset className={own.section}>
          <legend>쿠폰 종류</legend>
          <div className={own.radios}>
            {DISCOUNT_TYPE.map(([c, name]) => (
              <label key={c} className={form.check}>
                <input type="radio" name="type" checked={f.typeCd === c} disabled={!!no} onChange={() => put({ typeCd: c, ...(c !== "DELIVERY_FEE_COUPON" && f.benefitMethodCd === "FREE_SHIPPING" ? { benefitMethodCd: "RATE" } : {}) })} />{name}
              </label>
            ))}
          </div>
          <p className={form.small}>저장한 뒤에는 종류를 바꿀 수 없습니다. 즉시 할인, 사은품 행사 등 다른 할인은 준비 중입니다.</p>
        </fieldset>

        <fieldset className={own.section}>
          <legend>이름과 안내</legend>
          <div className={own.row}>
            <div className={own.wide}>{text("managementNm", { max: 100, hint: "필수, 관리자만 봄" })}</div>
            <div className={own.wide}>{text("customerDisplayNm", { max: 50, hint: "필수" })}</div>
          </div>
          <div className={styles.gapTop}><MemoField label={FORM_LABEL.noticeDesc} value={f.noticeDesc} onChange={(v) => put({ noticeDesc: v })} maxLength={667} /></div>
        </fieldset>

        <fieldset className={own.section}>
          <legend>혜택</legend>
          <div className={own.row}>
            <SelectField label={FORM_LABEL.benefitMethodCd} value={f.benefitMethodCd} onChange={(v) => put({ benefitMethodCd: v })} list={benefits} />
            {f.benefitMethodCd === "FIXED_AMOUNT" && text("discountAmt", { numeric: true, hint: "원, 필수" })}
            {f.benefitMethodCd === "RATE" && <>{text("discountRt", { numeric: true, hint: "%, 필수" })}{text("maxDiscountAmt", { numeric: true, hint: "원" })}</>}
            {text("minPurchaseAmt", { numeric: true, hint: "원" })}
          </div>
          <div className={own.row}>{tick("gradeStackable")}{tick("employeeStackable")}</div>
        </fieldset>

        <fieldset className={own.section}>
          <legend>발급과 사용</legend>
          <div className={own.row}>{when("startAt")}{when("endAt")}</div>
          <div className={own.row}>
            <SelectField label={FORM_LABEL.usagePeriodMethodCd} value={f.usagePeriodMethodCd} onChange={(v) => put({ usagePeriodMethodCd: v })} list={COUPON_USAGE_PERIOD} />
            {f.usagePeriodMethodCd === "DAYS_AFTER_ISSUE" ? text("usageDayCnt", { numeric: true, hint: "일, 필수" }) : when("usageEndAt")}
          </div>
          <div className={own.row}>
            <SelectField label={FORM_LABEL.issueMethodCd} value={f.issueMethodCd} onChange={(v) => put({ issueMethodCd: v })} list={COUPON_ISSUE_METHOD_PICK.some(([c]) => c === f.issueMethodCd) ? COUPON_ISSUE_METHOD_PICK : COUPON_ISSUE_METHOD} />
            {f.issueMethodCd === "CODE_ENTRY" && text("publicCouponCd", { max: 30, hint: "영문과 숫자 4~30자, 필수" })}
          </div>
          <p className={form.small}>자동 발급과 고객 다운로드는 준비 중입니다.</p>
          <div className={own.row}>
            {text("maxIssueQty", { numeric: true, hint: "장" })}
            {text("perMemberLimitQty", { numeric: true, hint: "장" })}
            <SelectField label={FORM_LABEL.perMemberLimitPeriodCd} value={f.perMemberLimitPeriodCd} onChange={(v) => put({ perMemberLimitPeriodCd: v })} list={COUPON_LIMIT_PERIOD} empty="없음" />
          </div>
        </fieldset>

        <fieldset className={own.section}>
          <legend>대상과 회원 조건</legend>
          <TargetEditor value={f.targets} onChange={(targets) => put({ targets })} />
          <div className={own.row}>{text("newMemberJoinDayCnt", { numeric: true, hint: "가입하고 며칠 안" })}{tick("firstPurchaseOnly")}{tick("rejoinRestrictionApplied")}</div>
          <p className={form.small}>임직원 제외와 회원 등급 조건은 준비 중입니다.</p>
        </fieldset>

        <fieldset className={own.section}>
          <legend>예산</legend>
          <div className={own.row}>{text("budgetAmt", { numeric: true, hint: "원. 비우면 예산을 정하지 않음" })}</div>
        </fieldset>

        <section className={own.section} aria-labelledby="check-title">
          <h2 id="check-title">저장 전 확인</h2>
          <div aria-live="polite">
            {!result && checked && <p className={form.small}>확인한 뒤 내용이 바뀌었습니다. 다시 확인하세요.</p>}
            {!result && !checked && <p className={form.small}>결재가 필요한지와 최대 비용을 확인한 뒤 저장합니다.</p>}
            {missing.length > 0 && <p className={form.small}>비었거나 숫자가 아닌 칸: {missing.join(", ")}</p>}
            {result && <InfoList rows={[["결재", result.approvalRequired ? `필요함. ${label(DISCOUNT_APPROVAL_TRIGGER, result.approvalTriggerCd)}` : "필요 없음"], ["최대 할인 비용", costText(result.maxDiscountCostAmt, result.costBasisCd)]]} />}
          </div>
          {result?.approvalRequired && (
            <div className={styles.gapTop}>
              {!needReason && <p className={form.small}>이미 승인받은 조건보다 커지지 않으면 다시 결재받지 않습니다. 커졌으면 요청 사유가 필요합니다.</p>}
              <MemoField label={needReason ? "결재 요청 사유 (필수)" : "결재 요청 사유"} value={reason} onChange={setReason} maxLength={334} />
            </div>
          )}
          {(check.error || save.error) && <p className={form.alert} role="alert">{errorText(save.error ?? check.error)}</p>}
          {moved && (
            <div className={form.notice}>
              <strong>고치는 사이 다른 사람이 먼저 저장했습니다.</strong>
              {theirs.length > 0 ? `달라진 칸: ${theirs.map((k) => FORM_LABEL[k]).join(", ")}. ` : "달라진 칸은 없습니다(상태만 바뀜). "}내가 쓴 값은 그대로 있습니다.{" "}
              <button type="button" className={form.textLink} onClick={() => setBase({ form: start, rowVer: saved.policy.rowVer })}>확인했고, 내가 쓴 값으로 저장하겠습니다</button>{" · "}
              <button type="button" className={form.textLink} onClick={() => { setF(start); setBase({ form: start, rowVer: saved.policy.rowVer }); }}>저장된 값으로 되돌리기</button>
            </div>
          )}
          <div className={styles.tools}>
            <Link to={back} className={styles.cancel}>취소</Link>
            {result ? (
              <button type="submit" className={styles.ok} disabled={save.isPending || moved || (needReason && reason.trim() === "")}>{save.isPending ? "저장 중…" : needReason ? "저장하고 결재 올리기" : "저장"}</button>
            ) : (
              <button type="submit" className={styles.ok} disabled={missing.length > 0 || check.isPending}>{check.isPending ? "확인 중…" : "확인하기"}</button>
            )}
          </div>
        </section>
      </form>}
    </>
  );
}
