import { useState } from "react";
import { useSearchParams } from "react-router";
import { SelectField } from "../../components/ui/DialogParts";
import { HOW, USAGE_KIND, useReview, type Head, type ImpactView, type UsageKind } from "../../lib/designReview";
import form from "../../components/ui/Form.module.css";
import page from "../../components/ui/Page.module.css";
import { ReviewFrame, ReviewTable } from "./ReviewFrame";

/** 변경 영향도 (7). 이름으로 찾으므로 빠진 곳이 있을 수 있다는 말을 언제나 보인다 */
export function ReviewImpactPage() {
  const [params, setParams] = useSearchParams();
  const name = params.get("table") ?? "", column = params.get("column") ?? "";
  const [draft, setDraft] = useState(name);
  const ask = new URLSearchParams({ table: name, ...(column ? { column } : {}) });
  const q = useReview<ImpactView>("impact", ask, name !== "");
  const head = useReview<Head>("summary", undefined, name === "");   // 표를 고르기 전에도 기준 커밋은 보인다
  const d = name ? q.data : undefined;
  return (
    <ReviewFrame screen="IMPACT" q={name ? q : head}>
      <form className={page.filters} onSubmit={(e) => { e.preventDefault(); const t = draft.trim().toUpperCase(); setParams(t ? { table: t } : {}); }}><div className={page.filterRow}>
        <label className={form.field}><span>표 이름</span><input className={form.control} value={draft} onChange={(e) => setDraft(e.target.value)} placeholder="예: ORD_ORDER" /></label>
        <button type="submit" className={page.search}>찾기</button>
        {d && <SelectField label="컬럼" value={column} onChange={(v) => setParams({ table: name, ...(v ? { column: v } : {}) })} list={d.columns.map((c) => [c, c])} empty="표 전체" />}
      </div></form>
      <p className={form.alert} role="note">찾지 못한 곳이 있을 수 있습니다. 목록에 없다고 안전하다는 뜻이 아닙니다.</p>
      {d && <>
        <section className={page.block} aria-labelledby="imp-use"><h2 id="imp-use"><code>{[d.table, d.column].filter(Boolean).join(".")}</code>을 쓰는 곳 {d.usages.length}곳</h2>
          {(Object.keys(USAGE_KIND) as UsageKind[]).map((k) => {
            const list = d.usages.filter((u) => u.kind === k);
            return <div key={k} className={page.gapTop}><h3>{USAGE_KIND[k]} {list.length}곳</h3>
              <ReviewTable label={USAGE_KIND[k]} head={["위치", "어떻게 쓰나", "찾은 방법"]} empty="찾지 못했습니다. 쓰지 않는다는 뜻이 아닙니다.">
                {list.map((u, i) => <tr key={i}><th scope="row"><code>{u.path}{u.line !== null && `:${u.line}`}</code></th><td>{HOW[u.how]}</td><td>{u.match === "EXACT" ? "이름이 정확히 같음" : "비슷함 (사람이 확인해야 함)"}</td></tr>)}
              </ReviewTable></div>;
          })}
        </section>
        <section className={page.block} aria-labelledby="imp-lim"><h2 id="imp-lim">찾지 못하는 범위</h2><ul>{d.limits.map((x) => <li key={x}>{x}</li>)}</ul></section>
      </>}
    </ReviewFrame>
  );
}
