import type { ReactNode } from "react";
import { useQuery } from "@tanstack/react-query";
import { Link, useParams, useSearchParams } from "react-router";
import { Loading } from "../../components/ui/Loading";
import { StepsTable } from "./StepsTable";
import { usd } from "../../lib/aiAdmin";
import { fetchContest, outcome, seconds, stuck, type ContestCustomer } from "../../lib/aiContest";
import { errorText } from "../../lib/errors";
import { num, shortDateTime } from "../../lib/format";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";

// 대회 한 회 (화면 승인 2026-12-25). 순위 없음, 고객은 늘 번호 차례. 모델이나 코드가 서로 다르면 나란히 놓지 않고 한 명씩만 보인다
export function ContestPage() {
  const { contestId = "" } = useParams();
  const [sp, setSp] = useSearchParams();
  const { data: r, error } = useQuery({ queryKey: ["aiContest", contestId], queryFn: () => fetchContest(contestId) });
  const back = <Link className={styles.back} to="/ai/contests">← 쇼핑 대회</Link>;
  if (!r) return <>{back}{error ? <p className={form.alert} role="alert">{errorText(error)}</p> : <Loading />}</>;
  const who = r.customers.find((c) => c.personaCd === sp.get("who"));
  const shown = r.comparable ? r.customers : [who ?? r.customers[0]];
  const pick = (c: ContestCustomer) => setSp(who === c && r.comparable ? {} : { who: c.personaCd }, { replace: true });
  const line = (name: string, cell: (c: ContestCustomer) => ReactNode) => (
    <tr><th scope="row">{name}</th>{shown.map((c) => <td key={c.personaCd}>{cell(c)}</td>)}</tr>
  );
  return (
    <>
      {back}
      <div className={styles.head}>
        <h1 className={styles.title}>대회 {r.contestNo ?? r.id} <span className={r.fake ? table.badge : table.badgeStrong}>{r.fake ? "테스트 모델 · 실제 AI 결과가 아님" : `실제 모델 · ${r.modelNm ?? "이름 없음"}`}</span></h1>
        <p className={styles.sub}>{shortDateTime(r.openedAt)} ~ {shortDateTime(r.closedAt)} · 커밋 {r.commit ?? "-"} · DB {r.environmentNm ?? "이름 없음"} · 미리 돌려 둔 결과</p>
      </div>
      {r.fake && <div className={form.notice} role="note">이 기록은 연결을 확인하려고 돌린 테스트 모델의 것입니다. 외부 AI를 호출하지 않는 시험용 응답입니다. 실제 AI의 실력이나 비용으로 읽지 마세요.</div>}
      {(r.notes.length > 0 || !r.comparable) && (
        <div className={form.notice} role="note">
          {!r.comparable && <strong>조건이 서로 달라 나란히 견주지 않습니다: {r.differ.join(", ")}</strong>}
          {r.notes.map((n, i) => <div key={i}>{n}</div>)}
        </div>
      )}
      <section className={styles.block} aria-labelledby="same-h">
        <h2 id="same-h">{r.comparable ? "나란히 보기" : "한 명씩 보기"}</h2>
        {!r.comparable && (
          <div className={styles.buttons} role="group" aria-label="고객 고르기">
            {r.customers.map((c) => <button key={c.personaCd} type="button" className={styles.toolSmall} aria-pressed={shown[0] === c} onClick={() => pick(c)}>{c.personaCd} {c.personaNm}</button>)}
          </div>
        )}
        <p className={form.small}>과제가 서로 달라 순위를 매기지 않습니다. 성공은 AI의 말이 아니라 DB의 주문, 결제, 재고로 확인했습니다.</p>
        <div className={table.wrap}>
          <table className={table.table}>
            <caption className={form.srOnly}>고객마다의 결과</caption>
            <thead><tr><th scope="col">항목</th>{shown.map((c) => <th key={c.personaCd} scope="col">{c.personaCd} {c.personaNm}</th>)}</tr></thead>
            <tbody>
              {line("과제", (c) => c.goalNm)}
              {!r.comparable && line("모델", (c) => (c.fake ? "테스트 모델" : c.modelNm ?? "-"))}
              {line("결과", (c) => <span className={c.success === true ? table.badge : table.badgeStrong}>{outcome(c)}</span>)}
              {line("까닭", (c) => c.verdictNote ?? "-")}
              {line("단계", (c) => (c.started && c.used ? `${num(c.used.steps)}${c.limit ? ` / ${num(c.limit.steps)}` : ""}` : "-"))}
              {line("걸린 시간", (c) => (c.started ? seconds(c.elapsedMs) : "-"))}
              {line("비용", (c) => (c.started && c.used ? <>{usd(c.used.costUsd)}{(c.fake ?? r.fake) && <div className={styles.muted}>계산값, 실제로 낸 돈 아님</div>}</> : "-"))}
              {line("막힌 곳", stuck)}
              {r.comparable && line("행동", (c) => <button type="button" className={styles.toolSmall} aria-pressed={who === c} aria-label={`${c.personaCd} ${c.personaNm} 행동 보기`} onClick={() => pick(c)}>{who === c ? "닫기" : "행동 보기"}</button>)}
            </tbody>
          </table>
        </div>
      </section>
      <div aria-live="polite">{(who || !r.comparable) && <Way c={who ?? shown[0]} />}</div>
    </>
  );
}

function Way({ c }: { c: ContestCustomer }) {
  return (
    <section className={styles.block} aria-labelledby="way-h">
      <h2 id="way-h">{c.personaCd} {c.personaNm}: 지나간 길</h2>
      {c.route.length === 0 ? <p>지나간 화면이 없습니다.</p> : <ol>{c.route.map((s, i) => <li key={i}>{s.path} · {num(s.steps)}단계 · {seconds(s.elapsedMs)}</li>)}</ol>}
      {c.problems.length > 0 && <><h3>찾은 문제</h3><ul>{c.problems.map((p, i) => <li key={i}>{p.kind} · {p.where} · {p.note}</li>)}</ul></>}
      <StepsTable steps={c.steps} />
    </section>
  );
}
