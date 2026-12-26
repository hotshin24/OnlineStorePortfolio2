import { useSearchParams } from "react-router";
import { SelectField } from "../../components/ui/DialogParts";
import { Pagination } from "../../components/ui/Pagination";
import { SplitView } from "../../components/ui/SectionCard";
import { AREAS, commit8, DOMAINS, FOUND_BY, HANDLING, nameOf, RESULT, SEVERITY, useReview, handling, severity, target, type Finding, type FindingList } from "../../lib/designReview";
import { shortDateTime } from "../../lib/format";
import form from "../../components/ui/Form.module.css";
import page from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";
import { FindingTable } from "./FindingParts";
import { EvidenceList, FoundByBadge, ResultBadge, ReviewFrame, ReviewTable, StatusBadge } from "./ReviewFrame";

const pairs = (o: Record<string, string>): [string, string][] => Object.entries(o);
/** 처음에는 기계 검증이 찾은 "다름과 돌지 못함"만. AI의 의견은 찾은 쪽을 바꾸면 같은 자리에 보인다 */
const FIRST: Record<string, string> = { foundBy: "RULE", result: "PROBLEM", page: "1", size: "50" };

/** 결함과 개선 권고 (4) */
export function ReviewFindingsPage() {
  const [params, setParams] = useSearchParams();
  const at = (k: string) => params.get(k) ?? FIRST[k] ?? "";
  const put = (o: Record<string, string>) => setParams((p) => { const n = new URLSearchParams(p); for (const [k, v] of Object.entries(o)) if (v && v !== FIRST[k]) n.set(k, v); else n.delete(k); return n; });
  const pick = (k: string) => (v: string) => put({ [k]: v, page: "", id: "" });
  const ask = new URLSearchParams();
  for (const k of ["domain", "area", "foundBy", "result", "severity", "handling", "page", "size", "id"]) if (at(k) && at(k) !== "ALL") ask.set(k, at(k));
  const q = useReview<FindingList>("findings", ask);
  const d = q.data;
  const hrefOf = (f: Finding) => { const n = new URLSearchParams(params); n.set("id", f.id); return `/design-review/findings?${n}`; };
  return (
    <ReviewFrame screen="FINDINGS" q={q}>
      <div className={page.filters} role="group" aria-label="거르기"><div className={page.filterRow}>
        <SelectField label="도메인" value={at("domain")} onChange={pick("domain")} list={DOMAINS} empty="전체" />
        <SelectField label="영역" value={at("area")} onChange={pick("area")} list={AREAS} empty="전체" />
        <SelectField label="찾은 쪽" value={at("foundBy")} onChange={pick("foundBy")} list={[...pairs(FOUND_BY), ["ALL", "모두"]]} />
        <SelectField label="결과" value={at("result")} onChange={pick("result")} list={[["PROBLEM", "다름과 돌지 못함"], ...pairs(RESULT), ["ALL", "모두"]]} />
        <SelectField label="심한 정도" value={at("severity")} onChange={pick("severity")} list={[...pairs(SEVERITY), ["NONE", "정하지 않음"]]} empty="전체" />
        <SelectField label="처리" value={at("handling")} onChange={pick("handling")} list={pairs(HANDLING)} empty="전체" />
      </div></div>
      {d && <SplitView
        list={<>
          <FindingTable label="결함 목록" list={d.items} hrefOf={hrefOf} selectedId={at("id")} empty="조건에 맞는 것이 없습니다. 검사하지 않은 것까지 문제가 없다는 뜻은 아닙니다." />
          <Pagination page={d.page} size={d.size} total={d.totalCnt} onPage={(p) => put({ page: String(p) })} onSize={(s) => put({ size: String(s), page: "" })} />
        </>}
        detail={d.selected ? <Detail f={d.selected} /> : <p className={page.muted}>{at("id") ? "이 결과에 없는 결함입니다. 다른 커밋에서 찾은 것일 수 있습니다." : "목록에서 하나를 고르면 근거와 고치는 안이 보입니다."}</p>}
      />}
    </ReviewFrame>
  );
}

function Detail({ f }: { f: Finding }) {
  return (
    <>
      {f.foundBy === "AI" && <p className={form.alert} role="note">AI의 의견입니다. 사람이 확인하지 않았고, 기계 검증의 결과가 아닙니다.</p>}
      <div className={page.card}>
        <h2>{f.item}</h2>
        <p><ResultBadge r={f.result} /><StatusBadge s={f.designStatus} /><FoundByBadge f={f.foundBy} /></p>
        <dl className={table.dl}>
          <dt>어디</dt><dd><code>{target(f)}</code></dd>
          <dt>영역</dt><dd>{nameOf(AREAS, f.area)}</dd>
          <dt>있으면 일어날 일</dt><dd>{f.impact ?? "적혀 있지 않음"}</dd>
          <dt>심한 정도</dt><dd>{severity(f)}</dd>
          <dt>지금</dt><dd>{handling(f)}</dd>
          <dt>담당자</dt><dd>{f.handling?.adminNm ?? "기록 없음"}</dd>
          {f.note && <><dt>설명</dt><dd>{f.note}</dd></>}
        </dl>
        <h3>근거</h3><EvidenceList list={f.evidence} />
        <h3>고치는 안</h3>
        <ReviewTable label="고치는 안" head={["안", "장점", "단점"]} empty="적힌 안이 없습니다.">
          {f.options.map((o) => <tr key={o.title}><th scope="row">{o.title}{o.recommended && <> <span className={table.badge}>추천</span></>}</th><td>{o.pros ?? "-"}</td><td>{o.cons ?? "-"}</td></tr>)}
        </ReviewTable>
        <p className={form.small}>정하는 것은 사람입니다. 이 화면에서 고치지 않습니다.</p>
        <h3>지나온 일</h3>
        <ReviewTable label="지나온 일" head={["때", "무엇", "커밋", "결과"]} empty="기록 없음">
          {f.history.map((h, i) => <tr key={i}><td className={table.nowrap}>{shortDateTime(h.at)}</td><td>{h.what}</td><td>{h.commit ? <code>{commit8(h.commit)}</code> : "-"}</td><td>{h.result ? <ResultBadge r={h.result} /> : "-"}</td></tr>)}
        </ReviewTable>
      </div>
    </>
  );
}
