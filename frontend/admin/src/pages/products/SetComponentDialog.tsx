import { Fragment, useState } from "react";
import { useMutation, useQuery } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { DialogActions, SelectField } from "../../components/ui/DialogParts";
import { errorText } from "../../lib/errors";
import { useStyleRefresh } from "../../lib/useStyleRefresh";
import {
  byMe, columnCodes, fetchSetComponents, fetchStyle, fetchStyles, saveSetComponents, verifySetComponents, type SetLine, type StyleOptions,
} from "../../lib/products";
import type { Row } from "../../lib/orders";
import { label } from "../../config/codes";
import { dateTime, num as fmt } from "../../lib/format";
import form from "../../components/ui/Form.module.css";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import own from "./Products.module.css";
import { Loading } from "../../components/ui/Loading";

// 관리자 08 세트 구성 (설계 관리자_상품_화면.pdf 3쪽 ⑯~⑱, 구현 IM-273 A, 화면 IM-615 A·IM-616 A).
// 줄마다 핵심 4칸(순번·구성 SKU·수량·역할) + [자세히] 펼침 12칸. 구성 SKU는 품번으로 스타일을 찾아 컬러·사이즈를 고름(단품만, 같은 브랜드 범위).
// 저장은 목록 전체 PUT. 확인은 저장한 사람이 아닌 승인 권한자. 풀기·되묶기에 쓴 줄은 구성 SKU·수량·순번을 바꿀 수 없다(서버 409).
const FORM = "set-dialog-form";

type Line = SetLine & { key: string; skuLabel: string; firstUsedAt: string | null; verifiedAt: string | null; by: [unknown, unknown] | null; breakdown: unknown; repack: unknown };

const n = (v: string): number | null => (v.trim() === "" ? null : Number(v));
const s = (v: unknown): string => (v === null || v === undefined ? "" : String(v));

function fromRow(r: Row, i: number): Line {
  return {
    key: `${r.COMPONENT_SKU_ID}-${i}`, componentSkuId: Number(r.COMPONENT_SKU_ID), componentQty: Number(r.COMPONENT_QTY ?? 1), pieceSn: Number(r.PIECE_SN),
    componentRoleCd: (r.COMPONENT_ROLE_CD as string) ?? null, breakdownLabelActionCd: (r.BREAKDOWN_LABEL_ACTION_CD as string) ?? null,
    breakdownLabelPositionCn: (r.BREAKDOWN_LABEL_POSITION_CN as string) ?? null, repackLabelActionCd: (r.REPACK_LABEL_ACTION_CD as string) ?? null,
    breakdownWorkSortSn: (r.BREAKDOWN_WORK_SORT_SN as number) ?? null, repackWorkSortSn: (r.REPACK_WORK_SORT_SN as number) ?? null,
    breakdownWorkInstructionCn: (r.BREAKDOWN_WORK_INSTRUCTION_CN as string) ?? null, repackWorkInstructionCn: (r.REPACK_WORK_INSTRUCTION_CN as string) ?? null,
    componentDisplayNm: (r.COMPONENT_DISPLAY_NM as string) ?? null, componentDisplaySortSn: (r.COMPONENT_DISPLAY_SORT_SN as number) ?? null,
    componentPurchaseLinkYn: (r.COMPONENT_PURCHASE_LINK_YN as string) ?? "N", setPurchaseLinkYn: (r.SET_PURCHASE_LINK_YN as string) ?? "N",
    componentPreviewMediaId: (r.COMPONENT_PREVIEW_MEDIA_ID as number) ?? null,
    skuLabel: `${r.COMPONENT_SKU_NO} · ${r.COMPONENT_STYLE_NM} ${r.COMPONENT_COLOR_DISPLAY_NM} / ${r.COMPONENT_SIZE_CD}`,
    firstUsedAt: (r.FIRST_USED_AT as string) ?? null, verifiedAt: (r.VERIFIED_AT as string) ?? null,
    by: r.UPDATED_BY_TYPE_CD ? [r.UPDATED_BY_TYPE_CD, r.UPDATED_BY] : [r.CREATED_BY_TYPE_CD, r.CREATED_BY],
    breakdown: r.BREAKDOWN_COMPONENT_TOTAL_QTY, repack: r.REPACK_COMPONENT_TOTAL_QTY,
  };
}

function strip(l: Line): SetLine {
  const { key: _k, skuLabel: _s, firstUsedAt: _f, verifiedAt: _v, by: _b, breakdown: _br, repack: _r, ...rest } = l;
  return rest;
}

/** 구성 SKU 찾기 (IM-615 A): 품번 → 목록 API로 스타일 → 상세 API로 컬러·사이즈 */
function SkuPicker({ onPick }: { onPick: (skuId: number, labelText: string) => void }) {
  const [styleNo, setStyleNo] = useState("");
  const [searched, setSearched] = useState("");
  const [sku, setSku] = useState("");
  const found = useQuery({
    queryKey: ["setPicker", searched],
    queryFn: async () => {
      const page = await fetchStyles(new URLSearchParams({ keyword: searched, size: "5" }));
      const hit = page.items.find((x) => x.STYLE_NO === searched) ?? page.items[0];
      return hit ? fetchStyle(String(hit.STYLE_ID)) : null;
    },
    enabled: searched !== "",
  });
  const d = found.data;
  const single = d && d.style.STYLE_COMPOSITION_TYPE_CD === "SINGLE";
  const skus = d ? d.colors.flatMap((c) => c.SKUS.map((k) => [String(k.SKU_ID), `${c.COLOR_CD} ${c.COLOR_DISPLAY_NM} / ${k.SIZE_CD} · ${k.SKU_NO}`] as const)) : [];
  // 줄에 보일 이름: "SKU 번호 · 상품명 컬러 / 사이즈" (저장된 줄과 같은 모양)
  const pickedLabel = () => {
    for (const c of d?.colors ?? []) for (const k of c.SKUS) if (String(k.SKU_ID) === sku) return `${k.SKU_NO} · ${d!.style.STYLE_NM} ${c.COLOR_DISPLAY_NM} / ${k.SIZE_CD}`;
    return sku;
  };
  return (
    <div className={own.picker}>
      <form className={styles.zip} onSubmit={(e) => (e.preventDefault(), setSku(""), setSearched(styleNo.trim()))}>
        <label className={form.field}>
          <span>구성품 품번</span>
          <input className={form.control} value={styleNo} onChange={(e) => setStyleNo(e.target.value.toUpperCase())} placeholder="예: MW26FWTS106" />
        </label>
        <button type="submit" className={styles.cancel} disabled={styleNo.trim() === "" || found.isFetching}>
          찾기
        </button>
      </form>
      {found.error && <p className={form.alert}>{errorText(found.error)}</p>}
      {searched && found.data === null && <p className={form.small}>담당 브랜드에 이 품번이 없습니다.</p>}
      {d && !single && <p className={form.small}>{String(d.style.STYLE_NO)}은(는) 단품 스타일이 아니라 구성품으로 쓸 수 없습니다.</p>}
      {d && single && (
        <div className={styles.zip}>
          <SelectField label={`${d.style.STYLE_NO} ${d.style.STYLE_NM}`} value={sku} onChange={setSku} list={skus} empty="컬러·사이즈 고르기" />
          <button type="button" className={styles.cancel} disabled={sku === ""}
            onClick={() => onPick(Number(sku), pickedLabel())}>
            줄에 더하기
          </button>
        </div>
      )}
    </div>
  );
}

export function SetComponentDialog({ options: o, sku, pieceQty, canWrite, canApprove, me, onClose, onDone }: {
  options: StyleOptions | undefined; sku: Row; pieceQty: number; canWrite: boolean; canApprove: boolean; me: number | undefined;
  onClose: () => void; onDone: (text: string) => void;
}) {
  const refresh = useStyleRefresh();
  const skuId = Number(sku.SKU_ID);
  const cur = useQuery({ queryKey: ["setComponents", skuId], queryFn: () => fetchSetComponents(skuId) });
  const [lines, setLines] = useState<Line[] | null>(null);
  const [open, setOpen] = useState<string | null>(null);
  const rows = lines ?? (cur.data ?? []).map(fromRow);
  const put = (key: string, p: Partial<Line>) => setLines(rows.map((l) => (l.key === key ? { ...l, ...p } : l)));
  const save = useMutation({
    mutationFn: () => saveSetComponents(skuId, rows.map(strip)),
    onSuccess: (r) => (refresh(), void cur.refetch(), setLines(null),
      onDone(`세트 구성 ${r.lines}줄을 저장했습니다.${r.verificationCleared ? ` 구성이 바뀐 ${r.verificationCleared}줄은 확인을 다시 받아야 합니다.` : ""}`)),
    onError: () => void cur.refetch(),
  });
  const verify = useMutation({
    mutationFn: () => verifySetComponents(skuId),
    onSuccess: (r) => (refresh(), void cur.refetch(), onDone(`구성 ${r.verifiedLines}줄을 확인했습니다.`)),
    onError: () => void cur.refetch(),
  });
  const roles = columnCodes(o, "PRD_SET_COMPONENT.COMPONENT_ROLE_CD");
  const breakdownActions = columnCodes(o, "PRD_SET_COMPONENT.BREAKDOWN_LABEL_ACTION_CD");
  const repackActions = columnCodes(o, "PRD_SET_COMPONENT.REPACK_LABEL_ACTION_CD");
  const pieces = new Set(rows.map((l) => l.pieceSn));
  let problem: string | null = null;
  if (rows.length > 0 && (pieces.size !== rows.length || [...Array(pieceQty)].some((_, i) => !pieces.has(i + 1))))
    problem = `구성품 순번은 1부터 ${pieceQty}까지 빠짐없이 한 번씩입니다 (스타일 구성품 수 ${pieceQty}).`;
  else if (rows.some((l) => !l.componentRoleCd)) problem = "줄마다 역할을 고릅니다.";
  const dirty = lines !== null;
  const unverified = rows.filter((l) => !l.verifiedAt);
  const savedByMe = (cur.data ?? []).map(fromRow).some((l) => !l.verifiedAt && l.by && byMe(l.by[0], l.by[1], me));
  return (
    <Dialog title={`세트 구성 · ${sku.SKU_NO}`} open wide onClose={onClose}
      actions={canWrite ? <DialogActions formId={FORM} busy={save.isPending} ok={dirty && rows.length > 0 && !problem} okText="구성 저장" onCancel={onClose} /> : undefined}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), save.mutate())}>
        {(save.error || verify.error || cur.error) && <p className={form.alert} role="alert">{errorText(save.error ?? verify.error ?? cur.error)}</p>}
        {problem && <p className={form.alert}>{problem}</p>}
        <p className={form.small}>
          세트 SKU 1개를 풀면 아래 구성 SKU가 수량만큼 나옵니다. 풀기·되묶기에 쓴 줄은 구성 SKU·수량·순번을 바꾸거나 지울 수 없습니다. 구성 칸이 바뀐 줄은 다른 관리자가 다시 확인합니다.
        </p>
        <div className={table.wrap}>
          <table className={table.table}>
            <thead>
              <tr>
                <th>순번</th>
                <th>구성 SKU</th>
                <th className={table.num}>수량</th>
                <th>역할</th>
                <th>확인 · 사용</th>
                <th />
              </tr>
            </thead>
            <tbody>
              {rows.length === 0 && (
                <tr>
                  <td colSpan={6} className={table.empty}>
                    {cur.isLoading ? <Loading inline /> : "구성 줄이 없습니다. 아래에서 구성품을 찾아 더하세요."}
                  </td>
                </tr>
              )}
              {[...rows].sort((a, b) => Number(a.pieceSn) - Number(b.pieceSn)).map((l) => {
                const used = !!l.firstUsedAt;
                return (
                  <Fragment key={l.key}>
                    <tr>
                      <td>
                        <input className={`${form.control} ${styles.qty}`} inputMode="numeric" aria-label="구성품 순번" value={s(l.pieceSn)} disabled={!canWrite || used}
                          onChange={(e) => put(l.key, { pieceSn: n(e.target.value.replace(/[^0-9]/g, "")) })} />
                      </td>
                      <td>{l.skuLabel}</td>
                      <td className={table.num}>
                        <input className={`${form.control} ${styles.qty}`} inputMode="numeric" aria-label="구성 수량" value={s(l.componentQty)} disabled={!canWrite || used}
                          onChange={(e) => put(l.key, { componentQty: n(e.target.value.replace(/[^0-9]/g, "")) })} />
                      </td>
                      <td>
                        <select className={form.control} aria-label="역할" value={s(l.componentRoleCd)} disabled={!canWrite}
                          onChange={(e) => put(l.key, { componentRoleCd: e.target.value || null })}>
                          <option value="">고르세요</option>
                          {roles.map(([c, nm]) => (
                            <option key={c} value={c}>
                              {nm}
                            </option>
                          ))}
                        </select>
                      </td>
                      <td>
                        {l.verifiedAt ? `확인 ${dateTime(l.verifiedAt)}` : <span className={table.badgeStrong}>확인 전</span>}
                        {used && <div className={styles.muted}>첫 사용 {dateTime(l.firstUsedAt)} · 풀기 {fmt(l.breakdown)} · 되묶기 {fmt(l.repack)}</div>}
                      </td>
                      <td className={table.nowrap}>
                        <div className={styles.rowTools}>
                          <button type="button" className={form.textLink} aria-expanded={open === l.key} onClick={() => setOpen(open === l.key ? null : l.key)}>
                            {open === l.key ? "접기" : "자세히"}
                          </button>
                          {canWrite && !used && (
                            <button type="button" className={form.textLink} onClick={() => setLines(rows.filter((x) => x.key !== l.key))}>
                              지우기
                            </button>
                          )}
                        </div>
                      </td>
                    </tr>
                    {open === l.key && (
                      <tr>
                        <td colSpan={6}>
                          <div className={styles.pair}>
                            <SelectField label="풀 때 라벨" value={s(l.breakdownLabelActionCd)} onChange={(v) => put(l.key, { breakdownLabelActionCd: v || null })} list={breakdownActions} empty="없음" disabled={!canWrite} />
                            <Text label="풀 때 라벨 붙이는 곳" value={s(l.breakdownLabelPositionCn)} onChange={(v) => put(l.key, { breakdownLabelPositionCn: v || null })} disabled={!canWrite} />
                            <SelectField label="되묶을 때 라벨" value={s(l.repackLabelActionCd)} onChange={(v) => put(l.key, { repackLabelActionCd: v || null })} list={repackActions} empty="없음" disabled={!canWrite} />
                            <Text label="풀기 작업 순서" value={s(l.breakdownWorkSortSn)} onChange={(v) => put(l.key, { breakdownWorkSortSn: n(v.replace(/[^0-9]/g, "")) })} disabled={!canWrite} />
                            <Text label="되묶기 작업 순서" value={s(l.repackWorkSortSn)} onChange={(v) => put(l.key, { repackWorkSortSn: n(v.replace(/[^0-9]/g, "")) })} disabled={!canWrite} />
                            <Text label="풀기 지시 문구" value={s(l.breakdownWorkInstructionCn)} onChange={(v) => put(l.key, { breakdownWorkInstructionCn: v || null })} disabled={!canWrite} />
                            <Text label="되묶기 지시 문구" value={s(l.repackWorkInstructionCn)} onChange={(v) => put(l.key, { repackWorkInstructionCn: v || null })} disabled={!canWrite} />
                            <Text label="세트 상세 표시 이름" value={s(l.componentDisplayNm)} onChange={(v) => put(l.key, { componentDisplayNm: v || null })} disabled={!canWrite} />
                            <Text label="표시 순서" value={s(l.componentDisplaySortSn)} onChange={(v) => put(l.key, { componentDisplaySortSn: n(v.replace(/[^0-9]/g, "")) })} disabled={!canWrite} />
                            <Text label="미리보기 미디어 번호 (세트 스타일의 것)" value={s(l.componentPreviewMediaId)} onChange={(v) => put(l.key, { componentPreviewMediaId: n(v.replace(/[^0-9]/g, "")) })} disabled={!canWrite} />
                          </div>
                          <div className={styles.checks}>
                            <label className={form.check}>
                              <input type="checkbox" checked={l.componentPurchaseLinkYn === "Y"} disabled={!canWrite} onChange={(e) => put(l.key, { componentPurchaseLinkYn: e.target.checked ? "Y" : "N" })} />
                              낱개 구매 링크
                            </label>
                            <label className={form.check}>
                              <input type="checkbox" checked={l.setPurchaseLinkYn === "Y"} disabled={!canWrite} onChange={(e) => put(l.key, { setPurchaseLinkYn: e.target.checked ? "Y" : "N" })} />
                              낱개 화면에 세트 구매 링크
                            </label>
                          </div>
                          <p className={styles.muted}>역할 {label(roles, l.componentRoleCd)}</p>
                        </td>
                      </tr>
                    )}
                  </Fragment>
                );
              })}
            </tbody>
          </table>
        </div>
      </form>
      {canWrite && (
        <SkuPicker
          onPick={(id, text) => {
            if (rows.some((l) => l.componentSkuId === id)) return;
            const next = [...Array(pieceQty)].map((_, i) => i + 1).find((p) => !pieces.has(p)) ?? rows.length + 1;
            setLines([...rows, {
              key: `${id}-new`, componentSkuId: id, componentQty: 1, pieceSn: next, componentRoleCd: null, breakdownLabelActionCd: null, breakdownLabelPositionCn: null,
              repackLabelActionCd: null, breakdownWorkSortSn: next, repackWorkSortSn: next, breakdownWorkInstructionCn: null, repackWorkInstructionCn: null,
              componentDisplayNm: null, componentDisplaySortSn: next, componentPurchaseLinkYn: "N", setPurchaseLinkYn: "N", componentPreviewMediaId: null,
              skuLabel: text, firstUsedAt: null, verifiedAt: null, by: null, breakdown: 0, repack: 0,
            }]);
          }}
        />
      )}
      <div className={own.verifyRow}>
        <span className={styles.muted}>확인 전 {unverified.length}줄{dirty ? " · 저장하지 않은 변경이 있습니다" : ""}</span>
        {canApprove && unverified.length > 0 && !dirty && !savedByMe && (
          <button type="button" className={styles.toolSmall} disabled={verify.isPending} onClick={() => verify.mutate()}>
            구성 확인
          </button>
        )}
        {canApprove && unverified.length > 0 && savedByMe && <span className={styles.muted}>구성을 저장한 사람은 확인할 수 없습니다</span>}
      </div>
    </Dialog>
  );
}

function Text({ label: l, value, onChange, disabled }: { label: string; value: string; onChange: (v: string) => void; disabled?: boolean }) {
  return (
    <label className={form.field}>
      <span>{l}</span>
      <input className={form.control} value={value} onChange={(e) => onChange(e.target.value)} disabled={disabled} />
    </label>
  );
}
