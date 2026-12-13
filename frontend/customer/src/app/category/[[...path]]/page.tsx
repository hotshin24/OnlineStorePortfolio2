import Link from "next/link";
import { notFound } from "next/navigation";
import { headers } from "next/headers";
import { Suspense } from "react";
import { categoryCopy } from "@/config/categoryCopy";
import { getCategories, getProductPage } from "@/lib/catalog";
import { categoryHref, categoryTrail, visibleTree } from "@/lib/category";
import { channelFromUserAgent } from "@/lib/channel";
import { LIST_PAGE_SIZE, type Gender, type ProductSort } from "@/lib/product";
import { ProductGrid } from "@/components/listing/ProductGrid";
import { SortSelect } from "@/components/listing/SortSelect";
import styles from "./page.module.css";

// 고객 03 상품 목록 (시안 listCardSlotPage*, 화면 상품목록_화면.pdf). /category = 전체, /category/OUTER/COAT = 그 분류와 하위 분류.
// 성별·정렬은 주소 ?gender=&sort= (PC-356 B, PC-351 A), 첫 40개는 서버가 그리고 더 보기는 브라우저 (IM-395 A).
// 경로·머리글을 읽으므로 Suspense 안에서 그린다 (Cache Components).

type Props = {
  params: Promise<{ path?: string[] }>;
  searchParams: Promise<{ [key: string]: string | string[] | undefined }>;
};

const GENDER_TABS: { value: Gender | null; label: string }[] = [
  { value: null, label: "All" },
  { value: "FEMALE", label: "Women" },
  { value: "MALE", label: "Men" },
];

function one(v: string | string[] | undefined): string | undefined {
  return Array.isArray(v) ? v[0] : v;
}

/** 목록 주소: 분류 경로 + 성별·정렬 (기본값은 주소에 넣지 않음) */
function listHref(pathKey: string | null, gender: Gender | null, sort: ProductSort): string {
  const qs = new URLSearchParams();
  if (gender) qs.set("gender", gender);
  if (sort !== "NEW") qs.set("sort", sort);
  const q = qs.toString();
  return `${pathKey ? categoryHref(pathKey) : "/category"}${q ? `?${q}` : ""}`;
}

export default function CategoryPage(props: Props) {
  return (
    <Suspense fallback={<div className={`container ${styles.skeleton}`} aria-hidden="true" />}>
      <Listing {...props} />
    </Suspense>
  );
}

async function Listing({ params, searchParams }: Props) {
  const path = (await params).path ?? [];
  const sp = await searchParams;
  const pathKey = path.map((p) => decodeURIComponent(p)).join("/") || null;
  const g = one(sp.gender);
  const gender: Gender | null = g === "MALE" || g === "FEMALE" ? g : null;
  const sort: ProductSort = one(sp.sort) === "PRICE_ASC" ? "PRICE_ASC" : "NEW";
  const channel = channelFromUserAgent((await headers()).get("user-agent"));

  const tree = visibleTree(await getCategories(channel));
  const trail = pathKey ? categoryTrail(tree, pathKey) : [];
  if (pathKey && trail.length === 0) notFound();
  const current = trail.at(-1);
  const subcats = current ? (current.children ?? []) : tree;
  const title = current?.name ?? "All Products";
  // 소개 문구는 대분류와 전체만 (IM-397 A)
  const copy = !current ? categoryCopy.ALL : trail.length === 1 ? categoryCopy[current.pathKey!] : undefined;

  const page = await getProductPage(channel, { category: pathKey ?? undefined, gender: gender ?? undefined, sort, size: LIST_PAGE_SIZE });
  const total = page.totalCnt ?? page.items?.length ?? 0;

  return (
    <div className={`container ${styles.page}`}>
      <nav className={styles.breadcrumb} aria-label="Breadcrumb">
        <ol>
          <li>
            <Link href="/">Home</Link>
          </li>
          {!current && <li aria-current="page">All Products</li>}
          {trail.map((n, i) =>
            i === trail.length - 1 ? (
              <li key={n.pathKey} aria-current="page">
                {n.name}
              </li>
            ) : (
              <li key={n.pathKey}>
                <Link href={categoryHref(n.pathKey!)}>{n.name}</Link>
              </li>
            ),
          )}
        </ol>
      </nav>

      <header className={styles.head}>
        <h1 className={styles.title}>{title}</h1>
        {copy && <p className={styles.lead}>{copy}</p>}
        {/* 하위 분류 이동 줄: 바로 아래 단계만, 성별·정렬은 그대로 (IM-398 A) */}
        {subcats.length > 0 && (
          <nav className={styles.subcats} aria-label="Categories">
            <ul>
              {subcats.map((c) => (
                <li key={c.pathKey}>
                  <Link href={listHref(c.pathKey!, gender, sort)}>{c.name}</Link>
                </li>
              ))}
            </ul>
          </nav>
        )}
      </header>

      <div className={styles.toolbar}>
        <nav className={styles.genderTabs} aria-label="Gender">
          {GENDER_TABS.map((t) => (
            <Link key={t.label} href={listHref(pathKey, t.value, sort)} aria-current={t.value === gender ? "page" : undefined} scroll={false}>
              {t.label}
            </Link>
          ))}
        </nav>
        <p className={styles.count} aria-live="polite">
          {total} {total === 1 ? "product" : "products"}
        </p>
        <SortSelect value={sort} hrefs={{ NEW: listHref(pathKey, gender, "NEW"), PRICE_ASC: listHref(pathKey, gender, "PRICE_ASC") }} />
      </div>

      {(page.items?.length ?? 0) === 0 ? (
        <div className={styles.empty}>
          <p>No products found.</p>
          <Link href="/category">View all products</Link>
        </div>
      ) : (
        <ProductGrid
          key={`${pathKey ?? ""}|${gender ?? ""}|${sort}`}
          initialItems={page.items ?? []}
          initialCursor={page.nextCursor ?? null}
          total={total}
          query={{ category: pathKey, gender, sort }}
        />
      )}
    </div>
  );
}
