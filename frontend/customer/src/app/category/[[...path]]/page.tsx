import type { Metadata } from "next";
import Link from "next/link";
import { notFound, permanentRedirect } from "next/navigation";
import { headers } from "next/headers";
import { Suspense } from "react";
import { categoryCopy } from "@/config/categoryCopy";
import { DISPLAY_MENU_ENABLED } from "@/config/display";
import { getMenuRedirect } from "@/lib/display";
import { BackendError, getCategories, getProductPage } from "@/lib/catalog";
import { assetKey, categoryHref, categoryTrail, visibleTree } from "@/lib/category";
import { channelFromUserAgent } from "@/lib/channel";
import { LIST_PAGE_SIZE, SORT_OPTIONS, type Gender, type ProductSort } from "@/lib/product";
import { ProductGrid } from "@/components/listing/ProductGrid";
import { SortSelect } from "@/components/listing/SortSelect";
import { Breadcrumb } from "@/components/ui/Breadcrumb";
import { ListingSkeleton } from "@/components/listing/ListingSkeleton";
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
const FIRST_SORT: ProductSort | null = DISPLAY_MENU_ENABLED ? null : "NEW"; // 전시 메뉴는 담당자가 정한 순서와 고정한 상품이 먼저 (18번 계약)
function listHref(pathKey: string | null, gender: Gender | null, sort: ProductSort | null): string {
  const qs = new URLSearchParams();
  if (gender) qs.set("gender", gender);
  if (sort && sort !== FIRST_SORT) qs.set("sort", sort);
  const q = qs.toString();
  return `${pathKey ? categoryHref(pathKey) : "/category"}${q ? `?${q}` : ""}`;
}

/** 정렬만 다른 주소는 같은 쪽으로 (canonical). 성별은 상품이 달라 따로 둔다 */
export async function generateMetadata({ params, searchParams }: Props): Promise<Metadata> {
  const pathKey = ((await params).path ?? []).map((p) => decodeURIComponent(p)).join("/") || null;
  const g = one((await searchParams).gender);
  const gender = g === "MALE" || g === "FEMALE" ? g : null;
  const tree = visibleTree(await getCategories(channelFromUserAgent((await headers()).get("user-agent"))));
  const current = pathKey ? categoryTrail(tree, pathKey).at(-1) : undefined;
  if (pathKey && !current) return {};
  const tab = gender && GENDER_TABS.find((t) => t.value === gender)?.label;
  return { title: [tab, current?.name ?? "All Products"].filter(Boolean).join(" · "), alternates: { canonical: listHref(pathKey, gender, FIRST_SORT) } };
}

export default function CategoryPage(props: Props) {
  return (
    <Suspense fallback={<ListingSkeleton />}>
      <Listing {...props} />
    </Suspense>
  );
}

async function Listing({ params, searchParams }: Props) {
  const path = (await params).path ?? [];
  const sp = await searchParams;
  const pathKey = path.map((p) => decodeURIComponent(p)).join("/") || null;
  const g = one(sp.gender);
  let gender: Gender | null = g === "MALE" || g === "FEMALE" ? g : null;
  const want = one(sp.sort);
  const sort: ProductSort | null = want === "PRICE_ASC" || want === "NEW" ? want : FIRST_SORT;
  const channel = channelFromUserAgent((await headers()).get("user-agent"));

  const tree = visibleTree(await getCategories(channel));
  const trail = pathKey ? categoryTrail(tree, pathKey) : [];
  if (pathKey && trail.length === 0) {
    // 분류 트리가 비었으면 백엔드를 읽지 못한 것: 없는 분류(404)가 아니라 오류 쪽으로 (고객 12, IM-750 B)
    if (tree.length === 0) throw new BackendError("category tree");
    // 담당자가 주소를 바꾼 전시 메뉴: 서버가 새 주소를 알면 옮긴다
    const moved = DISPLAY_MENU_ENABLED && (await getMenuRedirect(channel, pathKey));
    if (moved && categoryTrail(tree, moved).length > 0) permanentRedirect(listHref(moved, gender, sort));
    notFound();
  }
  const current = trail.at(-1);
  if (current?.genderFixed) gender = null; // 메뉴의 조건에 이미 들어 있다
  const subcats = current ? (current.children ?? []) : tree;
  const title = current?.name ?? "All Products";
  // 소개 문구는 대분류와 전체만 (IM-397 A)
  const copy = !current ? categoryCopy.ALL : trail.length === 1 ? categoryCopy[assetKey(current.pathKey)] : undefined;

  const page = await getProductPage(channel, { category: pathKey ?? undefined, gender: gender ?? undefined, sort, size: LIST_PAGE_SIZE });
  const total = page.totalCnt ?? page.items?.length ?? 0;

  return (
    <div className={`container ${styles.page}`}>
      <Breadcrumb
        className={styles.breadcrumb}
        items={[
          { label: "Home", href: "/" },
          ...(current ? trail.map((n) => ({ label: n.name ?? "", href: categoryHref(n.pathKey!) })) : [{ label: "All Products" }]),
        ]}
      />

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
        {!current?.genderFixed && (
          <nav className={styles.genderTabs} aria-label="Gender">
            {GENDER_TABS.map((t) => (
              <Link key={t.label} href={listHref(pathKey, t.value, sort)} aria-current={t.value === gender ? "page" : undefined} scroll={false}>
                {t.label}
              </Link>
            ))}
          </nav>
        )}
        <p className={styles.count} aria-live="polite">
          {total} {total === 1 ? "product" : "products"}
        </p>
        <SortSelect
          value={sort ?? "FEATURED"}
          options={DISPLAY_MENU_ENABLED ? [{ value: "FEATURED", label: "Featured" }, ...SORT_OPTIONS] : SORT_OPTIONS}
          hrefs={{ FEATURED: listHref(pathKey, gender, null), NEW: listHref(pathKey, gender, "NEW"), PRICE_ASC: listHref(pathKey, gender, "PRICE_ASC") }}
        />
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
