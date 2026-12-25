import { useState } from "react";
import { Link, useParams } from "react-router";
import { AREAS, DOMAINS, nameOf, useReview, type TableView } from "../../lib/designReview";
import form from "../../components/ui/Form.module.css";
import page from "../../components/ui/Page.module.css";
import { FindingTable } from "./FindingParts";
import { Cnt, EvidenceList, FoundByBadge, ResultBadge, ReviewFrame, ReviewTable, StatusBadge } from "./ReviewFrame";

/** 테이블 하나 (3) */
export function ReviewTablePage() {
  const name = useParams().name ?? "";
  return <TableDetail key={name} name={name} />;
}

function TableDetail({ name }: { name: string }) {
  const q = useReview<TableView>(`tables/${encodeURIComponent(name)}`);
  const [picked, setPicked] = useState<boolean | null>(null);
  const d = q.data, bad = (d?.columns ?? []).filter((c) => c.result === "MISMATCH" || c.result === "ERROR");
  const only = picked ?? bad.length > 0;
  const value = (v: string | null) => v === null ? <span className={page.muted}>견줄 것이 없음</span> : <code>{v}</code>;
  return (
    <ReviewFrame screen="TABLE" q={q} title={<>
      <Link to={d ? `/design-review/domains/${d.domain}` : "/design-review"} className={page.back}>← {d ? nameOf(DOMAINS, d.domain) : "전체"}</Link>
      <div className={page.head}><h1 className={page.title}><code>{name}</code>{d?.label && ` · ${d.label}`} {d && <StatusBadge s={d.designStatus} />}</h1></div>
    </>}>
      {d && <>
        <section className={page.block} aria-labelledby="tab-col"><h2 id="tab-col">컬럼</h2>
          <label className={form.check}><input type="checkbox" checked={only} onChange={(e) => setPicked(e.target.checked)} /> 다른 것만 ({bad.length}개)</label>
          <ReviewTable label="컬럼 비교" head={["컬럼", "설계 문서", "마이그레이션 파일", "실제 DB", "코드에서 쓰는 곳", "결과", "근거"]} empty={only ? "다른 컬럼이 없습니다. 견줄 것이 없던 컬럼은 '다른 것만'을 끄면 보입니다." : "컬럼을 읽지 못했습니다."}>
            {(only ? bad : d.columns).map((c) => <tr key={c.column}><th scope="row"><code>{c.column}</code></th><td>{value(c.doc)}</td><td>{value(c.file)}</td><td>{value(c.db)}</td>
              <td>{c.usageCnt === null ? <Cnt n={null} /> : <Link to={`/design-review/impact?table=${name}&column=${c.column}`}>{c.usageCnt}곳</Link>}</td><td><ResultBadge r={c.result} /></td>
              <td><details><summary>보기</summary><EvidenceList list={c.evidence} /></details></td></tr>)}
          </ReviewTable>
        </section>
        <section className={page.block} aria-labelledby="tab-area"><h2 id="tab-area">검토 항목</h2>
          <ReviewTable label="검토 항목" head={["무엇", "결과", "찾은 쪽", "설계 상태", "설명과 근거"]} empty="이 표를 검토한 항목이 없습니다. 문제가 없다는 뜻이 아닙니다.">
            {d.areas.map((a, i) => <tr key={i}><th scope="row">{nameOf(AREAS, a.area)}</th><td><ResultBadge r={a.result} /></td><td><FoundByBadge f={a.foundBy} /></td><td><StatusBadge s={a.designStatus} /></td><td>{a.note}<EvidenceList list={a.evidence} /></td></tr>)}
          </ReviewTable>
        </section>
        <section className={page.block} aria-labelledby="tab-dec"><h2 id="tab-dec">이 표의 결정</h2>
          <ReviewTable label="결정 목록" head={["결정 번호", "제목", "설계 상태", "뒤에 바뀐 결정"]} empty="이 표를 적은 결정을 찾지 못했습니다.">
            {d.decisions.map((x) => <tr key={x.no}><th scope="row">{x.no}</th><td>{x.title}</td><td><StatusBadge s={x.designStatus} /></td><td>{x.replacedBy ?? "-"}</td></tr>)}
          </ReviewTable>
        </section>
        <section className={page.block} aria-labelledby="tab-find"><h2 id="tab-find">이 표의 결함과 권고</h2>
          <FindingTable label="표의 결함과 권고" list={d.findings} hrefOf={(f) => `/design-review/findings?domain=${d.domain}&foundBy=${f.foundBy}&result=ALL&id=${encodeURIComponent(f.id)}`} empty="기록된 결함과 권고가 없습니다. 문제가 없다는 뜻이 아닙니다." />
        </section>
      </>}
    </ReviewFrame>
  );
}
