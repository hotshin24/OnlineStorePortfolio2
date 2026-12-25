import { useState } from "react";
import { Link, useLocation, useParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { InfoList } from "../../components/ui/InfoList";
import { Loading } from "../../components/ui/Loading";
import { SectionCard } from "../../components/ui/SectionCard";
import { CONTENT_TYPE, CONTENT_USAGE, DISPLAY_STATUS, label, SALES_CHANNEL } from "../../config/codes";
import { isApiError } from "../../lib/api";
import { formOfContent, type Content } from "../../lib/contents";
import { fetchDisplay } from "../../lib/display";
import { errorText } from "../../lib/errors";
import { date, dateTime, won } from "../../lib/format";
import { mediaSrc } from "../../lib/products";
import { can, useMe } from "../../lib/session";
import { ContentPreview } from "./ContentPreview";
import { DifferenceNotice, DisplayActions, DisplayHistory } from "./DisplayParts";
import form from "../../components/ui/Form.module.css";
import sec from "../../components/ui/FormSections.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";
import own from "./Display.module.css";

// 매거진·룩북 상세 (22번, 태그 트리 11 2-2). 사용 기한의 상태와 모자란 칸은 서버가 준다.
export function ContentDetailPage() {
  const { id = "" } = useParams();
  const passed = (useLocation().state as { notice?: string } | null)?.notice ?? "";
  const [notice, setNotice] = useState(passed);
  const { data: me } = useMe();
  const { data: d, error } = useQuery({ queryKey: ["display", "display-contents", id], queryFn: () => fetchDisplay<Content>("display-contents", id) });
  const back = <Link to="/contents" className={styles.back}>← 매거진·룩북 목록</Link>;
  if (!d) return <>{back}<h1 className={styles.title}>매거진·룩북</h1>{error ? <p className={form.alert} role="alert">{isApiError(error) && error.status === 404 ? "글을 찾을 수 없습니다." : errorText(error)}</p> : <Loading />}</>;
  const products = d.blocks.flatMap((b, n) => (b.kind === "TEXT" ? [] : b.products.map((p, i) => ({ p, where: `덩이 ${n + 1}의 ${i + 1}번`, photo: b.kind === "PHOTO" }))));
  const late = d.usageState === "EXPIRED" || d.usageState === "ENDS_BEFORE_POST";
  return (
    <>
      {back}
      <h1 className={styles.title}>{d.title} <span className={table.badge}>{label(DISPLAY_STATUS, d.status)}</span></h1>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {error && <p className={form.alert} role="alert">{errorText(error)}</p>}
      <DifferenceNotice d={d} />
      {d.missing.length > 0 && <p className={form.notice}>검수를 요청하기 전에 채울 것: {d.missing.join(", ")}</p>}
      <div className={sec.stack}>
        <DisplayActions kind="display-contents" id={id} name={d.title} code={d.contentNo} d={d} onDone={setNotice} />
        <SectionCard title="기본">
          <InfoList rows={[
            ["번호", d.contentNo], ["종류", label(CONTENT_TYPE, d.type)], ["요약", d.summary ?? "없음"], ["게시 기간", `${d.startAt ? dateTime(d.startAt) : "아직 안 정함"} ~ ${d.endAt ? dateTime(d.endAt) : "정하지 않음"}`],
            ["채널", d.channels ? d.channels.map((c) => label(SALES_CHANNEL, c)).join(", ") : "모든 채널"],
          ]} />
          {d.thumbnail && <figure className={own.image}><img className={own.cover} src={mediaSrc(d.thumbnail)} alt={d.thumbnailAlt ?? "설명을 쓰지 않은 목록 사진"} /></figure>}
        </SectionCard>
        <SectionCard title="사진 사용과 광고 표시">
          <InfoList rows={[["사진을 쓸 수 있는 마지막 날", d.usageUntil ? `${date(d.usageUntil)} · ${label(CONTENT_USAGE, d.usageState)}` : "제한 없음"], ["사용 조건", d.usageCondition ?? "없음"], ["대가를 주었는지", d.sponsored ? `주었음 · 고객에게 "${d.sponsorText ?? "문구 없음"}"` : "안 줌"]]} />
          {late && <p className={form.alert}>{d.usageState === "EXPIRED" ? "사진을 쓸 수 있는 날이 지났습니다. 이 사진으로는 게시할 수 없습니다." : "사진을 쓸 수 있는 날이 게시 종료보다 먼저 끝납니다."}</p>}
        </SectionCard>
        <SectionCard title="미리 보기"><ContentPreview title={d.title} summary={d.summary ?? ""} sponsorText={d.sponsored ? (d.sponsorText ?? "") : ""} blocks={formOfContent(d).blocks} /></SectionCard>
        <SectionCard title="연결한 상품">
          {products.length === 0 ? <p className={styles.muted}>연결한 상품이 없습니다.</p> : (
            <div className={table.wrap} tabIndex={0} role="region" aria-label="연결한 상품">
              <table className={table.table}>
                <thead><tr><th>자리</th><th>상품</th><th>모델이 입은 사이즈</th><th>판매가</th><th>고객에게</th></tr></thead>
                <tbody>{products.map(({ p, where, photo }) => (
                  <tr key={where}>
                    <td className={table.nowrap}>{where}{photo && p.x == null && <div className={styles.muted}>점 없음</div>}</td>
                    <td>{p.styleName}<div className={styles.muted}>{can(me, "PRD_STYLE") ? <Link to={`/products/styles/${p.styleId}`}>{p.styleNo}</Link> : p.styleNo} · {p.colorName}</div></td>
                    <td>{photo ? (p.wornSizeName ?? "적지 않음") : "-"}</td>
                    <td className={table.nowrap}>{p.salePriceAmt == null ? "-" : won(p.salePriceAmt)}</td>
                    <td className={table.nowrap}>{!p.visible ? "안 보임" : p.soldOut ? "품절" : "보임"}</td>
                  </tr>
                ))}</tbody>
              </table>
            </div>
          )}
        </SectionCard>
        <DisplayHistory kind="display-contents" id={id} d={d} />
      </div>
    </>
  );
}
