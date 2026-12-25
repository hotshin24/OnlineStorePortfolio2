import { Link, useSearchParams } from "react-router";
import { SelectField } from "../../components/ui/DialogParts";
import { KpiGrid } from "../../components/ui/KpiGrid";
import { Pagination } from "../../components/ui/Pagination";
import { DOMAINS, PAIRS, RESULT, SIDE, useReview, type CompareView, type Side } from "../../lib/designReview";
import form from "../../components/ui/Form.module.css";
import page from "../../components/ui/Page.module.css";
import { EvidenceList, ResultBadge, ReviewFrame, ReviewTable } from "./ReviewFrame";

const FIRST: Record<string, string> = { pair: "DOC,FILE", result: "MISMATCH", page: "1", size: "50" };

/** 문서·DB·코드 정합성 비교 (5) */
export function ReviewComparePage() {
  const [params, setParams] = useSearchParams();
  const at = (k: string) => params.get(k) ?? FIRST[k] ?? "";
  const put = (o: Record<string, string>) => setParams((p) => { const n = new URLSearchParams(p); for (const [k, v] of Object.entries(o)) if (v && v !== FIRST[k]) n.set(k, v); else n.delete(k); return n; });
  const [left, right] = at("pair").split(",") as [Side, Side];
  const ask = new URLSearchParams({ left, right, page: at("page"), size: at("size") });
  if (at("domain")) ask.set("domain", at("domain"));
  if (at("result") !== "ALL") ask.set("result", at("result"));
  const q = useReview<CompareView>("compare", ask);
  const d = q.data, none = { empty: "재지 못함" };
  const value = (v: string | null) => v === null ? <span className={page.muted}>견줄 것이 없음</span> : <code>{v}</code>;
  return (
    <ReviewFrame screen="COMPARE" q={q}>
      <div className={page.filters} role="group" aria-label="거르기"><div className={page.filterRow}>
        <SelectField label="견줄 두 쪽" value={at("pair")} onChange={(v) => put({ pair: v, page: "" })} list={PAIRS} />
        <SelectField label="도메인" value={at("domain")} onChange={(v) => put({ domain: v, page: "" })} list={DOMAINS} empty="전체" />
        <SelectField label="결과" value={at("result")} onChange={(v) => put({ result: v, page: "" })} list={[...Object.entries(RESULT), ["ALL", "모두"]] as [string, string][]} />
      </div></div>
      <p className={form.small}>실제 DB는 표와 칸의 모양만 읽습니다. 저장된 자료는 읽지 않습니다.</p>
      {d && <>
        <KpiGrid label="비교한 수" items={[{ key: "all", label: "견준 것", value: d.comparedCnt, ...none }, { key: "same", label: "같음", value: d.counts.MATCH, ...none }, { key: "diff", label: "다름", value: d.counts.MISMATCH, ...none }, { key: "none", label: "견줄 것이 없음", value: d.counts.NOT_CHECKED, ...none }, { key: "err", label: "돌지 못함", value: d.counts.ERROR, ...none }]} />
        <div className={page.gapTop}><ReviewTable label="비교 결과" head={["표와 컬럼", "항목", SIDE[left] ?? "왼쪽", SIDE[right] ?? "오른쪽", "결과", "근거"]} empty={d.comparedCnt ? "조건에 맞는 것이 없습니다." : "이 두 쪽은 아직 견주지 않았습니다. 같다는 뜻이 아닙니다."}>
          {d.items.map((r, i) => <tr key={i}><th scope="row"><Link to={`/design-review/tables/${r.table}`}><code>{[r.table, r.column].filter(Boolean).join(".")}</code></Link></th><td>{r.item}</td><td>{value(r.left)}</td><td>{value(r.right)}</td><td><ResultBadge r={r.result} /></td><td><details><summary>보기</summary><EvidenceList list={r.evidence} /></details></td></tr>)}
        </ReviewTable></div>
        <Pagination page={d.page} size={d.size} total={d.totalCnt} onPage={(p) => put({ page: String(p) })} onSize={(s) => put({ size: String(s), page: "" })} />
      </>}
    </ReviewFrame>
  );
}
