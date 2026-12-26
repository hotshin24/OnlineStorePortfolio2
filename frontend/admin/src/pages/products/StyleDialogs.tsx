import { useState } from "react";
import { useMutation } from "@tanstack/react-query";
import { useStyleRefresh } from "../../lib/useStyleRefresh";
import { daysAgo } from "../../lib/format";
import { Dialog } from "../../components/ui/Dialog";
import { DialogActions, MemoField, SelectField } from "../../components/ui/DialogParts";
import { errorText } from "../../lib/errors";
import {
  addColor, addSku, approveColor, approveStyle, approvedBasicEditable, changeStage, colorEditable, columnCodes, createStyle, groupCodes, rejectColor, rejectStyle,
  requestInspection, requestRevision, REVISION_SENT, updateOriginalStyle, revisionMode, styleEditable, toLocal, toRevisionColumns, updateBasic, updateColor, updateSaleDetail, updateSizeNotice, updateSku, type BasicBody, type StyleOptions,
} from "../../lib/products";
import type { Row } from "../../lib/orders";
import { label, type CodeList } from "../../config/codes";
import { HideNote } from "./LifecycleDialogs";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

// 관리자 07 처리 창 (설계 관리자_상품_화면.pdf ①~⑥, 구현 IM-594 A: 구역마다 [편집] 창 하나 = API 하나).
// 화면의 막음은 미리 알려 주는 것이고 최종 판단은 서버(행 버전·상태를 잠근 뒤 다시 확인). 성공·실패 모두 상세를 다시 읽는다.
const FORM = "style-dialog-form";

type Close = { onClose: () => void; onDone: (text: string) => void };


function Problem({ text }: { text: string | null | undefined }) {
  return text ? (
    <p className={form.alert} role="alert">
      {text}
    </p>
  ) : null;
}

function Text({ label: l, value, onChange, disabled, placeholder, maxLength }: {
  label: string; value: string; onChange: (v: string) => void; disabled?: boolean; placeholder?: string; maxLength?: number;
}) {
  return (
    <label className={form.field}>
      <span>{l}</span>
      <input className={form.control} value={value} onChange={(e) => onChange(e.target.value)} disabled={disabled} placeholder={placeholder} maxLength={maxLength} />
    </label>
  );
}

function When({ label: l, value, onChange, disabled }: { label: string; value: string; onChange: (v: string) => void; disabled?: boolean }) {
  return (
    <label className={form.field}>
      <span>{l}</span>
      <input type="datetime-local" className={form.control} value={value} onChange={(e) => onChange(e.target.value)} disabled={disabled} />
    </label>
  );
}

function Day({ label: l, value, onChange, disabled }: { label: string; value: string; onChange: (v: string) => void; disabled?: boolean }) {
  return (
    <label className={form.field}>
      <span>{l}</span>
      <input type="date" className={form.control} value={value} onChange={(e) => onChange(e.target.value)} disabled={disabled} />
    </label>
  );
}

function Num({ label: l, value, onChange, disabled }: { label: string; value: string; onChange: (v: string) => void; disabled?: boolean }) {
  return (
    <label className={form.field}>
      <span>{l}</span>
      <input className={form.control} inputMode="numeric" value={value} onChange={(e) => onChange(e.target.value.replace(/[^0-9]/g, ""))} disabled={disabled} />
    </label>
  );
}

function Check({ label: l, checked, onChange, disabled }: { label: string; checked: boolean; onChange: (v: boolean) => void; disabled?: boolean }) {
  return (
    <label className={form.check}>
      <input type="checkbox" checked={checked} onChange={(e) => onChange(e.target.checked)} disabled={disabled} />
      {l}
    </label>
  );
}

/** Select를 끌 수 있게 (공용 SelectField에는 disabled가 없어 여기서) */
function Pick({ label: l, value, onChange, list, empty, disabled }: {
  label: string; value: string; onChange: (v: string) => void; list: CodeList; empty?: string; disabled?: boolean;
}) {
  if (!disabled) return <SelectField label={l} value={value} onChange={onChange} list={list} empty={empty} />;
  return (
    <label className={form.field}>
      <span>{l}</span>
      <input className={form.control} value={value ? label(list, value) : (empty ?? "-")} disabled />
    </label>
  );
}

const num = (v: string): number | null => (v === "" ? null : Number(v));
const yn = (b: boolean) => (b ? "Y" : "N");
const orNull = (v: string) => (v.trim() === "" ? null : v.trim());

// ---------------------------------------------------------------- ① 기본 정보·⑥ 판매 기간·공개 (생성과 수정 같은 창)

/** 관리 분류 대 → 중 → 소 (소분류만 저장) */
function CategoryPicker({ o, value, onChange, disabled, sameMiddleOf }: {
  o: StyleOptions | undefined; value: string; onChange: (v: string) => void; disabled?: boolean; sameMiddleOf?: string;
}) {
  const cats = o?.categories ?? [];
  const byId = new Map(cats.map((c) => [String(c.CATEGORY_ID), c]));
  const byPath = new Map(cats.map((c) => [String(c.CATEGORY_PATH_KEY_VAL), c]));
  const cur = byId.get(value);
  const mid = cur ? byPath.get(String(cur.PARENT_CATEGORY_PATH_KEY_VAL)) : undefined;
  const big = mid ? byPath.get(String(mid.PARENT_CATEGORY_PATH_KEY_VAL)) : undefined;
  const [l1, setL1] = useState(big ? String(big.CATEGORY_PATH_KEY_VAL) : "");
  const [l2, setL2] = useState(mid ? String(mid.CATEGORY_PATH_KEY_VAL) : "");
  const use = (c: Row) => c.USE_YN === "Y";
  // 승인 전 수정은 같은 중분류 안에서만 (PC-22 A)
  const lockMid = sameMiddleOf ? String(byId.get(sameMiddleOf)?.PARENT_CATEGORY_PATH_KEY_VAL ?? "") : "";
  const list1 = cats.filter((c) => c.CATEGORY_LEVEL_VAL === 1 && use(c)).map((c) => [String(c.CATEGORY_PATH_KEY_VAL), String(c.CATEGORY_NM)] as const);
  const list2 = cats.filter((c) => c.CATEGORY_LEVEL_VAL === 2 && use(c) && c.PARENT_CATEGORY_PATH_KEY_VAL === l1)
    .map((c) => [String(c.CATEGORY_PATH_KEY_VAL), String(c.CATEGORY_NM)] as const);
  const mid2 = lockMid || l2;
  const list3 = cats.filter((c) => c.CATEGORY_LEVEL_VAL === 3 && (use(c) || String(c.CATEGORY_ID) === value) && c.PARENT_CATEGORY_PATH_KEY_VAL === mid2)
    .map((c) => [String(c.CATEGORY_ID), String(c.CATEGORY_NM)] as const);
  return (
    <div className={styles.pair}>
      {!lockMid && (
        <>
          <Pick label="대분류" value={l1} onChange={(v) => (setL1(v), setL2(""), onChange(""))} list={list1} empty="고르세요" disabled={disabled} />
          <Pick label="중분류" value={l2} onChange={(v) => (setL2(v), onChange(""))} list={list2} empty="고르세요" disabled={disabled} />
        </>
      )}
      <Pick label={lockMid ? `소분류 (${mid?.CATEGORY_NM ?? ""} 안에서)` : "소분류"} value={value} onChange={onChange} list={list3} empty="고르세요" disabled={disabled} />
    </div>
  );
}

/** 스타일 등록 (품번 발급, IM-181 A) 또는 기본 정보 수정. 승인 뒤에는 판매 기간·공개·채널·담당 MD만 (IM-191 A) */
export function StyleBasicDialog({ options: o, style: s, onClose, onDone }: {
  options: StyleOptions | undefined; style?: Row; onClose: () => void; onDone: (id: number, text: string) => void;
}) {
  const refresh = useStyleRefresh();
  const creating = !s;
  const opsOnly = !!s && approvedBasicEditable(s);
  const locked = !!s && !opsOnly && !styleEditable(s);
  const fixed = opsOnly || locked;
  // 승인된 스타일의 상품명은 수정안으로 (관리자 08, IM-611 A). 진행 중 수정안이 있으면 상품명은 잠금
  const nameByRevision = opsOnly && s.REGISTRATION_STATUS_CD === "APPROVED";
  const [today] = useState(() => daysAgo(0));
  const [brand, setBrand] = useState(String(s?.BRAND_ID ?? ""));
  const [season, setSeason] = useState(String(s?.SEASON_ID ?? ""));
  const [category, setCategory] = useState(String(s?.CATEGORY_ID ?? ""));
  const [nm, setNm] = useState(String(s?.STYLE_NM ?? ""));
  const [origNo, setOrigNo] = useState("");
  const [gender, setGender] = useState(String(s?.TARGET_GENDER_CD ?? ""));
  const [op, setOp] = useState(String(s?.STYLE_OPERATION_TYPE_CD ?? "SEASONAL"));
  const [comp, setComp] = useState(String(s?.STYLE_COMPOSITION_TYPE_CD ?? "SINGLE"));
  const [piece, setPiece] = useState(String(s?.PIECE_QTY ?? "1"));
  const [tax, setTax] = useState(String(s?.TAXATION_TYPE_CD ?? "TAXABLE"));
  const [md, setMd] = useState(String(s?.RESPONSIBLE_MD_ADMIN_USER_ID ?? ""));
  const [saleStart, setSaleStart] = useState(toLocal(s?.SALE_START_AT));
  const [saleEnd, setSaleEnd] = useState(toLocal(s?.SALE_END_AT));
  const [displayStart, setDisplayStart] = useState(toLocal(s?.DISPLAY_START_AT));
  const [pc, setPc] = useState(s ? s.PC_EXPOSURE_YN === "Y" : true);
  const [mw, setMw] = useState(s ? s.MOBILE_WEB_EXPOSURE_YN === "Y" : true);
  const [app, setApp] = useState(s ? s.APP_EXPOSURE_YN === "Y" : true);

  const brands = (o?.brands ?? []).filter((b) => b.USE_YN === "Y" || String(b.BRAND_ID) === brand)
    .map((b) => [String(b.BRAND_ID), `${b.BRAND_NM}${b.BRAND_TYPE_CD === "LINE" ? " (라인)" : ""}`] as const);
  // 새 품번은 사용 중이고 발급 마감 전 시즌만 (PC-239 A)
  const seasons = (o?.seasons ?? []).filter((x) => String(x.SEASON_ID) === season || (x.USE_YN === "Y" && (!x.STYLE_NO_ISSUE_UNTIL_DT || String(x.STYLE_NO_ISSUE_UNTIL_DT) >= today)))
    .map((x) => [String(x.SEASON_ID), `${x.SEASON_CD} ${x.SEASON_NM}`] as const);
  // 담당 MD는 그 브랜드(또는 상위 브랜드)를 담당하는 관리자만 (상품 결정 41 C)
  const parent = String((o?.brands ?? []).find((b) => String(b.BRAND_ID) === brand)?.PARENT_BRAND_ID ?? "");
  const mds = (o?.mds ?? []).filter((m) => {
    const ids = String(m.BRAND_IDS ?? "").split(",");
    return m.ALL_BRAND_YN === "Y" || ids.includes(brand) || (parent !== "" && ids.includes(parent));
  }).map((m) => [String(m.ADMIN_USER_ID), String(m.ADMIN_NM)] as const);

  const body = (): BasicBody => ({
    rowVer: s ? Number(s.ROW_VER) : undefined,
    styleNm: nm.trim(),
    categoryId: Number(category),
    targetGenderCd: gender,
    styleOperationTypeCd: op,
    styleCompositionTypeCd: comp,
    pieceQty: Number(piece),
    taxationTypeCd: tax,
    responsibleMdAdminUserId: md === "" ? null : Number(md),
    saleStartAt: saleStart || null,
    saleEndAt: saleEnd || null,
    displayStartAt: displayStart || null,
    pcExposureYn: yn(pc),
    mobileWebExposureYn: yn(mw),
    appExposureYn: yn(app),
  });
  const m = useMutation({
    mutationFn: async () => {
      if (creating) {
        const c = await createStyle(Number(brand), Number(season), body(), origNo.trim().toUpperCase() || null);
        return { id: c.styleId, text: `품번 ${c.styleNo}을(를) 발급했습니다.${origNo.trim() ? ` 맨 처음 상품 ${origNo.trim().toUpperCase()}에 이었습니다.` : ""}` };
      }
      const newName = nm.trim();
      const nameChanged = nameByRevision && newName !== String(s.STYLE_NM);
      // 판매 기간·공개·채널·담당 MD는 바로, 상품명은 지금 이름으로 저장한 뒤 수정안으로 (IM-191 A, IM-611 A)
      await updateBasic(Number(s.STYLE_ID), nameChanged ? { ...body(), styleNm: String(s.STYLE_NM) } : body());
      if (nameChanged) {
        await requestRevision(Number(s.STYLE_ID), { styleNm: newName });
        return { id: Number(s.STYLE_ID), text: "저장했습니다. 상품명은 수정 심사로 보냈습니다. 요청한 사람이 아닌 승인 권한자가 승인하면 바뀝니다." };
      }
      return { id: Number(s.STYLE_ID), text: "기본 정보를 저장했습니다." };
    },
    onSuccess: (r) => (refresh(), onDone(r.id, r.text)),
    onError: refresh,
  });
  let problem: string | null = null;
  if (saleEnd && saleStart && saleEnd <= saleStart) problem = "판매 종료는 판매 시작보다 늦어야 합니다.";
  else if (displayStart && saleStart && displayStart < saleStart) problem = "공개 시작은 판매 시작보다 이를 수 없습니다.";
  const ok = !locked && (!creating || (brand !== "" && season !== "")) && nm.trim() !== "" && category !== "" && gender !== "" && /^\d+$/.test(piece) && !problem;
  return (
    <Dialog
      title={creating ? "스타일 등록 (품번 발급)" : "기본 정보·판매 기간"}
      open
      wide
      onClose={onClose}
      actions={<DialogActions formId={FORM} busy={m.isPending} ok={ok} okText={creating ? "품번 발급·등록" : "저장"} onCancel={onClose} />}
    >
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <Problem text={m.error ? errorText(m.error) : problem} />
        {locked && <p className={form.notice}>심사 중에는 고칠 수 없습니다.</p>}
        {opsOnly && (
          <p className={form.notice}>
            승인된 스타일은 판매 기간·공개·채널·담당 MD만 바로 고칩니다.{" "}
            {nameByRevision ? "상품명을 바꾸면 수정 심사로 보냅니다." : "진행 중인 수정 심사가 있어 상품명은 그 심사가 끝난 뒤 바꿉니다."}
          </p>
        )}
        <div className={styles.pair}>
          <Pick label="브랜드" value={brand} onChange={(v) => (setBrand(v), setMd(""))} list={brands} empty="고르세요" disabled={!creating} />
          <Pick label="시즌" value={season} onChange={setSeason} list={seasons} empty="고르세요" disabled={!creating} />
        </div>
        {!creating && <p className={form.small}>품번을 발급한 뒤에는 브랜드·시즌을 바꿀 수 없고, 소분류는 같은 중분류 안에서만 옮깁니다.</p>}
        {creating && (
          <Text label="재출시라면 맨 처음 상품 품번 (선택)" value={origNo} onChange={setOrigNo} maxLength={20} placeholder="예: MW25FWKN101 · 같은 브랜드, 승인된 적 있는 상품" />
        )}
        <CategoryPicker o={o} value={category} onChange={setCategory} disabled={fixed} sameMiddleOf={creating ? undefined : String(s.CATEGORY_ID)} />
        <Text label={nameByRevision ? "상품명 (바꾸면 수정 심사)" : "상품명"} value={nm} onChange={setNm} disabled={fixed && !nameByRevision} maxLength={67} placeholder="예: Merino Crew Cardigan" />
        <div className={styles.pair}>
          <Pick label="대상 성별" value={gender} onChange={setGender} list={columnCodes(o, "PRD_STYLE.TARGET_GENDER_CD")} empty="고르세요" disabled={fixed} />
          <Pick label="운영 구분" value={op} onChange={setOp} list={columnCodes(o, "PRD_STYLE.STYLE_OPERATION_TYPE_CD")} disabled={fixed} />
          <Pick label="구성" value={comp} onChange={setComp} list={columnCodes(o, "PRD_STYLE.STYLE_COMPOSITION_TYPE_CD")} disabled={fixed} />
          <Num label="구성품 수" value={piece} onChange={setPiece} disabled={fixed} />
          <Pick label="과세" value={tax} onChange={setTax} list={columnCodes(o, "PRD_STYLE.TAXATION_TYPE_CD")} disabled={fixed} />
          <Pick label="담당 MD" value={md} onChange={setMd} list={mds} empty="없음" disabled={locked} />
        </div>
        <div className={styles.pair}>
          <When label="판매 시작" value={saleStart} onChange={setSaleStart} disabled={locked} />
          <When label="판매 종료 (비우면 없음)" value={saleEnd} onChange={setSaleEnd} disabled={locked} />
          <When label="공개 시작 (비우면 판매 시작)" value={displayStart} onChange={setDisplayStart} disabled={locked} />
        </div>
        <div className={styles.checks}>
          <Check label="PC" checked={pc} onChange={setPc} disabled={locked} />
          <Check label="모바일 웹" checked={mw} onChange={setMw} disabled={locked} />
          <Check label="앱" checked={app} onChange={setApp} disabled={locked} />
        </div>
        {creating && <p className={form.small}>품번은 브랜드 + 시즌 + 중분류 약어 + 일련번호 3자리로 서버가 만듭니다. 상세 콘텐츠·판매 조건 행은 기본값으로 함께 생깁니다.</p>}
      </form>
    </Dialog>
  );
}

// ---------------------------------------------------------------- ④ 판매 조건 (판매 상세)

export function SaleDetailDialog({ options: o, style: s, detail: d, onClose, onDone }: Close & { options: StyleOptions | undefined; style: Row; detail: Row }) {
  const refresh = useStyleRefresh();
  const revising = revisionMode(s);
  const locked = !styleEditable(s) && !revising;
  const [target, setTarget] = useState(String(d.PURCHASE_TARGET_CD ?? "ALL"));
  const [grade, setGrade] = useState(String(d.MIN_PURCHASE_GRADE_CD ?? ""));
  const [perOrder, setPerOrder] = useState(String(d.PER_ORDER_LIMIT_QTY ?? ""));
  const [daily, setDaily] = useState(String(d.DAILY_LIMIT_QTY ?? ""));
  const [total, setTotal] = useState(String(d.PER_MEMBER_TOTAL_LIMIT_QTY ?? ""));
  const [coupon, setCoupon] = useState(d.COUPON_EXCLUDED_YN === "Y");
  const [pointUse, setPointUse] = useState(d.POINT_USE_EXCLUDED_YN === "Y");
  const [pointEarn, setPointEarn] = useState(d.POINT_EARN_EXCLUDED_YN === "Y");
  const [employee, setEmployee] = useState(d.EMPLOYEE_DISCOUNT_EXCLUDED_YN === "Y");
  const [gradeEx, setGradeEx] = useState(d.GRADE_DISCOUNT_EXCLUDED_YN === "Y");
  const [withdrawal, setWithdrawal] = useState(String(d.CONSUMER_WITHDRAWAL_RESTRICTION_CD ?? "NONE"));
  const [notice, setNotice] = useState(String(d.CONSUMER_WITHDRAWAL_RESTRICTION_NOTICE_CN ?? ""));
  const [delivery, setDelivery] = useState(String(d.DELIVERY_TYPE_CD ?? "NORMAL"));
  const [bundle, setBundle] = useState(d.BUNDLE_DELIVERY_YN !== "N");
  const [box, setBox] = useState(String(d.BOX_SIZE_CD ?? ""));
  const separate = delivery === "SEPARATE";
  const m = useMutation({
    mutationFn: async () => {
      const b = {
        rowVer: Number(d.ROW_VER), purchaseTargetCd: target, minPurchaseGradeCd: grade || null, perOrderLimitQty: num(perOrder),
        dailyLimitQty: num(daily), perMemberTotalLimitQty: num(total), couponExcludedYn: yn(coupon), pointUseExcludedYn: yn(pointUse),
        pointEarnExcludedYn: yn(pointEarn), employeeDiscountExcludedYn: yn(employee), gradeDiscountExcludedYn: yn(gradeEx),
        consumerWithdrawalRestrictionCd: withdrawal, consumerWithdrawalRestrictionNoticeCn: orNull(notice), deliveryTypeCd: delivery,
        bundleDeliveryYn: separate ? "N" : yn(bundle), boxSizeCd: box || null,
      };
      if (revising) await requestRevision(Number(s.STYLE_ID), { saleDetail: toRevisionColumns(b), saleDetailRowVersionNo: Number(d.ROW_VER) });
      else await updateSaleDetail(Number(s.STYLE_ID), b);
    },
    onSuccess: () => (refresh(), onDone(revising ? REVISION_SENT : "판매 조건을 저장했습니다.")),
    onError: refresh,
  });
  const restricted = withdrawal !== "NONE";
  const ok = !locked && (!restricted || notice.trim() !== "");
  return (
    <Dialog title={revising ? "판매 조건 수정 요청" : "판매 조건"} open wide onClose={onClose}
      actions={<DialogActions formId={FORM} busy={m.isPending} ok={ok} okText={revising ? "수정 심사 요청" : "저장"} onCancel={onClose} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <Problem text={m.error ? errorText(m.error) : null} />
        <RevisionNotice style={s} />
        <div className={styles.pair}>
          <Pick label="구매 대상" value={target} onChange={setTarget} list={columnCodes(o, "PRD_STYLE_SALE_DETAIL.PURCHASE_TARGET_CD")} disabled={locked} />
          <Pick label="최소 구매 등급" value={grade} onChange={setGrade} list={groupCodes(o, "MEMBER_GRADE")} empty="제한 없음" disabled={locked} />
          <Num label="1회 한도" value={perOrder} onChange={setPerOrder} disabled={locked} />
          <Num label="1일 한도" value={daily} onChange={setDaily} disabled={locked} />
          <Num label="1인 누적 한도" value={total} onChange={setTotal} disabled={locked} />
        </div>
        <fieldset className={form.fieldset}>
          <legend className={form.legend}>혜택 제외</legend>
          <div className={styles.checks}>
            <Check label="쿠폰" checked={coupon} onChange={setCoupon} disabled={locked} />
            <Check label="적립금 사용" checked={pointUse} onChange={setPointUse} disabled={locked} />
            <Check label="적립" checked={pointEarn} onChange={setPointEarn} disabled={locked} />
            <Check label="임직원 할인" checked={employee} onChange={setEmployee} disabled={locked} />
            <Check label="등급 할인" checked={gradeEx} onChange={setGradeEx} disabled={locked} />
          </div>
        </fieldset>
        <Pick label="청약철회 제한" value={withdrawal} onChange={setWithdrawal} list={columnCodes(o, "PRD_STYLE_SALE_DETAIL.CONSUMER_WITHDRAWAL_RESTRICTION_CD")} disabled={locked} />
        {restricted && <MemoField label="제한 고지 문구 (필수)" value={notice} onChange={setNotice} maxLength={333} />}
        <div className={styles.pair}>
          <Pick label="배송 유형" value={delivery} onChange={setDelivery} list={columnCodes(o, "PRD_STYLE_SALE_DETAIL.DELIVERY_TYPE_CD")} disabled={locked} />
          <Pick label="박스 규격" value={box} onChange={setBox} list={columnCodes(o, "PRD_STYLE_SALE_DETAIL.BOX_SIZE_CD")} empty="없음" disabled={locked} />
        </div>
        <Check label={separate ? "묶음 배송 (단독 배송이라 N)" : "다른 상품과 묶음 배송"} checked={!separate && bundle} onChange={setBundle} disabled={locked || separate} />
      </form>
    </Dialog>
  );
}

/** 창 위 안내: 수정안 모드인지, 고칠 수 없는지 */
export function RevisionNotice({ style: s }: { style: Row }) {
  if (revisionMode(s)) return <p className={form.notice}>판매 중인 스타일이라 바뀐 칸만 수정안으로 보냅니다. 수정안은 스타일마다 하나이고, 승인 전에는 고객 화면이 그대로입니다.</p>;
  if (s.REGISTRATION_STATUS_CD === "MODIFICATION_REQUESTED") return <p className={form.notice}>진행 중인 수정 심사가 있습니다. 승인·반려·철회 뒤 다시 요청하세요.</p>;
  if (!styleEditable(s)) return <p className={form.notice}>심사 중에는 고칠 수 없습니다.</p>;
  return null;
}

// ---------------------------------------------------------------- ⑤ 단계·심사

/** 단계는 앞으로만 (기획 → 생산 → 판매 등록, PC-27 A) */
export function StageDialog({ options: o, style: s, onClose, onDone }: Close & { options: StyleOptions | undefined; style: Row }) {
  const refresh = useStyleRefresh();
  const order = ["PLANNING", "PRODUCTION", "SALES_REGISTRATION"];
  const stages = columnCodes(o, "PRD_STYLE.STYLE_STAGE_CD");
  const next = order.slice(order.indexOf(String(s.STYLE_STAGE_CD)) + 1).map((c) => [c, label(stages, c)] as const);
  const [to, setTo] = useState(next[next.length - 1]?.[0] ?? "");
  const m = useMutation({
    mutationFn: () => changeStage(Number(s.STYLE_ID), Number(s.ROW_VER), to),
    onSuccess: () => (refresh(), onDone(`단계를 ${label(stages, to)}(으)로 바꿨습니다.`)),
    onError: refresh,
  });
  return (
    <Dialog title="단계 바꾸기" open onClose={onClose} actions={<DialogActions formId={FORM} busy={m.isPending} ok={to !== ""} okText="바꾸기" onCancel={onClose} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <Problem text={m.error ? errorText(m.error) : null} />
        <p className={styles.lead}>지금 단계: {label(stages, s.STYLE_STAGE_CD)}. 단계는 앞으로만 갑니다.</p>
        <SelectField label="다음 단계" value={to} onChange={setTo} list={next} />
        <p className={form.small}>심사 요청은 판매 등록 단계에서만 할 수 있습니다.</p>
      </form>
    </Dialog>
  );
}

export function InspectionDialog({ style: s, onClose, onDone }: Close & { style: Row }) {
  const refresh = useStyleRefresh();
  const m = useMutation({
    mutationFn: () => requestInspection(Number(s.STYLE_ID), Number(s.ROW_VER)),
    onSuccess: () => (refresh(), onDone("심사를 요청했습니다. 요청한 사람이 아닌 승인 권한자가 승인·반려합니다.")),
    onError: refresh,
  });
  return (
    <Dialog title="심사 요청" open onClose={onClose} actions={<DialogActions formId={FORM} busy={m.isPending} ok okText="심사 요청" onCancel={onClose} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <Problem text={m.error ? errorText(m.error) : null} />
        <p className={styles.lead}>
          {s.STYLE_NO} {s.STYLE_NM}의 심사를 요청합니다. 요청하면 승인·반려 전까지 기본 정보·판매 조건·상세 콘텐츠·컬러·SKU를 고칠 수 없습니다.
        </p>
      </form>
    </Dialog>
  );
}

/** 재출시 연결 바꾸기 (IM-837 A): 승인 전만. 같은 브랜드의 승인된 적 있는 맨 처음 상품 품번, 비우면 끊음 */
export function OriginalStyleDialog({ style: s, current, onClose, onDone }: Close & { style: Row; current: string }) {
  const refresh = useStyleRefresh();
  const [no, setNo] = useState(current);
  const next = no.trim().toUpperCase();
  const m = useMutation({
    mutationFn: () => updateOriginalStyle(Number(s.STYLE_ID), Number(s.ROW_VER), next || null),
    onSuccess: () => (refresh(), onDone(next ? `맨 처음 상품 ${next}에 이었습니다.` : "재출시 연결을 끊었습니다.")),
    onError: refresh,
  });
  return (
    <Dialog title="재출시 연결" open onClose={onClose} actions={<DialogActions formId={FORM} busy={m.isPending} ok={next !== current} okText={next ? "잇기" : "연결 끊기"} onCancel={onClose} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <Problem text={m.error ? errorText(m.error) : null} />
        <p className={form.small}>시즌을 넘겨 다시 내는 상품을 맨 처음 상품에 이으면 판매·후기 기록을 세대로 묶어 봅니다. 같은 브랜드에서 승인된 적 있는 맨 처음 상품만 고를 수 있고, 다시 낸 상품의 품번을 넣으면 맨 처음 품번을 알려 줍니다.</p>
        <Text label="맨 처음 상품 품번 (비우면 연결 끊기)" value={no} onChange={setNo} maxLength={20} placeholder="예: MW25FWKN101" />
      </form>
    </Dialog>
  );
}

/** 스타일 또는 나중 컬러의 승인·반려 (IM-183 A, IM-184 A). 반려는 사유 필수 */
export function DecisionDialog({ target, id, name, approve, onClose, onDone }: Close & {
  target: "style" | "color"; id: number; name: string; approve: boolean;
}) {
  const refresh = useStyleRefresh();
  const [text, setText] = useState("");
  const m = useMutation({
    mutationFn: async () => {
      if (target === "style") return approve ? approveStyle(id, text.trim()) : rejectStyle(id, text.trim());
      return approve ? approveColor(id, text.trim()) : rejectColor(id, text.trim());
    },
    onSuccess: (r) =>
      (refresh(),
      onDone(approve ? `승인했습니다.${r.published ? " 공개 조건이 되어 고객 화면에 공개했습니다." : " 공개 시작 시각에 공개 배치가 공개합니다."}` : "반려했습니다.")),
    onError: refresh,
  });
  const what = target === "style" ? "스타일" : "컬러";
  return (
    <Dialog
      title={`${what} ${approve ? "승인" : "반려"}`}
      open
      onClose={onClose}
      actions={<DialogActions formId={FORM} busy={m.isPending} ok={approve || text.trim() !== ""} okText={approve ? "승인" : "반려"} onCancel={onClose} />}
    >
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <Problem text={m.error ? errorText(m.error) : null} />
        <p className={styles.lead}>{name}</p>
        <MemoField label={approve ? "의견 (선택)" : "반려 사유 (필수)"} value={text} onChange={setText} maxLength={333} />
        {approve && target === "style" && <p className={form.small}>승인하면 그때 있는 컬러도 함께 승인되고, 판매·공개 시작이 지났으면 같은 처리에서 고객 화면에 공개됩니다.</p>}
      </form>
    </Dialog>
  );
}

// ---------------------------------------------------------------- ② 컬러

/** 컬러 추가·수정. 승인된 컬러는 노출·정렬만 바로 고친다 (그 밖 칸은 지금 값 그대로 보내야 서버가 받음) */
export function ColorDialog({ options: o, style: s, color: c, onClose, onDone }: Close & { options: StyleOptions | undefined; style: Row; color?: Row }) {
  const refresh = useStyleRefresh();
  const adding = !c;
  const full = adding || colorEditable(s, c);
  const [colorId, setColorId] = useState(String(c?.COLOR_ID ?? ""));
  const [nm, setNm] = useState(String(c?.COLOR_DISPLAY_NM ?? ""));
  const [display, setDisplay] = useState(c ? c.DISPLAY_YN === "Y" : true);
  const [sort, setSort] = useState(String(c?.SORT_SN ?? ""));
  const [saleStart, setSaleStart] = useState(toLocal(c?.SALE_START_AT));
  const [saleEnd, setSaleEnd] = useState(toLocal(c?.SALE_END_AT));
  const [displayStart, setDisplayStart] = useState(toLocal(c?.DISPLAY_START_AT));
  const [displayEnd, setDisplayEnd] = useState(toLocal(c?.DISPLAY_END_AT));
  const [hex, setHex] = useState(String(c?.COLOR_SWATCH_HEX_VAL ?? ""));
  const [pre, setPre] = useState(c?.PREORDER_YN === "Y");
  const [preStart, setPreStart] = useState(toLocal(c?.PREORDER_START_AT));
  const [preEnd, setPreEnd] = useState(toLocal(c?.PREORDER_END_AT));
  const [shipFrom, setShipFrom] = useState(String(c?.SHIPMENT_EXPECTED_START_DT ?? "").slice(0, 10));
  const [shipTo, setShipTo] = useState(String(c?.SHIPMENT_EXPECTED_END_DT ?? "").slice(0, 10));
  const [height, setHeight] = useState(String(c?.FITTING_MODEL_HEIGHT_CM_VAL ?? ""));
  const [weight, setWeight] = useState(String(c?.FITTING_MODEL_WEIGHT_KG_VAL ?? ""));
  const [fitSize, setFitSize] = useState(String(c?.FITTING_SIZE_CD ?? ""));
  const masters = (o?.colors ?? []).map((x) => [String(x.COLOR_ID), `${x.COLOR_CD} ${x.COLOR_NM}`] as const);
  const m = useMutation({
    mutationFn: () => {
      const b = {
        colorId: adding ? Number(colorId) : undefined, rowVer: c ? Number(c.ROW_VER) : undefined, colorDisplayNm: nm.trim(),
        displayYn: yn(display), sortSn: num(sort), saleStartAt: saleStart || null, saleEndAt: saleEnd || null, displayStartAt: displayStart || null,
        displayEndAt: displayEnd || null, colorSwatchHexVal: orNull(hex.toUpperCase()), preorderYn: yn(pre), preorderStartAt: pre ? preStart || null : null,
        preorderEndAt: pre ? preEnd || null : null, shipmentExpectedStartDt: shipFrom || null, shipmentExpectedEndDt: shipTo || null,
        fittingModelHeightCmVal: num(height), fittingModelWeightKgVal: num(weight), fittingSizeCd: orNull(fitSize),
      };
      return adding ? addColor(Number(s.STYLE_ID), b) : updateColor(Number(c.STYLE_COLOR_ID), b);
    },
    onSuccess: () => (refresh(), onDone(adding ? "컬러를 더했습니다. 이어서 SKU를 더하세요." : "컬러를 저장했습니다.")),
    onError: refresh,
  });
  const hexOk = hex === "" || /^#?[0-9A-Fa-f]{6}$/.test(hex);
  const ok = (!adding || colorId !== "") && nm.trim() !== "" && hexOk;
  return (
    <Dialog title={adding ? "컬러 추가" : `컬러 ${c.COLOR_CD} 편집`} open wide onClose={onClose} actions={<DialogActions formId={FORM} busy={m.isPending} ok={ok} okText="저장" onCancel={onClose} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <Problem text={m.error ? errorText(m.error) : !hexOk ? "컬러칩 색은 #과 16진수 6자리입니다 (예: #1F2A44)." : null} />
        {!full && <p className={form.notice}>승인된 컬러는 노출·정렬 순서만 고칩니다. 판매를 멈추려면 컬러 줄의 [판매 상태]를 씁니다.</p>}
        <div className={styles.pair}>
          <Pick label="표준 컬러" value={colorId} onChange={(v) => (setColorId(v), nm === "" && setNm(String((o?.colors ?? []).find((x) => String(x.COLOR_ID) === v)?.COLOR_ENGLISH_NM ?? "")))}
            list={adding ? masters : [[colorId, `${c.COLOR_CD} ${c.COLOR_NM ?? ""}`]]} empty="고르세요" disabled={!adding} />
          <Text label="화면 표시 이름" value={nm} onChange={setNm} disabled={!full} maxLength={33} />
          <Text label="컬러칩 색 (#RRGGBB, 비우면 표준 컬러 색)" value={hex} onChange={setHex} disabled={!full} />
          <Num label="정렬 순서" value={sort} onChange={setSort} />
        </div>
        <Check label="고객 화면에 노출" checked={display} onChange={setDisplay} />
        <HideNote />
        <fieldset className={form.fieldset}>
          <legend className={form.legend}>일정 예외 (비우면 스타일 일정)</legend>
          <div className={styles.pair}>
            <When label="판매 시작" value={saleStart} onChange={setSaleStart} disabled={!full} />
            <When label="판매 종료" value={saleEnd} onChange={setSaleEnd} disabled={!full} />
            <When label="공개 시작" value={displayStart} onChange={setDisplayStart} disabled={!full} />
            <When label="공개 종료" value={displayEnd} onChange={setDisplayEnd} disabled={!full} />
          </div>
        </fieldset>
        <fieldset className={form.fieldset}>
          <legend className={form.legend}>예약 판매·출고 예정</legend>
          <Check label="예약 판매" checked={pre} onChange={setPre} disabled={!full} />
          <div className={styles.pair}>
            {pre && <When label="예약 시작" value={preStart} onChange={setPreStart} disabled={!full} />}
            {pre && <When label="예약 종료" value={preEnd} onChange={setPreEnd} disabled={!full} />}
            <Day label="출고 예정 시작일" value={shipFrom} onChange={setShipFrom} disabled={!full} />
            <Day label="출고 예정 끝일" value={shipTo} onChange={setShipTo} disabled={!full} />
          </div>
        </fieldset>
        <fieldset className={form.fieldset}>
          <legend className={form.legend}>착용 모델</legend>
          <div className={styles.pair}>
            <Num label="키 (cm)" value={height} onChange={setHeight} disabled={!full} />
            <Num label="몸무게 (kg)" value={weight} onChange={setWeight} disabled={!full} />
            <Text label="착용 사이즈" value={fitSize} onChange={setFitSize} disabled={!full} placeholder="M" />
          </div>
        </fieldset>
      </form>
    </Dialog>
  );
}


// ---------------------------------------------------------------- ③ SKU

/** SKU 추가·수정. SKU 코드는 서버가 만든다 (IM-185 A). 승인된 컬러의 SKU는 노출·정렬·비어 있던 바코드만 */
export function SkuDialog({ options: o, style: s, color: c, sku: k, sizeSystem, onClose, onDone }: Close & {
  options: StyleOptions | undefined; style: Row; color: Row; sku?: Row; sizeSystem: string | null;
}) {
  const refresh = useStyleRefresh();
  const adding = !k;
  const full = colorEditable(s, c);
  const used = new Set(((c.SKUS as unknown as Row[]) ?? []).map((x) => String(x.SIZE_CD)));
  const sizes = groupCodes(o, sizeSystem).filter(([code]) => !adding || !used.has(code));
  const [size, setSize] = useState(String(k?.SIZE_CD ?? ""));
  const [barcode, setBarcode] = useState(String(k?.BARCODE_NO ?? ""));
  const [display, setDisplay] = useState(k ? k.DISPLAY_YN === "Y" : true);
  const [sort, setSort] = useState(String(k?.SORT_SN ?? ""));
  const [limit, setLimit] = useState(String(k?.PER_ORDER_LIMIT_QTY ?? ""));
  const [saleStart, setSaleStart] = useState(toLocal(k?.SALE_START_AT));
  const [saleEnd, setSaleEnd] = useState(toLocal(k?.SALE_END_AT));
  const [shipFrom, setShipFrom] = useState(String(k?.SHIPMENT_EXPECTED_START_DT ?? "").slice(0, 10));
  const [shipTo, setShipTo] = useState(String(k?.SHIPMENT_EXPECTED_END_DT ?? "").slice(0, 10));
  const [notice, setNotice] = useState(String(k?.SIZE_NOTICE_CN ?? ""));
  const [box, setBox] = useState(String(k?.BOX_SIZE_CD ?? ""));
  const [feed, setFeed] = useState(String(k?.ADVERTISING_FEED_ITEM_NO ?? ""));
  const barcodeFixed = !full && !!k?.BARCODE_NO;
  const m = useMutation({
    mutationFn: () => {
      const b = {
        sizeCd: adding ? size : undefined, rowVer: k ? Number(k.ROW_VER) : undefined, barcodeNo: orNull(barcode), displayYn: yn(display),
        sortSn: num(sort), saleStartAt: saleStart || null, saleEndAt: saleEnd || null, shipmentExpectedStartDt: shipFrom || null,
        shipmentExpectedEndDt: shipTo || null, perOrderLimitQty: num(limit), sizeNoticeCn: orNull(notice),
        // 실측 예외는 상세 콘텐츠 실측표에서 보고, 여기서는 지금 값을 그대로 보낸다
        sizeMeasurementOverride: k?.SIZE_MEASUREMENT_OVERRIDE_JSON ? JSON.parse(String(k.SIZE_MEASUREMENT_OVERRIDE_JSON)) : null,
        boxSizeCd: box || null, advertisingFeedItemNo: orNull(feed),
      };
      return adding ? addSku(Number(c.STYLE_COLOR_ID), b) : updateSku(Number(k.SKU_ID), b);
    },
    onSuccess: () => (refresh(), onDone(adding ? "SKU를 더했습니다." : "SKU를 저장했습니다.")),
    onError: refresh,
  });
  const barcodeOk = barcode === "" || /^\d{13}$/.test(barcode);
  const ok = (!adding || size !== "") && barcodeOk;
  return (
    <Dialog
      title={adding ? `SKU 추가 (${c.COLOR_CD} ${c.COLOR_DISPLAY_NM})` : `SKU ${k.SKU_NO}`}
      open
      wide
      onClose={onClose}
      actions={<DialogActions formId={FORM} busy={m.isPending} ok={ok} okText="저장" onCancel={onClose} />}
    >
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <Problem text={m.error ? errorText(m.error) : !barcodeOk ? "바코드는 숫자 13자리(EAN-13)입니다." : null} />
        {!full && <p className={form.notice}>승인된 컬러의 SKU는 노출·정렬 순서와 비어 있던 바코드만 바로 고칩니다.</p>}
        <div className={styles.pair}>
          <Pick label={`사이즈 (${sizeSystem ?? "체계 없음"})`} value={size} onChange={setSize} list={adding ? sizes : [[size, size]]} empty="고르세요" disabled={!adding} />
          <Text label="바코드 (EAN-13)" value={barcode} onChange={(v) => setBarcode(v.replace(/[^0-9]/g, ""))} disabled={barcodeFixed} maxLength={13} />
          <Num label="정렬 순서" value={sort} onChange={setSort} />
          <Num label="1회 한도" value={limit} onChange={setLimit} disabled={!full} />
          <When label="판매 시작 (비우면 컬러)" value={saleStart} onChange={setSaleStart} disabled={!full} />
          <When label="판매 종료" value={saleEnd} onChange={setSaleEnd} disabled={!full} />
          <Day label="출고 예정 시작일" value={shipFrom} onChange={setShipFrom} disabled={!full} />
          <Day label="출고 예정 끝일" value={shipTo} onChange={setShipTo} disabled={!full} />
          <Pick label="박스 규격 예외" value={box} onChange={setBox} list={columnCodes(o, "PRD_SKU.BOX_SIZE_CD")} empty="스타일과 같음" disabled={!full} />
          <Text label="광고 피드 상품 번호" value={feed} onChange={setFeed} disabled={!full} />
        </div>
        <Check label="고객 화면에 노출" checked={display} onChange={setDisplay} />
        <HideNote />
        <MemoField label="사이즈 안내 문구" value={notice} onChange={setNotice} maxLength={167} disabled={!full} />
        <p className={form.small}>고객이 이 사이즈를 고르면 상품 상세에 적힌 그대로 보입니다. 고객 화면은 영문입니다. 영문으로 적어 주세요.</p>
        {adding && <p className={form.small}>SKU 코드는 품번·컬러·사이즈를 조합해 자동으로 생성됩니다. 추가 금액은 가격 변경 요청으로만 바꿀 수 있습니다.</p>}
      </form>
    </Dialog>
  );
}

const SIZE_NOTICE_HELP = "고객이 이 사이즈를 고르면 상품 상세에 적힌 그대로 보입니다. 고객 화면은 영문입니다. 영문으로 적어 주세요.";

/** 이미 파는 상품의 사이즈 안내 문구만 고친다 (사이즈수정 A). 실측·고시·소재·제조국은 수정 검수로만 바뀐다 */
export function SizeNoticeDialog({ sku: k, onClose, onDone }: Close & { sku: Row }) {
  const refresh = useStyleRefresh();
  const before = String(k.SIZE_NOTICE_CN ?? "");
  const [notice, setNotice] = useState(before);
  const m = useMutation({
    mutationFn: () => updateSizeNotice(Number(k.SKU_ID), Number(k.ROW_VER), orNull(notice)),
    onSuccess: () => (refresh(), onDone(orNull(notice) ? "사이즈 안내 문구를 저장했습니다." : "사이즈 안내 문구를 없앴습니다.")),
    onError: refresh,
  });
  return (
    <Dialog title={`사이즈 안내 ${k.SKU_NO}`} open onClose={onClose}
      actions={<DialogActions formId={FORM} busy={m.isPending} ok={notice.trim() !== before} okText="저장" onCancel={onClose} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <Problem text={m.error ? errorText(m.error) : null} />
        <MemoField label="사이즈 안내 문구" value={notice} onChange={setNotice} maxLength={167} />
        <p className={form.small}>{SIZE_NOTICE_HELP} 비우고 저장하면 문구가 사라집니다. 저장하면 바로 고객 화면에 나갑니다.</p>
      </form>
    </Dialog>
  );
}
