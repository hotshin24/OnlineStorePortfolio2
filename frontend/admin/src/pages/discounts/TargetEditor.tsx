import { useState } from "react";
import { useMutation, useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { DISCOUNT_EXCLUSION_REASON, DISCOUNT_INCLUSION, DISCOUNT_TARGET_TYPE, label } from "../../config/codes";
import { isApiError } from "../../lib/api";
import type { TargetDraft } from "../../lib/discounts";
import { errorText } from "../../lib/errors";
import { fetchStyle, fetchStyleOptions, fetchStyles } from "../../lib/products";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";
import own from "../../components/ui/FormSections.module.css";

// 쿠폰 대상 고르기 (22번, 태그 트리 05 3-3). 비우면 모든 상품. 상품은 품번으로 찾고(가격 변경 요청 화면과 같음) 나머지는 고를 값에서 고른다.
const KINDS = DISCOUNT_TARGET_TYPE.filter(([c]) => c !== "MEMBER_GRADE");

export function TargetEditor({ value, onChange }: { value: TargetDraft[]; onChange: (v: TargetDraft[]) => void }) {
  const { data: o, error } = useQuery({ queryKey: ["styleOptions"], queryFn: fetchStyleOptions, staleTime: 60_000 });
  const [kind, setKind] = useState("STYLE");
  const [mode, setMode] = useState("INCLUDE");
  const [reason, setReason] = useState("");
  const [pick, setPick] = useState("");
  const [styleNo, setStyleNo] = useState("");
  const [colors, setColors] = useState<readonly (readonly [string, string])[]>([]);
  const [message, setMessage] = useState("");
  const byStyle = kind === "STYLE" || kind === "STYLE_COLOR";
  const list = kind === "STYLE_COLOR" ? colors
    : kind === "BRAND" ? (o?.brands ?? []).map((x) => [String(x.BRAND_ID), String(x.BRAND_NM)] as const)
    : kind === "SEASON" ? (o?.seasons ?? []).map((x) => [String(x.SEASON_ID), String(x.SEASON_NM)] as const)
    : (o?.categories ?? []).map((x) => [String(x.CATEGORY_ID), String(x.CATEGORY_PATH_KEY_VAL) + " " + String(x.CATEGORY_NM)] as const);

  const add = (id: number, name: string) => {
    if (value.some((t) => t.targetTypeCd === kind && t.targetId === id)) return setMessage(`${name}은(는) 이미 있습니다.`);
    onChange([...value, { targetTypeCd: kind, inclusionTypeCd: mode, targetId: id, exclusionReasonCd: mode === "EXCLUDE" ? reason : null, name }]);
    setMessage(`${name}을(를) 더했습니다.`);
    setPick("");
  };
  const find = useMutation({
    mutationFn: async () => {
      const no = styleNo.trim().toUpperCase();
      const hit = (await fetchStyles(new URLSearchParams({ keyword: no, size: "5" }))).items.find((x) => x.STYLE_NO === no);
      if (!hit) throw new Error("none");
      return kind === "STYLE_COLOR" ? { hit, detail: await fetchStyle(String(hit.STYLE_ID)) } : { hit, detail: null };
    },
    onSuccess: ({ hit, detail }) => {
      if (!detail) return add(Number(hit.STYLE_ID), `${hit.STYLE_NO} ${hit.PRODUCT_NM ?? ""}`.trim());
      setColors(detail.colors.map((c) => [String(c.STYLE_COLOR_ID), `${hit.STYLE_NO} ${c.COLOR_CD} ${c.COLOR_DISPLAY_NM}`] as const));
      setMessage("컬러를 고르세요.");
    },
    onError: (e) => setMessage(isApiError(e) ? errorText(e) : "담당 브랜드에 이 품번이 없습니다."),
  });
  const needReason = mode === "EXCLUDE" && reason === "";

  return (
    <div>
      {value.length === 0 ? <p className={form.small}>대상을 더하지 않으면 모든 상품에 씁니다.</p> : (
        <div className={table.wrap} tabIndex={0} role="region" aria-label="고른 대상">
          <table className={table.table}>
            <thead><tr><th>구분</th><th>유형</th><th>대상</th><th>제외 까닭</th><th>빼기</th></tr></thead>
            <tbody>
              {value.map((t) => (
                <tr key={`${t.targetTypeCd}:${t.targetId}`}>
                  <td className={table.nowrap}>{label(DISCOUNT_INCLUSION, t.inclusionTypeCd)}</td>
                  <td className={table.nowrap}>{label(DISCOUNT_TARGET_TYPE, t.targetTypeCd)}</td>
                  <td>{t.name}</td>
                  <td>{t.exclusionReasonCd ? label(DISCOUNT_EXCLUSION_REASON, t.exclusionReasonCd) : "-"}</td>
                  <td><button type="button" className={styles.toolSmall} aria-label={`${t.name} 빼기`} onClick={() => { onChange(value.filter((x) => x !== t)); setMessage(`${t.name}을(를) 뺐습니다.`); }}>빼기</button></td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      <div className={`${own.row} ${styles.gapTop}`}>
        <SelectField label="구분" value={mode} onChange={setMode} list={DISCOUNT_INCLUSION} />
        {mode === "EXCLUDE" && <SelectField label="제외 까닭 (필수)" value={reason} onChange={setReason} list={DISCOUNT_EXCLUSION_REASON} empty="고르세요" />}
        <SelectField label="대상 유형" value={kind} onChange={(v) => { setKind(v); setPick(""); setColors([]); setMessage(""); }} list={KINDS} />
        {byStyle && (
          <>
            <label className={form.field}>
              <span>품번</span>
              <input className={form.control} value={styleNo} onChange={(e) => { setStyleNo(e.target.value); setColors([]); setPick(""); }} placeholder="MW26FWKN101" autoComplete="off"
                onKeyDown={(e) => { if (e.key === "Enter") { e.preventDefault(); if (styleNo.trim() && !needReason && !find.isPending) find.mutate(); } }} />
            </label>
            <button type="button" className={styles.toolSmall} disabled={!styleNo.trim() || needReason || find.isPending} onClick={() => find.mutate()}>{kind === "STYLE" ? "상품 더하기" : "컬러 찾기"}</button>
          </>
        )}
        {(!byStyle || colors.length > 0) && (
          <>
            <SelectField label="대상" value={pick} onChange={setPick} list={list} empty="고르세요" />
            <button type="button" className={styles.toolSmall} disabled={!pick || needReason} onClick={() => add(Number(pick), list.find(([c]) => c === pick)![1])}>대상 더하기</button>
          </>
        )}
      </div>
      <p role="status" className={form.small}>{error ? errorText(error) : message}</p>
    </div>
  );
}
