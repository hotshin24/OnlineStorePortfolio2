import Link from "next/link";
import { Suspense } from "react";
import { site } from "@/config/site";
import { SearchButton } from "@/components/search/SearchButton";
import { ImportantNotice } from "@/components/display/ImportantNotice";
import { AccountLink, AskButton, BagButton, MenuToggle } from "./HeaderActions";
import { PreviewNote } from "./PreviewNote";
import { AiStudioLink } from "./AiStudioLink";
import { HeaderFrame } from "./HeaderFrame";
import { PrimaryNav } from "./PrimaryNav";
import styles from "./SiteHeader.module.css";

// 공통 레이아웃 헤더 (시안 header, IM-336 A). 검색은 3차에 켠다 (IM-348 A → IM-1575 조건부 B).
// 헤더 겉 상자는 주소를 읽어(메인이면 겹침, IM-361 A) 동적 경로(상품 목록 등)에서는 Suspense 안에 둔다.
// 주소를 읽기 전에는 보통 헤더 모양으로 같은 내용을 그린다.
export function SiteHeader() {
  const inner = <HeaderInner />;
  return (
    <Suspense fallback={<header className={styles.header}>{inner}</header>}>
      <HeaderFrame>{inner}</HeaderFrame>
    </Suspense>
  );
}

function HeaderInner() {
  return (
    <>
      <PreviewNote />
      <Suspense fallback={null}>
        <ImportantNotice />
      </Suspense>
      <div className={`container ${styles.utilityBar}`}>
        <nav className={styles.utilityLeft} aria-label="Help">
          <Link href="/customer-service">Customer Service</Link>
        </nav>
        <nav className={styles.utilityRight} aria-label="Account and bag">
          <AiStudioLink className={styles.studio} />
          <SearchButton />
          <AskButton />
          <AccountLink />
          <BagButton />
        </nav>
      </div>
      <div className={`container ${styles.brandRow}`}>
        <MenuToggle />
        <Link href="/" className={styles.logo}>
          {site.name}
        </Link>
      </div>
      <Suspense fallback={<div className={styles.navPlaceholder} />}>
        <PrimaryNav />
      </Suspense>
    </>
  );
}
