import { useState } from "react";
import { Link, useLocation, useParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { InfoList } from "../../components/ui/InfoList";
import { Loading } from "../../components/ui/Loading";
import { SectionCard } from "../../components/ui/SectionCard";
import { DISPLAY_SORT, DISPLAY_STATUS, EXHIBITION_TYPE, label, SALES_CHANNEL } from "../../config/codes";
import { isApiError } from "../../lib/api";
import { fetchDisplay, type Exhibition, type ExhibitionSection } from "../../lib/display";
import { errorText } from "../../lib/errors";
import { dateTime, num, won } from "../../lib/format";
import { mediaSrc } from "../../lib/products";
import { can, useMe } from "../../lib/session";
import { DifferenceNotice, DisplayActions, DisplayHistory } from "./DisplayParts";
import form from "../../components/ui/Form.module.css";
import sec from "../../components/ui/FormSections.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";
import own from "./Display.module.css";

// 기획전 상세 (22번, 태그 트리 10 2-2). 할인율과 고객에게 보이는지는 서버가 센 값이다.
const channelText = (v: string[] | null | undefined) => (v ? v.map((c) => label(SALES_CHANNEL, c)).join(", ") : "모든 채널");
const period = (from: string | null | undefined, to: string | null | undefined) => (!from && !to ? "" : `${from ? dateTime(from) : "처음"} ~ ${to ? dateTime(to) : "정하지 않음"}`);

export function ExhibitionDetailPage() {
  const { id = "" } = useParams();
  const passed = (useLocation().state as { notice?: string } | null)?.notice ?? "";
  const [notice, setNotice] = useState(passed);
  const { data: d, error } = useQuery({ queryKey: ["display", "exhibitions", id], queryFn: () => fetchDisplay<Exhibition>("exhibitions", id) });
  const back = <Link to="/exhibitions" className={styles.back}>← 기획전 목록</Link>;
  if (error && !d) return <>{back}<h1 className={styles.title}>기획전</h1><p className={form.alert} role="alert">{isApiError(error) && error.status === 404 ? "기획전을 찾을 수 없습니다." : errorText(error)}</p></>;
  if (!d) return <>{back}<h1 className={styles.title}>기획전</h1><Loading /></>;
  const over = d.maxDiscountRt != null && d.maxDiscountRt > d.discount.maxRt;
  return (
    <>
      {back}
      <h1 className={styles.title}>{d.name} <span className={table.badge}>{label(DISPLAY_STATUS, d.status)}</span></h1>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {error && <p className={form.alert} role="alert">{errorText(error)}</p>}
      <DifferenceNotice d={d} />
      <div className={sec.stack}>
        <DisplayActions kind="exhibitions" id={id} name={d.name} code={d.exhibitionNo} d={d} onDone={setNotice} />
        <SectionCard title="기본">
          <InfoList rows={[
            ["번호", d.exhibitionNo], ["유형", label(EXHIBITION_TYPE, d.type)], ["고객에게 보일 이름", d.displayName], ["요약", d.summary ?? "없음"], ["혜택과 유의 사항", d.benefitNotice ?? "없음"], ["노출 기간", period(d.startAt, d.endAt)], ["채널", channelText(d.channels)],
            ["상품 상세에 보임", d.detailPage ? `보임, 순서 ${num(d.detailPriority)}` : "안 보임"],
          ]} />
        </SectionCard>
        <SectionCard title="할인율 문구">
          <InfoList rows={[["적은 문구", d.maxDiscountRt == null ? "없음" : `최대 ${d.maxDiscountRt}%`], ["지금 상품의 할인율", d.discount.productCount === 0 ? "보이는 상품이 없음" : `최대 ${d.discount.maxRt}% (상품 ${num(d.discount.maxRtProductCount)}개), 최소 ${d.discount.minRt}%, 모두 ${num(d.discount.productCount)}개`]]} />
          {over && <p className={form.alert}>적은 문구가 지금 상품의 실제 최대 할인율보다 큽니다. 이대로는 승인되지 않습니다.</p>}
        </SectionCard>
        <SectionCard title="대표 이미지">{d.pcImage && d.mobileImage ? <Images pc={d.pcImage} mobile={d.mobileImage} /> : <p className={styles.muted}>없습니다.</p>}</SectionCard>
        <SectionCard title="탭과 상품">
          {d.sections.length === 0 ? <p className={styles.muted}>탭이 없습니다.</p> : d.sections.map((s, n) => <Tab key={s.sectionId} s={s} no={n + 1} />)}
        </SectionCard>
        <DisplayHistory kind="exhibitions" id={id} d={d} />
      </div>
    </>
  );
}

const Images = ({ pc, mobile }: { pc: string; mobile: string }) => (
  <div className={own.images}>{([["PC", pc], ["모바일", mobile]] as const).map(([n, x]) => <figure key={n}><figcaption>{n}</figcaption><img src={mediaSrc(x)} alt={`${n} 이미지`} /></figure>)}</div>
);

function Tab({ s, no }: { s: ExhibitionSection; no: number }) {
  const { data: me } = useMe();
  return (
    <section className={own.tab} aria-label={`탭 ${no} ${s.name}`}>
      <h3>{no}. {s.name} {!s.use && <span className={table.badge}>쓰지 않음</span>}</h3>
      <p className={form.small}>{[s.description, label(DISPLAY_SORT, s.defaultSort), period(s.startAt, s.endAt), s.channels && channelText(s.channels)].filter(Boolean).join(" · ")}</p>
      {s.pcImage && s.mobileImage && <><Images pc={s.pcImage} mobile={s.mobileImage} /><p className={form.small}>이미지 설명: {s.alt}</p></>}
      {s.items.length === 0 ? <p className={styles.muted}>상품이 없습니다.</p> : (
        <div className={`${table.wrap} ${styles.gapTop}`} tabIndex={0} role="region" aria-label={`탭 ${no}의 상품`}>
          <table className={table.table}>
            <thead><tr><th>순서</th><th>사진</th><th>상품</th><th>고정</th><th>판매가</th><th>할인율</th><th>고객에게</th><th>그만 보일 때</th><th>메모</th></tr></thead>
            <tbody>{s.items.map((i, n) => (
              <tr key={`${i.styleId}:${i.styleColorId ?? ""}`}>
                <td>{n + 1}</td>
                <td>{i.thumbnailUrl ? <img className={own.thumb} src={mediaSrc(i.thumbnailUrl)} alt="" /> : "-"}</td>
                <td>{i.styleName}<div className={styles.muted}>{can(me, "PRD_STYLE") ? <Link to={`/products/styles/${i.styleId}`}>{i.styleNo}</Link> : i.styleNo} · {i.colorName ?? "모든 컬러"}</div></td>
                <td className={table.nowrap}>{i.pin ? `${i.pin}번` : "-"}{i.pin && (i.pinStartAt || i.pinEndAt) ? <div className={styles.muted}>{period(i.pinStartAt, i.pinEndAt)}</div> : null}</td>
                <td className={table.nowrap}>{i.salePriceAmt == null ? "-" : won(i.salePriceAmt)}</td>
                <td className={table.nowrap}>{i.discountRt == null ? "-" : `${i.discountRt}%`}</td>
                <td className={table.nowrap}>{!i.visible ? "안 보임" : i.soldOut ? "품절" : "보임"}</td>
                <td className={table.nowrap}>{i.endAt ? dateTime(i.endAt) : "-"}</td>
                <td>{i.note ?? "-"}</td>
              </tr>
            ))}</tbody>
          </table>
        </div>
      )}
    </section>
  );
}
