"use client";

import { useRouter } from "next/navigation";
import { SORT_OPTIONS, type ProductSort } from "@/lib/product";
import { ListboxSelect } from "@/components/ui/ListboxSelect";
import styles from "./SortSelect.module.css";

// 정렬 고르기 (구현 IM-399 B): 시안 .selectComponent.sort 모양의 공용 드롭다운(components/ui/ListboxSelect, 카드 사이즈와 같음).
// 고르면 주소(?sort=)를 바꾸고 스크롤은 그대로.
export function SortSelect({ value, hrefs }: { value: ProductSort; hrefs: Record<ProductSort, string> }) {
  const router = useRouter();
  return (
    <ListboxSelect
      className={styles.box}
      label="Sort by"
      value={value}
      options={SORT_OPTIONS.map((o) => ({ value: o.value, label: o.label }))}
      onChange={(v) => {
        if (v !== value) router.push(hrefs[v as ProductSort], { scroll: false });
      }}
    />
  );
}
