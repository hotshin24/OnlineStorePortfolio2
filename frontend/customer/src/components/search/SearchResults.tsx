"use client";

import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { useEffect, useState, type FormEvent } from "react";
import { SEARCH_MAX_LENGTH } from "@/config/search";
import { AI_ENABLED } from "@/lib/ai";
import type { Gender } from "@/lib/product";
import { useViewer } from "@/lib/ownedList";
import { addWord, longEnough, searchHref, searchProducts, tidy, type SearchPage, type SearchSort } from "@/lib/search";
import { useShell } from "@/components/layout/ShellProvider";
import { ProductGrid } from "@/components/listing/ProductGrid";
import { SortSelect } from "@/components/listing/SortSelect";
import { Loading } from "@/components/ui/Loading";
import button from "@/components/ui/Button.module.css";
import form from "@/components/ui/Form.module.css";
import list from "@/app/category/[[...path]]/page.module.css";
import styles from "./Search.module.css";

// 검색 결과 (IM-1575 조건부 B). 색인하지 않는 쪽이라 브라우저가 읽는다. 적은 말은 글자 그대로만 보인다.
const TABS: { value: Gender | null; label: string }[] = [
  { value: null, label: "All" },
  { value: "FEMALE", label: "Women" },
  { value: "MALE", label: "Men" },
];
const SORTS = [
  { value: "RELEVANCE", label: "Best match" },
  { value: "NEW", label: "New In" },
  { value: "PRICE_ASC", label: "Price: Low to High" },
];

export function SearchResults() {
  const sp = useSearchParams();
  const q = tidy(sp.get("q") ?? "").slice(0, SEARCH_MAX_LENGTH);
  const g = sp.get("gender"), s = sp.get("sort");
  const gender: Gender | null = g === "MALE" || g === "FEMALE" ? g : null;
  const sort: SearchSort = s === "NEW" || s === "PRICE_ASC" ? s : "RELEVANCE";
  useEffect(() => {
    document.title = q ? `Search: ${q} | MONOWAVE` : "Search | MONOWAVE";
  }, [q]);
  return (
    <div className={`container ${list.page}`}>
      <Bar key={q} q={q} />
      <h1 className={list.title}>{q ? <span className={styles.word}>Results for “{q}”</span> : "Search"}</h1>
      {q && !longEnough(q) && <p>Enter at least 2 letters.</p>}
      {q && longEnough(q) && <Found key={`${q}|${gender}|${sort}`} q={q} gender={gender} sort={sort} />}
    </div>
  );
}

function Bar({ q }: { q: string }) {
  const router = useRouter();
  const me = useViewer();
  const [text, setText] = useState(q);
  function submit(e: FormEvent) {
    e.preventDefault();
    const word = tidy(text);
    if (!word) return (e.currentTarget as HTMLFormElement).querySelector("input")?.focus();
    if (longEnough(word)) addWord(me ?? null, word);
    router.push(searchHref(word));
  }
  return (
    <form role="search" action="/search" className={styles.bar} onSubmit={submit}>
      <input type="search" name="q" aria-label="Search products" placeholder="Search products" autoFocus={!q} autoComplete="off" enterKeyHint="search" maxLength={SEARCH_MAX_LENGTH} value={text} onChange={(e) => setText(e.target.value)} />
      <button type="submit" className={`${button.btn} ${button.dark}`}>
        Search
      </button>
    </form>
  );
}

function Found({ q, gender, sort }: { q: string; gender: Gender | null; sort: SearchSort }) {
  const { openAi } = useShell();
  const [page, setPage] = useState<SearchPage | null>(null);
  const [failed, setFailed] = useState<number | null>(null);
  const [tries, setTries] = useState(0);
  useEffect(() => {
    const stop = new AbortController();
    searchProducts(q, gender, sort, stop.signal)
      .then(setPage)
      .catch((e: { status?: number }) => !stop.signal.aborted && setFailed(e.status ?? 0));
    return () => stop.abort();
  }, [q, gender, sort, tries]);

  if (failed !== null)
    return (
      <div className={form.alert} role="alert">
        <p>{failed === 429 ? "Too many searches. Please try again in a moment." : "We couldn't search right now."}</p>
        <button type="button" className={form.textLink} onClick={() => (setFailed(null), setTries(tries + 1))}>
          Try again
        </button>
      </div>
    );
  if (!page) return <Loading />;
  const total = page.totalCnt ?? page.items?.length ?? 0;
  const none = !page.items?.length;
  return (
    <>
      {!!page.ignored?.length && !none && <p className={`${list.lead} ${styles.word}`}>Showing results without {page.ignored.map((w) => `“${w}”`).join(", ")}.</p>}
      {page.expandedTo && !none && <p className={list.lead}>Also showing results for “{page.expandedTo}”.</p>}
      <div className={list.toolbar}>
        <nav className={list.genderTabs} aria-label="Gender">
          {TABS.map((t) => (
            <Link key={t.label} href={searchHref(q, t.value, sort)} aria-current={t.value === gender ? "page" : undefined} scroll={false}>
              {t.label}
            </Link>
          ))}
        </nav>
        <p className={list.count} role="status">
          {total} {total === 1 ? "product" : "products"}
        </p>
        <SortSelect value={sort} options={SORTS} hrefs={{ RELEVANCE: searchHref(q, gender), NEW: searchHref(q, gender, "NEW"), PRICE_ASC: searchHref(q, gender, "PRICE_ASC") }} />
      </div>
      {none ? (
        <div className={styles.none}>
          <p>We couldn&apos;t find anything for “{q}”.</p>
          {page.suggestion && (
            <p>
              Did you mean <Link href={searchHref(page.suggestion, gender, sort)}>{page.suggestion}</Link>?
            </p>
          )}
          <ul>
            <li>Check the spelling</li>
            <li>Try a more general word</li>
          </ul>
          <p>
            <Link href="/category">See what&apos;s new</Link>
            {AI_ENABLED && (
              <>
                {" · "}
                <button type="button" className={form.textLink} onClick={() => openAi("find")}>
                  Ask our shopping assistant
                </button>
              </>
            )}
          </p>
        </div>
      ) : (
        <ProductGrid heading="Results" search={q} initialItems={page.items!} initialCursor={page.nextCursor ?? null} total={total} query={{ category: null, gender, sort }} />
      )}
    </>
  );
}
