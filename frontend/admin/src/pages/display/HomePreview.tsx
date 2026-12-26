import { useState } from "react";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { Loading } from "../../components/ui/Loading";
import { SALES_CHANNEL } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { num, won } from "../../lib/format";
import { fetchHomeView, type HomeView } from "../../lib/homePages";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import own from "./Display.module.css";

/** 저장한 판이 고객에게 나갈 모양 (서버의 고객 응답 그대로). 순서, 글, 사진만 같고 꾸밈은 간단하다 */
export function HomePreview({ id, written, startAt }: { id: string; written: number; startAt: string }) {
  const [channel, setChannel] = useState("PC");
  const [at, setAt] = useState("");
  const { data, error, isFetching } = useQuery({ queryKey: ["display", "home-pages", id, "view", channel, at], queryFn: () => fetchHomeView(id, channel, at), placeholderData: keepPreviousData, retry: false });
  const wide = channel === "PC";
  const shown = data?.sections.reduce((n, s) => n + (s.banners?.length ?? 0) + (s.exhibitions?.length ?? 0) + (s.kind === "PRODUCTS" ? (s.products?.length ?? 0) : 0), 0) ?? 0;
  return (
    <div>
      <div role="group" aria-label="미리 볼 채널" className={own.moves}>
        {SALES_CHANNEL.map(([c, n]) => <button key={c} type="button" className={styles.toolSmall} aria-pressed={channel === c} onClick={() => setChannel(c)}>{n}</button>)}
      </div>
      <label className={form.field}><span>이때의 모양 (비우면 {startAt ? "시작 시각이나 지금" : "지금"})</span><input type="datetime-local" className={form.control} value={at} onChange={(e) => setAt(e.target.value)} /></label>
      <p className={form.small}>순서와 글, 사진은 고객 화면과 같고 꾸밈은 간단하게 보입니다. 상품과 기획전은 지금의 상태로 봅니다. 지금 팔지 않는 상품과 끝난 기획전은 고객에게 보이지 않아 여기서도 빠집니다.</p>
      {data && <p className={shown < written ? form.notice : form.small} role="status">직접 넣은 칸 {num(written)}개 가운데 {num(shown)}개가 보입니다.</p>}
      {error && <p className={form.alert} role="alert">{errorText(error)}</p>}
      {!data ? !error && <Loading /> : (
        <div className={own.scroll} role="region" aria-label="미리 보기" tabIndex={0} aria-busy={isFetching}>
          <article className={wide ? own.framePc : own.frame}>
            {data.sections.length === 0 && <p className={styles.muted}>보일 구역이 없습니다. 이대로면 고객은 앱에 정해 둔 기본 화면을 봅니다.</p>}
            {data.sections.map((s, n) => <SectionView key={n} s={s} wide={wide} />)}
          </article>
        </div>
      )}
    </div>
  );
}

function SectionView({ s, wide }: { s: HomeView["sections"][number]; wide: boolean }) {
  const pic = (pc: string | null | undefined, mobile: string | null | undefined, alt: string) => { const src = (wide ? pc : mobile) ?? pc ?? mobile; return src && <img className={own.banner} src={src} alt={alt} />; };
  return (
    <section className={own.block} aria-label={s.title ?? s.kind}>
      {s.title && <p className={own.previewHeading}>{s.title}</p>}
      {s.text && <p className={own.text}>{s.text}</p>}
      {s.banners && <div className={s.layout === "TILE" ? own.tiles : undefined}>{s.banners.map((b, n) => (
        <div key={n} className={s.layout === "IMAGE_LEFT" || s.layout === "IMAGE_RIGHT" ? own.beside : undefined}>
          {s.layout !== "IMAGE_RIGHT" && pic(b.pcImageUrl, b.mobileImageUrl, b.alt ?? "")}
          <p><b>{b.title}</b>{b.text && <><br />{b.text}</>}<br /><span className={styles.muted}>{b.ctaLabel && `[${b.ctaLabel}] `}{b.href}</span></p>
          {s.layout === "IMAGE_RIGHT" && pic(b.pcImageUrl, b.mobileImageUrl, b.alt ?? "")}
        </div>
      ))}</div>}
      {s.products && <ul className={own.cards}>{s.products.map((p) => {
        const c = p.colors.find((x) => x.styleColorId === p.featuredStyleColorId), src = c?.thumbnailUrl ?? p.thumbnailUrl;
        return <li key={`${p.styleId}:${p.featuredStyleColorId ?? 0}`}>{src && <img className={own.thumb} src={src} alt="" />}<span>{p.styleNm}{c && <span className={styles.muted}> {c.colorDisplayNm}</span>}<br />{p.soldOut ? "Sold out" : p.salePriceAmt == null ? "" : won(p.salePriceAmt)}</span></li>;
      })}</ul>}
      {s.exhibitions && <ul className={own.cards}>{s.exhibitions.map((e) => <li key={e.exhibitionNo}>{pic(e.pcImageUrl, e.mobileImageUrl, "")}<span>{e.name}<br /><span className={styles.muted}>{e.summary}</span></span></li>)}</ul>}
      {s.moreHref && <p className={styles.muted}>전체 보기 {s.moreHref}</p>}
    </section>
  );
}
