import { useState } from "react";
import { Link, useParams } from "react-router";
import { DOMAINS, nameOf, useReview, type DomainView } from "../../lib/designReview";
import form from "../../components/ui/Form.module.css";
import page from "../../components/ui/Page.module.css";
import { FindingTable } from "./FindingParts";
import { Cnt, CountGrid, ReviewFrame, ReviewTable, StatusBadge } from "./ReviewFrame";

/** 도메인 하나 (2) */
export function ReviewDomainPage() {
  const domain = useParams().domain ?? "";
  const q = useReview<DomainView>(`domains/${encodeURIComponent(domain)}`);
  const [find, setFind] = useState("");
  const [only, setOnly] = useState(false);
  const d = q.data, name = nameOf(DOMAINS, domain), key = find.trim().toUpperCase();
  // 재지 못한 표는 "다름이 없는 표"가 아니라서 거를 때에도 남긴다
  const tables = (d?.tables ?? []).filter((t) => (!key || t.table.includes(key) || (t.label ?? "").includes(find.trim())) && (!only || t.counts.MISMATCH !== 0 || t.counts.ERROR !== 0));
  return (
    <ReviewFrame screen="DOMAIN" q={q} title={<><Link to="/design-review" className={page.back}>← 전체</Link><h1 className={page.title}>{name} 설계 검토</h1></>}>
      {d && <>
        <section className={page.block} aria-labelledby="dom-sum"><h2 id="dom-sum">요약</h2><CountGrid label={`${name} 요약`} counts={d.counts} ai={d.aiOpinionCnt} /></section>
        <section className={page.block} aria-labelledby="dom-tab"><h2 id="dom-tab">테이블 {d.tables.length}개</h2>
          <div className={page.filterRow}>
            <label className={form.field}><span>찾기</span><input type="search" className={form.control} placeholder="표 이름이나 한글 이름" value={find} onChange={(e) => setFind(e.target.value)} /></label>
            <label className={form.check}><input type="checkbox" checked={only} onChange={(e) => setOnly(e.target.checked)} /> 다름이나 돌지 못함이 있는 것만 (재지 못한 표도 보임)</label>
          </div>
          <div className={page.gapTop}><ReviewTable label="테이블 목록" head={["표", "한글 이름", "차수", "컬럼 수", "설계 상태", "다름", "돌지 못함", "검사하지 않음", "맞음"]} empty="조건에 맞는 표가 없습니다.">
            {tables.map((t) => <tr key={t.table}><th scope="row"><Link to={`/design-review/tables/${t.table}`}><code>{t.table}</code></Link></th><td>{t.label ?? "-"}</td><td>{t.phase === null ? "모름" : `${t.phase}차`}</td><td><Cnt n={t.columnCnt} /></td><td><StatusBadge s={t.designStatus} /></td>
              <td><Cnt n={t.counts.MISMATCH} /></td><td><Cnt n={t.counts.ERROR} /></td><td><Cnt n={t.counts.NOT_CHECKED} /></td><td><Cnt n={t.counts.MATCH} /></td></tr>)}
          </ReviewTable></div>
        </section>
        <section className={page.block} aria-labelledby="dom-find"><h2 id="dom-find">이 도메인의 다름</h2>
          <FindingTable label="도메인의 다름" list={d.findings.slice(0, 10)} hrefOf={(f) => `/design-review/findings?domain=${domain}&foundBy=${f.foundBy}&id=${encodeURIComponent(f.id)}`} empty="기계 검증이 찾은 다름이 없습니다. 검사하지 않은 것은 위의 수를 보세요." />
          <Link to={`/design-review/findings?domain=${domain}`} className={page.tool}>모두 보기</Link>
        </section>
      </>}
    </ReviewFrame>
  );
}
