import { useState } from "react";
import { useSearchParams } from "react-router";
import { useMutation, useQuery } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { DialogActions, MemoField, SelectField } from "../../components/ui/DialogParts";
import { errorText } from "../../lib/errors";
import { can, useMe } from "../../lib/session";
import { cancelGrade, fetchGrade, fetchGrades, issueGrade, num, previewGrade, txt, useGradeOptions, useSetupRefresh, VERSION, when, type R } from "../../lib/stockSetup";
import { label } from "../../config/codes";
import { RequesterField } from "./RequesterField";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";
import m from "../../components/ui/Split.module.css";
import { Loading, LoadingRow } from "../../components/ui/Loading";

// 관리자 11 재고 등급 기준 (IC-449~IC-465 A, API IM-632~IM-638 A, 화면 IM-662 A): 네 등급 모두 보이고 발행·취소는 등급 없음(NONE)에만.
// 발행·취소는 (INV_GRADE_STANDARD, APPROVE): 승인 관리자가 요청 관리자(같은 메뉴 WRITE, 본인 아님)를 골라 한 번에 (IM-303 A와 같은 방식).
const GRADES: [string, string][] = [["A", "A"], ["B", "B"], ["C", "C"], ["NONE", "등급 없음"]];

export function GradeStandardPage() {
  const [sp, setSp] = useSearchParams();
  const grade = sp.get("grade") ?? "";
  const overdue = sp.get("reviewOverdue") === "true";
  const id = sp.get("id") ?? "";
  const { data: me } = useMe();
  const approve = can(me, "INV_GRADE_STANDARD", "APPROVE");
  const o = useGradeOptions();
  const [open, setOpen] = useState<"issue" | "cancel" | null>(null);
  const [notice, setNotice] = useState("");
  const q = new URLSearchParams(Object.entries({ grade, reviewOverdue: overdue ? "true" : "" }).filter(([, v]) => v));
  const list = useQuery({ queryKey: ["grades", q.toString()], queryFn: () => fetchGrades(q) });
  const one = useQuery({ queryKey: ["grade", id], queryFn: () => fetchGrade(id), enabled: !!id });
  const none = useQuery({ queryKey: ["grades", "grade=NONE"], queryFn: () => fetchGrades(new URLSearchParams({ grade: "NONE" })) });
  const current = none.data?.find((r) => r.versionStatus === "CURRENT");
  const scheduled = none.data?.some((r) => r.versionStatus === "SCHEDULED");
  const g = one.data;
  const set = (k: string, v: string) => setSp((p) => { const x = new URLSearchParams(p); if (v) x.set(k, v); else x.delete(k); return x; });
  const done = (t: string) => { setOpen(null); setNotice(t); };
  const gradeName = (c: unknown) => label(GRADES, c);
  const badge = (v: unknown) => <span className={v === "CURRENT" ? table.badgeStrong : table.badge}>{VERSION[String(v)] ?? txt(v)}</span>;
  const code = (grp: string, v: unknown) => label(o.code(grp), v);
  return (
    <>
      <div className={styles.pageHead}><h1 className={styles.title}>재고 등급 기준</h1></div>
      <p className={form.small}>1차에는 등급 없음(NONE) 기본값만 발행합니다. A·B·C 발행은 2차 월 등급 배치와 함께 합니다 (IM-632 A). 발행·취소는 승인 권한자가 합니다.</p>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      <div className={m.grid}>
        <section aria-label="목록">
          <div className={styles.filters}>
            <div className={styles.filterRow}>
              <SelectField label="등급" value={grade} onChange={(v) => set("grade", v)} list={GRADES} empty="전체" />
              <div className={styles.checks}>
                <label className={form.check}>
                  <input type="checkbox" checked={overdue} onChange={(e) => set("reviewOverdue", e.target.checked ? "true" : "")} />
                  재검토 예정일 지난 기준만
                </label>
              </div>
              {approve && (
                <div className={styles.buttons}>
                  <button type="button" className={styles.toolSmall} disabled={!!scheduled || !current} onClick={() => setOpen("issue")}>등급 없음 새 버전 발행</button>
                </div>
              )}
            </div>
            {approve && scheduled && <p className={form.small}>아직 시작하지 않은 등급 없음 버전이 있어 새로 발행하려면 먼저 그 버전을 취소합니다.</p>}
          </div>
          <div className={table.wrap}>
            <table className={table.table}>
              <thead><tr><th>등급</th><th>적용 기간</th><th>상태</th><th className={table.num}>출고 안전·리오더</th><th className={table.num}>보관 안전·리오더</th></tr></thead>
              <tbody>
                {list.isPending && <LoadingRow cols={5} />}
                {list.data?.length === 0 && <tr><td colSpan={5} className={table.empty}>맞는 기준이 없습니다.</td></tr>}
                {(list.data ?? []).map((r) => (
                  <tr key={String(r.gradeStandardId)} className={`${table.clickable} ${String(r.gradeStandardId) === id ? m.selected : ""}`}
                    onClick={() => set("id", String(r.gradeStandardId))} aria-selected={String(r.gradeStandardId) === id}>
                    <td className={table.nowrap}>{gradeName(r.standardGradeCd)}</td>
                    <td className={table.nowrap}>{txt(r.applyStartDt)} ~ {txt(r.applyEndDt)}</td>
                    <td className={table.nowrap}>{badge(r.versionStatus)}{r.reviewOverdueYn === "Y" && <span className={table.badge}>재검토 지남</span>}</td>
                    <td className={table.num}>{num(r.safetyQty)} · {num(r.reorderQty)}</td>
                    <td className={table.num}>{num(r.storageSafetyQty)} · {num(r.storageReorderQty)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </section>
        <section aria-label="상세" className={m.detail} aria-live="polite">
          {!id ? <p className={styles.muted}>목록에서 기준을 고르세요.</p> : !g ? (one.isError ? <p className={styles.muted}>{errorText(one.error)}</p> : <Loading />) : (
            <>
              <div className={styles.head}>
                <h2 className={styles.title}>{txt(g.gradeNm)} {badge(g.versionStatus)}</h2>
                <p className={styles.sub}>적용 {txt(g.applyStartDt)} ~ {txt(g.applyEndDt)} · 재검토 예정 {txt(g.reviewDueDt)}</p>
              </div>
              <section className={styles.card}>
                <h2>기본값</h2>
                <dl className={table.dl}>
                  <dt>출고 센터</dt><dd>안전 재고 {num(g.safetyQty)} · 리오더 기준 {num(g.reorderQty)}</dd>
                  <dt>보관 센터</dt><dd>안전 재고 {num(g.storageSafetyQty)} · 리오더 기준 {num(g.storageReorderQty)}</dd>
                  <dt>장기 무출고 검토</dt><dd>{g.noOutboundReviewDayCnt == null ? "-" : `${num(g.noOutboundReviewDayCnt)}일`}</dd>
                  <dt>기본값 적용</dt><dd>{g.defaultsAppliedAt ? `${when(g.defaultsAppliedAt)} · 바꾼 현재고 ${num(g.defaultsAppliedStockCnt)}행` : "아직 적용 전"}</dd>
                </dl>
              </section>
              {g.standardGradeCd !== "NONE" && (
                <section className={styles.card}>
                  <h2>산정 방식 (읽기만, 2차 월 등급 배치)</h2>
                  <dl className={table.dl}>
                    <dt>판매 상위 누계 비율</dt><dd>{txt(g.salesTopCumulativeRt)}% · {code("GRADE_BAND_BASIS", g.gradeBandBasisCd)} · {code("CUMULATIVE_BOUNDARY_RULE", g.cumulativeBoundaryRuleCd)}</dd>
                    <dt>관측 · 판매 기준</dt><dd>{num(g.salesLookbackMonthCnt)}개월 · {code("SALES_MEASURE", g.salesMeasureCd)}</dd>
                    <dt>비교 범위 · 동점</dt><dd>{code("GRADE_COHORT_SCOPE", g.gradeCohortScopeCd)} · {code("SALES_TIE_RULE", g.salesTieRuleCd)}</dd>
                    <dt>최소 비교 SKU · 신상품 유예</dt><dd>{num(g.minCohortSkuCnt)}개 · {num(g.newSkuGraceDayCnt)}일</dd>
                    <dt>상향 · 하향 연속</dt><dd>{num(g.gradeUpConfirmMonthCnt)}개월 · {num(g.gradeDownConfirmMonthCnt)}개월</dd>
                    <dt>안전 재고 계산</dt><dd>{code("SAFETY_STOCK_METHOD", g.safetyStockMethodCd)} · {txt(g.safetyStockCoverDayVal)}일 · 최소 {num(g.safetyStockMinQty)} · 최대 {num(g.safetyStockMaxQty)}</dd>
                    <dt>리오더 계산</dt><dd>{code("REORDER_POINT_METHOD", g.reorderPointMethodCd)} · 조달 {num(g.reorderCalculationLeadDayCnt)}일</dd>
                  </dl>
                </section>
              )}
              <section className={styles.card}>
                <h2>개정</h2>
                <dl className={table.dl}>
                  <dt>직전 버전</dt><dd>{g.previousId ? <button type="button" className={form.textLink} onClick={() => set("id", String(g.previousId))}>#{String(g.previousId)}</button> : "-"}</dd>
                  <dt>사유</dt><dd>{code("GRADE_STANDARD_CHANGE_REASON", g.reasonCd)} {g.reasonCn ? `· ${String(g.reasonCn)}` : ""}</dd>
                  <dt>작성 (요청)</dt><dd>{txt(g.createdByNm)} · {when(g.createdAt)}</dd>
                  <dt>승인</dt><dd>{txt(g.approvedAdminNm)} · {when(g.approvedAt)}</dd>
                </dl>
                {approve && g.standardGradeCd === "NONE" && g.versionStatus === "SCHEDULED" && (
                  <button type="button" className={styles.tool} onClick={() => setOpen("cancel")}>시작 전 취소</button>
                )}
              </section>
            </>
          )}
        </section>
      </div>
      {open === "issue" && current && <IssueDialog current={current} reasons={o.reasons} onClose={() => setOpen(null)} onDone={(t, newId) => { done(t); set("id", newId); }} />}
      {open === "cancel" && g && <CancelDialog g={g} onClose={() => setOpen(null)} onDone={done} />}
    </>
  );
}

const day = (d: Date) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;

/** 등급 없음 새 버전 발행 (IM-633 A~IM-637 A): 미리 보기 → 발행. previousId = 화면에서 본 지금 버전 */
function IssueDialog({ current, reasons, onClose, onDone }: { current: R; reasons: readonly (readonly [string, string])[]; onClose: () => void; onDone: (t: string, id: string) => void }) {
  const refresh = useSetupRefresh();
  const s = (v: unknown) => (v === null || v === undefined ? "" : String(v));
  const [v, setV] = useState(() => ({ applyStartDt: day(new Date(Date.now() + 864e5)), safetyQty: s(current.safetyQty), reorderQty: s(current.reorderQty),
    storageSafetyQty: s(current.storageSafetyQty), storageReorderQty: s(current.storageReorderQty), reasonCd: "", reasonCn: "", reviewDueDt: "", requester: "" }));
  const set = (k: keyof typeof v) => (x: string) => setV((o) => ({ ...o, [k]: ["applyStartDt", "reasonCd", "reasonCn", "reviewDueDt", "requester"].includes(k) ? x : x.replace(/[^0-9]/g, "") }));
  const qtyQ = () => new URLSearchParams(Object.entries({ safetyQty: v.safetyQty || "0", reorderQty: v.reorderQty, storageSafetyQty: v.storageSafetyQty || "0", storageReorderQty: v.storageReorderQty }).filter(([, x]) => x));
  const preview = useMutation({ mutationFn: () => previewGrade(qtyQ()) });
  const nOrNull = (x: string) => (x === "" ? null : Number(x));
  const m = useMutation({
    mutationFn: () => issueGrade({ applyStartDt: v.applyStartDt, safetyQty: Number(v.safetyQty || 0), reorderQty: nOrNull(v.reorderQty), storageSafetyQty: Number(v.storageSafetyQty || 0),
      storageReorderQty: nOrNull(v.storageReorderQty), reasonCd: v.reasonCd, reasonCn: v.reasonCn.trim() || null, reviewDueDt: v.reviewDueDt || null,
      previousId: current.gradeStandardId, requestedByAdminUserId: Number(v.requester) }),
    onSettled: () => refresh("grades", "grade"),
    onSuccess: (r) => onDone(r.versionStatus === "CURRENT" ? `발행하고 오늘부터 적용했습니다 (현재고 ${num(r.defaultsAppliedStockCnt)}행).` : `${txt(r.applyStartDt)}부터 쓰는 버전을 예약했습니다.`, String(r.gradeStandardId)),
  });
  const ok = !!v.applyStartDt && !!v.reasonCd && (v.reasonCd !== "OTHER" || v.reasonCn.trim() !== "") && !!v.requester;
  const pv = preview.data;
  return (
    <Dialog title="등급 없음 새 버전 발행" open onClose={onClose} wide actions={<DialogActions busy={m.isPending} ok={ok} okText="발행" onCancel={onClose} formId="grade-issue" />}>
      <form id="grade-issue" className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <p className={form.small}>지금 버전 #{String(current.gradeStandardId)} (출고 센터 안전 {num(current.safetyQty)} · 보관 센터 안전 {num(current.storageSafetyQty)}). 적용 시작일이 오늘이면 바로 적용하고, 뒤 날짜면 그날 배치가 적용합니다.</p>
        <label className={form.field}><span>적용 시작일 (오늘 이후)</span><input type="date" className={form.control} value={v.applyStartDt} onChange={(e) => set("applyStartDt")(e.target.value)} /></label>
        {(["safetyQty", "reorderQty", "storageSafetyQty", "storageReorderQty"] as const).map((k) => (
          <label key={k} className={form.field}>
            <span>{{ safetyQty: "출고 센터 안전 재고", reorderQty: "출고 센터 리오더 기준 (비우면 없음)", storageSafetyQty: "보관 센터 안전 재고", storageReorderQty: "보관 센터 리오더 기준 (비우면 없음)" }[k]}</span>
            <input className={`${form.control} ${styles.qty}`} inputMode="numeric" value={v[k]} onChange={(e) => { set(k)(e.target.value); preview.reset(); }} />
          </label>
        ))}
        <div className={styles.tools}>
          <button type="button" className={styles.tool} disabled={preview.isPending} onClick={() => preview.mutate()}>{preview.isPending ? "계산 중…" : "영향 미리 보기"}</button>
        </div>
        {preview.isError && <p className={form.alert} role="alert">{errorText(preview.error)}</p>}
        {pv && (
          <p className={form.notice} role="status">
            바뀔 현재고 {num(pv.changedStockCnt)}행 · 새로 품절 {num(pv.newSoldOutSkuCnt)} SKU · 품절이 풀리는 SKU {num(pv.releasedSkuCnt)}
            {Array.isArray(pv.newSoldOutSkus) && pv.newSoldOutSkus.length > 0 && ` (${(pv.newSoldOutSkus as R[]).slice(0, 10).map((x) => String(x.skuNo)).join(", ")}…)`}
            {" · "}저장할 때의 재고로 다시 계산합니다.
          </p>
        )}
        <SelectField label="개정 사유" value={v.reasonCd} onChange={set("reasonCd")} list={reasons} empty="고르세요" />
        <MemoField label={v.reasonCd === "OTHER" ? "상세 사유 (필수)" : "상세 사유"} value={v.reasonCn} onChange={set("reasonCn")} maxLength={334} />
        <label className={form.field}><span>재검토 예정일</span><input type="date" className={form.control} value={v.reviewDueDt} onChange={(e) => set("reviewDueDt")(e.target.value)} /></label>
        <RequesterField value={v.requester} onChange={set("requester")} required />
        <p className={form.small}>요청 관리자는 재고 등급 기준 작성 권한이 있어야 합니다(서버 확인).</p>
        {m.isError && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}

/** 시작 전 버전 취소 (IM-635 A): 사유 1~300자, 작업 로그에 */
function CancelDialog({ g, onClose, onDone }: { g: R; onClose: () => void; onDone: (t: string) => void }) {
  const refresh = useSetupRefresh();
  const [reason, setReason] = useState("");
  const m = useMutation({ mutationFn: () => cancelGrade(g.gradeStandardId, reason.trim()), onSettled: () => refresh("grades", "grade"), onSuccess: () => onDone("예약한 버전을 취소했습니다.") });
  return (
    <Dialog title={`${txt(g.applyStartDt)} 버전 시작 전 취소`} open onClose={onClose}
      actions={<DialogActions busy={m.isPending} ok={reason.trim() !== ""} okText="취소하기" onCancel={onClose} formId="grade-cancel" />}>
      <form id="grade-cancel" className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <p className={form.small}>취소하면 지금 버전이 계속 쓰이고, 이 시작일은 다시 쓸 수 없습니다.</p>
        <MemoField label="취소 사유 (필수, 300자)" value={reason} onChange={setReason} maxLength={300} />
        {m.isError && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}
