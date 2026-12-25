import { useMutation } from "@tanstack/react-query";
import { Link, useSearchParams } from "react-router";
import { SelectField } from "../../components/ui/DialogParts";
import { KpiGrid } from "../../components/ui/KpiGrid";
import { Pagination } from "../../components/ui/Pagination";
import { commit8, DOMAINS, fetchSchemaCheck, PAIRS, RESULT, SIDE, useReview, type CompareRow, type CompareView, type Counts, type Side } from "../../lib/designReview";
import { errorText } from "../../lib/errors";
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
  const ask = new URLSearchParams({ pair: at("pair"), page: at("page"), size: at("size") });
  if (at("domain")) ask.set("domain", at("domain"));
  if (at("result") !== "ALL") ask.set("result", at("result"));
  const q = useReview<CompareView>("compare", ask);
  const d = q.data;
  const live = useMutation({ mutationFn: fetchSchemaCheck });   // 부를 때마다 DB를 읽으므로 단추를 눌렀을 때만
  return (
    <ReviewFrame screen="COMPARE" q={q}>
      <div className={page.filters} role="group" aria-label="거르기"><div className={page.filterRow}>
        <SelectField label="견줄 두 쪽" value={at("pair")} onChange={(v) => put({ pair: v, page: "" })} list={PAIRS} />
        <SelectField label="도메인" value={at("domain")} onChange={(v) => put({ domain: v, page: "" })} list={DOMAINS} empty="전체" />
        <SelectField label="결과" value={at("result")} onChange={(v) => put({ result: v, page: "" })} list={[...Object.entries(RESULT), ["ALL", "모두"]] as [string, string][]} />
      </div></div>
      <p className={form.small}>실제 DB는 표와 칸의 모양만 읽습니다. 저장된 자료는 읽지 않습니다.</p>
      {d && <>
        <CompareCounts label="비교한 수" n={d.comparedCnt} c={d.counts} />
        <div className={page.gapTop}><CompareTable label="비교 결과" left={SIDE[left] || "왼쪽"} right={SIDE[right] || "오른쪽"} rows={d.items} empty={d.comparedCnt ? "조건에 맞는 것이 없습니다." : "이 두 쪽은 아직 견주지 않았습니다. 같다는 뜻이 아닙니다."} /></div>
        <Pagination page={d.page} size={d.size} total={d.totalCnt} onPage={(p) => put({ page: String(p) })} onSize={(s) => put({ size: String(s), page: "" })} />
        <section className={`${page.block} ${page.gapTop}`} aria-labelledby="cmp-live"><h2 id="cmp-live">이 서버의 DB와 지금 견주기</h2>
          <p className={form.small}>위의 결과와 따로, 이 서버가 지금 쓰는 DB의 모양을 마이그레이션으로 만든 기준과 견줍니다. 읽기만 하고 저장하지 않습니다.</p>
          <button type="button" className={page.tool} disabled={live.isPending} onClick={() => live.mutate()}>{live.isPending ? "견주는 중…" : "실제 DB와 지금 견주기"}</button>
          {live.error && <p className={form.alert} role="alert">{errorText(live.error)}</p>}
          {live.data && <div className={page.gapTop} role="status">
            <p>기준 커밋 <code>{commit8(live.data.baselineCommit)}</code> · {live.data.notice}</p>
            <CompareCounts label="지금 견준 수" n={live.data.comparedCnt} c={live.data.counts} />
            <CompareTable label="지금 견준 결과" left="기준" right="이 서버의 DB" rows={live.data.items} empty="다른 것도 견주지 못한 것도 없습니다. 모양만 견준 결과입니다." />
          </div>}
        </section>
      </>}
    </ReviewFrame>
  );
}

function CompareCounts({ label, n, c }: { label: string; n: number | null; c: Counts }) {
  const one = (key: string, name: string, value: number | null) => ({ key, label: name, value: value ?? null, empty: "재지 못함" });
  return <KpiGrid label={label} items={[one("all", "견준 것", n), one("same", "같음", c.MATCH), one("diff", "다름", c.MISMATCH), one("known", "알고 둔 차이", c.KNOWN), one("none", "견줄 것이 없음", c.NOT_CHECKED), one("err", "돌지 못함", c.ERROR)]} />;
}

function CompareTable({ label, left, right, rows, empty }: { label: string; left: string; right: string; rows: CompareRow[]; empty: string }) {
  const value = (v: string | null) => v == null ? <span className={page.muted}>견줄 것이 없음</span> : <code>{v}</code>;
  const name = (r: CompareRow) => <code>{[r.table, r.column].filter(Boolean).join(".") || "표를 가리키지 않음"}</code>;
  return (
    <ReviewTable label={label} head={["표와 컬럼", "항목", left, right, "결과", "근거"]} empty={empty}>
      {rows.map((r, i) => <tr key={i}><th scope="row">{r.table ? <Link to={`/design-review/tables/${r.table}`}>{name(r)}</Link> : name(r)}</th><td>{r.item}</td><td>{value(r.left)}</td><td>{value(r.right)}</td><td><ResultBadge r={r.result} /></td>
        <td>{r.evidence.length > 0 ? <details><summary>보기</summary><EvidenceList list={r.evidence} /></details> : "-"}</td></tr>)}
    </ReviewTable>
  );
}
