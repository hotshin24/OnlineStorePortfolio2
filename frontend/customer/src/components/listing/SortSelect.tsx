"use client";

import { useRouter } from "next/navigation";
import { SORT_OPTIONS } from "@/lib/product";
import { ListboxSelect } from "@/components/ui/ListboxSelect";
import styles from "./SortSelect.module.css";

// 정렬 고르기 (구현 IM-399 B): 시안 .selectComponent.sort 모양의 공용 드롭다운(components/ui/ListboxSelect, 카드 사이즈와 같음).
// 고르면 주소(?sort=)를 바꾸고 스크롤은 그대로.
// options: 기획전은 탭의 기본 순서(Featured)가 하나 더 있다 (3차)
export function SortSelect<T extends string>({ value, hrefs, options = SORT_OPTIONS }: { value: T; hrefs: Record<T, string>; options?: { value: string; label: string }[] }) {
  const router = useRouter();
  return (
    <ListboxSelect
      className={styles.box}
      label="Sort by"
      value={value}
      options={options}
      onChange={(v) => {
        if (v !== value) router.push(hrefs[v as T], { scroll: false });
      }}
    />
  );
}
