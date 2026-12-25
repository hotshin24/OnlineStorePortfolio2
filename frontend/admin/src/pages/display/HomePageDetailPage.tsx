import { useState } from "react";
import { Link, useLocation, useNavigate, useParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { InfoList } from "../../components/ui/InfoList";
import { Loading } from "../../components/ui/Loading";
import { SectionCard } from "../../components/ui/SectionCard";
import { BANNER_LAYOUT, DISPLAY_GENDER, DISPLAY_STATUS, HOME_TARGET, label, SALES_CHANNEL } from "../../config/codes";
import { actionOf } from "../../lib/actionView";
import { isApiError } from "../../lib/api";
import { fetchDisplay, fetchDisplays, useDisplayAction } from "../../lib/display";
import { errorText } from "../../lib/errors";
import { dateTime } from "../../lib/format";
import { copyHomePage, missingText, nameOf, sectionName, targetOf, type HomePage, type HomePageRow, type HomeSection } from "../../lib/homePages";
import { DisplayActions, DisplayHistory } from "./DisplayParts";
import { HomePreview } from "./HomePreview";
import form from "../../components/ui/Form.module.css";
import sec from "../../components/ui/FormSections.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

const span = (x: { startAt?: string | null; endAt?: string | null }) => (x.startAt || x.endAt ? `${x.startAt ? dateTime(x.startAt) : "처음부터"} ~ ${x.endAt ? dateTime(x.endAt) : "계속"}` : "판과 같음");

// 메인 화면의 판 하나 (22번, 태그 트리 17의 2장)
export function HomePageDetailPage() {
  const { id = "" } = useParams();
  const navigate = useNavigate();
  const [notice, setNotice] = useState((useLocation().state as { notice?: string } | null)?.notice ?? "");
  const { data: d, error } = useQuery({ queryKey: ["display", "home-pages", id], queryFn: () => fetchDisplay<HomePage>("home-pages", id) });
  const { data: scheduled } = useQuery({ queryKey: ["displays", "home-pages", "approved"], queryFn: async () => (await Promise.all(["SCHEDULED", "PUBLISHED"].map((status) => fetchDisplays<HomePageRow>("home-pages", new URLSearchParams({ status, size: "100" }))))).flatMap((p) => p.items) });
  const copy = useDisplayAction(() => copyHomePage(Number(id)), (r) => void navigate(`/home-pages/${r.pageId}/edit`));
  const back = <Link to="/home-pages" className={styles.back}>← 메인 화면</Link>;
  if (!d) return <>{back}<h1 className={styles.title}>메인 화면의 판</h1>{error ? <p className={form.alert} role="alert">{isApiError(error) && error.status === 404 ? "판을 찾을 수 없습니다." : errorText(error)}</p> : <Loading />}</>;
  // 같은 때 승인된 다른 판. 오류가 아니라, 시작이 가장 늦은 판이 보인다
  const over = !d.startAt || ["ENDED", "REVOKED"].includes(d.status) ? [] : (scheduled ?? []).filter((r) => r.pageId !== d.pageId && r.startAt && (!r.endAt || r.endAt > d.startAt!) && (!d.endAt || r.startAt < d.endAt));
  return (
    <>
      {back}
      <div className={styles.countRow}>
        <h1 className={styles.title}>{d.name} <span className={table.badge}>{label(DISPLAY_STATUS, d.status)}</span></h1>
        {actionOf(d.actions, "COPY").allowed && <button type="button" className={styles.search} disabled={copy.isPending} onClick={() => copy.mutate(undefined)}>{copy.isPending ? "만드는 중…" : "베껴서 새 판"}</button>}
      </div>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {(error || copy.error) && <p className={form.alert} role="alert">{errorText(error ?? copy.error)}</p>}
      {d.missing.length > 0 && <p className={form.notice}>검수를 요청하기 전에 채울 것: {d.missing.map((m) => missingText(m, d.sections)).join(", ")}</p>}
      {d.status === "SCHEDULED" || d.status === "PUBLISHED" ? <p className={form.small}>승인한 판은 고칠 수 없습니다. 베껴서 새 판을 만들고 다시 승인을 받습니다.</p> : null}
      <div className={sec.stack}>
        <DisplayActions kind="home-pages" id={id} name={d.name} code={d.name} d={{ ...d, startAt: d.startAt ?? "" }} onDone={setNotice} />
        {over.length > 0 && (
          <SectionCard title="같은 때의 다른 판">
            <p className={form.notice}>기간이 겹치는 승인된 판이 있습니다. 겹치는 동안에는 시작한 때가 더 늦은 판이 고객에게 보입니다.</p>
            <ul className={styles.lines}>{over.map((r) => <li key={r.pageId}><Link to={`/home-pages/${r.pageId}`}>{r.name}</Link> {dateTime(r.startAt!)} ~ {r.endAt ? dateTime(r.endAt) : "정하지 않음"}{r.visible && " · 지금 보임"}</li>)}</ul>
          </SectionCard>
        )}
        <SectionCard title="기본">
          <InfoList rows={[
            ["판 번호", String(d.version)], ["보이는 기간", `${d.startAt ? dateTime(d.startAt) : "아직 안 정함"} ~ ${d.endAt ? dateTime(d.endAt) : "정하지 않음"}`], ["바꾼 내용과 까닭", d.changeReason ?? "없음"],
            ["베낀 판", d.previousPageId ? <Link key="p" to={`/home-pages/${d.previousPageId}`}>보기</Link> : "없음"], ["검색 제목", d.metaTitle ?? "앱에 정해 둔 것"], ["검색 설명", d.metaDescription ?? "앱에 정해 둔 것"], ["공유 사진", d.shareImage ? "있음" : "없음"],
          ]} />
        </SectionCard>
        <SectionCard title="미리 보기"><HomePreview id={id} written={d.sections.reduce((n, s) => n + s.items.length, 0)} startAt={d.startAt ?? ""} /></SectionCard>
        <SectionCard title="구역">
          {d.sections.length === 0 ? <p className={styles.muted}>구역이 없습니다.</p> : (
            <div className={table.wrap} tabIndex={0} role="region" aria-label="구역 표">
              <table className={table.table}>
                <thead><tr><th>구역</th><th>제목과 내용</th><th>보이는 기간</th><th>채널</th></tr></thead>
                <tbody>{d.sections.map((s, n) => (
                  <tr key={n}>
                    <td className={table.nowrap}>{sectionName(n, s.type)}</td>
                    <td>{s.title ?? "제목 없음"}<Contents s={s} /></td>
                    <td className={table.nowrap}>{span(s)}</td>
                    <td className={table.nowrap}>{s.channels ? s.channels.map((c) => label(SALES_CHANNEL, c)).join(", ") : "모든 채널"}</td>
                  </tr>
                ))}</tbody>
              </table>
            </div>
          )}
        </SectionCard>
        <DisplayHistory kind="home-pages" id={id} d={{ ...d, startAt: d.startAt ?? "" }} />
      </div>
    </>
  );
}

function Contents({ s }: { s: HomeSection }) {
  if (s.type === "TEXT") return <div className={styles.muted}>{s.text}</div>;
  if (s.type === "AUTO") return <div className={styles.muted}>새로 나온 상품 {s.limit}개{s.menuId ? ` · 메뉴 번호 ${s.menuId}` : ""}{s.gender ? ` · ${label(DISPLAY_GENDER, s.gender)}` : ""}</div>;
  return (
    <ul className={styles.lines}>
      {s.layout && <li className={styles.muted}>모양: {label(BANNER_LAYOUT, s.layout)}</li>}
      {s.items.map((i, k) => <li key={k}>{i.title && `${i.title} → `}{label(HOME_TARGET, targetOf(i))} {nameOf(i)}{(i.startAt || i.endAt) && <span className={styles.muted}> · {span(i)}</span>}</li>)}
    </ul>
  );
}
