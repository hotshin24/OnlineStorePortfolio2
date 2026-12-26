"use client";

import Image from "next/image";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect, useRef, useState, type FormEvent } from "react";
import { createPortal } from "react-dom";
import { PREVIEW_COUNT, PREVIEW_WAIT_MS, SEARCH_ENABLED, SEARCH_MAX_LENGTH } from "@/config/search";
import { mediaSrc } from "@/config/site";
import { formatPrice } from "@/lib/format";
import type { FeaturedCard } from "@/lib/displayTypes";
import { useViewer } from "@/lib/ownedList";
import { addWord, clearWords, forgetWord, longEnough, previewProducts, searchHref, tidy, useWords } from "@/lib/search";
import form from "@/components/ui/Form.module.css";
import button from "@/components/ui/Button.module.css";
import header from "@/components/layout/SiteHeader.module.css";
import styles from "./Search.module.css";

/** 헤더의 Search: 위에서 창이 내려온다 (IM-1575 조건부 B) */
export function SearchButton() {
  return SEARCH_ENABLED ? <Search /> : null;
}

function Search() {
  const router = useRouter();
  const me = useViewer();
  const words = useWords();
  const ref = useRef<HTMLDialogElement>(null);
  const [open, setOpen] = useState(false);
  const [q, setQ] = useState("");
  const [short, setShort] = useState(false);
  const { items, looking } = usePreview(open ? tidy(q) : "");
  const typed = tidy(q);

  const show = () => (setQ(""), setShort(false), setOpen(true));
  useEffect(() => {
    if (open) ref.current?.showModal();
  }, [open]);
  const close = () => ref.current?.close();
  function go(word: string) {
    addWord(me ?? null, word);
    close();
    router.push(searchHref(word));
  }
  function submit(e: FormEvent) {
    e.preventDefault();
    if (typed && longEnough(typed)) return go(typed);
    setShort(typed !== "");
    ref.current?.querySelector("input")?.focus();
  }

  return (
    <>
      <button type="button" className={header.utilityButton} aria-haspopup="dialog" onClick={(e) => (e.currentTarget.focus(), show())}>
        Search
      </button>
      {/* 헤더 밖에 그린다: 메인에서는 헤더의 글자색이 흰색이라 창 안까지 물려받는다 */}
      {open && createPortal(
      <dialog ref={ref} className={styles.dialog} aria-label="Search" onClose={() => setOpen(false)} onClick={(e) => e.target === e.currentTarget && close()}>
        <div className={`container ${styles.panel}`}>
          <form role="search" action="/search" className={styles.bar} onSubmit={submit}>
            <input type="search" name="q" aria-label="Search products" placeholder="Search products" autoFocus autoComplete="off" enterKeyHint="search" maxLength={SEARCH_MAX_LENGTH} value={q} onChange={(e) => (setQ(e.target.value), setShort(false))} />
            <button type="submit" className={`${button.btn} ${button.dark}`}>
              Search
            </button>
            <button type="button" className={form.textLink} onClick={close}>
              Close<span className={form.srOnly}> search</span>
            </button>
          </form>
          {short && (
            <p className={styles.note} role="alert">
              Enter at least 2 letters.
            </p>
          )}
          <p className={form.srOnly} role="status">
            {looking ? "" : items && typed ? (items.length ? `${items.length} suggested ${items.length === 1 ? "product" : "products"}` : "No suggested products") : ""}
          </p>
          {!typed && !!words?.length && (
            <section aria-labelledby="search-words">
              <h2 id="search-words" className={styles.title}>
                Recent searches
              </h2>
              <ul className={styles.words}>
                {words.map((w) => (
                  <li key={w}>
                    <Link href={searchHref(w)} onClick={(e) => (e.preventDefault(), go(w))}>
                      {w}
                    </Link>
                    <button type="button" aria-label={`Remove ${w}`} onClick={() => forgetWord(w)}>
                      ×
                    </button>
                  </li>
                ))}
              </ul>
              <button type="button" className={form.textLink} onClick={clearWords}>
                Clear all<span className={form.srOnly}> recent searches</span>
              </button>
            </section>
          )}
          {typed && !!items?.length && (
            <section aria-labelledby="search-products" aria-busy={looking}>
              <h2 id="search-products" className={styles.title}>
                Products
              </h2>
              <ul className={styles.preview}>
                {items.map((p) => (
                  <li key={`${p.styleId}-${p.featuredStyleColorId ?? ""}`}>
                    <Link href={`/products/${encodeURIComponent(p.styleNo!)}`} onClick={() => (addWord(me ?? null, typed), close())}>
                      <span className={styles.thumb}>{p.thumbnailUrl && <Image src={mediaSrc(p.thumbnailUrl)!} alt="" fill sizes="64px" unoptimized />}</span>
                      <span>
                        <b>{p.styleNm}</b>
                        <span>
                          {formatPrice(p.salePriceAmt)}
                          {p.soldOut && " · Sold out"}
                        </span>
                      </span>
                    </Link>
                  </li>
                ))}
              </ul>
              <Link className={styles.all} href={searchHref(typed)} onClick={(e) => (e.preventDefault(), go(typed))}>
                See all results for “{typed}”
              </Link>
            </section>
          )}
        </div>
      </dialog>,
      document.body,
      )}
    </>
  );
}

/** 글자를 멈추고 0.3초 뒤에 부르고, 다음 글자를 적으면 앞 요청은 끊는다. 늦게 온 앞 답이 지금 답을 덮지 않는다 */
function usePreview(q: string) {
  const [got, setGot] = useState<{ q: string; items: FeaturedCard[] } | null>(null);
  const [off, setOff] = useState(false);
  const wanted = !off && q !== "" && longEnough(q);
  useEffect(() => {
    if (!wanted) return;
    const stop = new AbortController();
    const t = setTimeout(() => {
      previewProducts(q, stop.signal)
        .then((r) => setGot({ q, items: r.items.slice(0, PREVIEW_COUNT) }))
        .catch((e: { status?: number; name?: string }) => {
          if (stop.signal.aborted) return;
          setGot(null);
          // 껐거나(404) 바쁘면(429, 5xx) 이 쪽을 다시 열 때까지 부르지 않는다. 엔터로 찾는 길은 그대로다
          if (e.status) setOff(true);
        });
    }, PREVIEW_WAIT_MS);
    return () => {
      clearTimeout(t);
      stop.abort();
    };
  }, [q, wanted]);
  return { items: wanted ? (got?.items ?? null) : null, looking: wanted && got?.q !== q };
}
