import { Link } from "react-router";
import { AREAS, DOMAINS, FOUND_BY, nameOf, useReview, type Summary } from "../../lib/designReview";
import { shortDateTime } from "../../lib/format";
import form from "../../components/ui/Form.module.css";
import page from "../../components/ui/Page.module.css";
import { Cnt, CountGrid, ReviewFrame, ReviewTable } from "./ReviewFrame";

/** 전체 설계 검토 (1) */
export function ReviewPage() {
  const q = useReview<Summary>("summary");
  const d = q.data;
  const pct = (n: number | null) => n === null ? "미검증" : `${n}%`;
  return (
    <ReviewFrame screen="SUMMARY" q={q}>
      {d && <>
        <section className={page.block} aria-labelledby="review-sum"><h2 id="review-sum">요약</h2><CountGrid label="검토 요약" counts={d.counts} ai={d.aiOpinionCnt} /></section>
        <section className={page.block} aria-labelledby="review-dom"><h2 id="review-dom">도메인별</h2>
          <ReviewTable label="도메인별 결과" head={["도메인", "테이블", "다름", "돌지 못함", "검사하지 않음", "맞음", "AI의 의견", "설계 상태"]}>
            {d.domains.map((x) => <tr key={x.domain}>
              <th scope="row"><Link to={`/design-review/domains/${x.domain}`}>{nameOf(DOMAINS, x.domain)}</Link></th>
              <td><Cnt n={x.tableCnt} /></td><td><Cnt n={x.counts.MISMATCH} /></td><td><Cnt n={x.counts.ERROR} /></td><td><Cnt n={x.counts.NOT_CHECKED} /></td><td><Cnt n={x.counts.MATCH} /></td><td><Cnt n={x.aiOpinionCnt} /></td>
              <td>확정 <Cnt n={x.confirmedCnt} /> · 초안 <Cnt n={x.draftCnt} /></td>
            </tr>)}
          </ReviewTable>
        </section>
        <section className={page.block} aria-labelledby="review-chk"><h2 id="review-chk">검사마다 말하지 못하는 것</h2>
          <ReviewTable label="검사 목록" head={["검사", "돌았나", "본 것", "말하지 못하는 것"]}>
            {d.checks.map((c) => <tr key={c.check}><th scope="row">{c.label}</th><td>{c.status === "DONE" ? "돌았음" : <b>돌지 못함</b>}</td><td><Cnt n={c.examinedCnt} /></td><td>{c.cannotSay}</td></tr>)}
          </ReviewTable>
        </section>
        <section className={page.block} aria-labelledby="review-acc"><h2 id="review-acc">검사와 정확도</h2>
          <p className={form.small}>정확도는 답을 아는 시험 문제로 잰 값입니다. 실제 결함을 모두 찾는다는 뜻이 아닙니다.</p>
          <ReviewTable label="정확도" head={["영역", "찾는 쪽", "시험 수", "찾아낸 비율", "잘못 지적한 비율", "모델", "잰 때"]} empty="아직 재지 않았습니다. 정확하다는 뜻이 아닙니다.">
            {d.accuracy.map((a) => <tr key={`${a.area}${a.foundBy}`}>
              <th scope="row"><Link to={`/design-review/findings?area=${a.area}&foundBy=${a.foundBy}`}>{nameOf(AREAS, a.area)}</Link></th><td>{FOUND_BY[a.foundBy]}</td>
              <td>공개 <Cnt n={a.publicCaseCnt} /> · 비공개 <Cnt n={a.hiddenCaseCnt} /></td>
              <td>{pct(a.recallPct)}{a.targetRecallPct !== null && <span className={page.muted}> (목표 {a.targetRecallPct}% 이상)</span>}</td>
              <td>{pct(a.falsePct)}{a.targetFalsePct !== null && <span className={page.muted}> (목표 {a.targetFalsePct}% 이하)</span>}</td>
              <td>{a.foundBy === "RULE" ? "쓰지 않음" : a.fakeModel === null ? "미검증" : `${a.fakeModel ? "테스트 모델" : "실제 모델"}${a.modelNm ? ` ${a.modelNm}` : ""}`}</td><td>{a.measuredAt ? shortDateTime(a.measuredAt) : "-"}</td>
            </tr>)}
          </ReviewTable>
        </section>
      </>}
    </ReviewFrame>
  );
}
