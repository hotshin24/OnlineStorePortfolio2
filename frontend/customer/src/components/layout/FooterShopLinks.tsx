"use client";
import Link from "next/link";
import { categoryHref, type CategoryNode } from "@/lib/category";
import { useCategoryRecovery } from "./useCategoryRecovery";
export function FooterShopLinks({ initial }: { initial: CategoryNode[] }) {
  const { tree, retry } = useCategoryRecovery(initial, "PC");
  return <ul>{tree.map((n) => <li key={n.pathKey}><Link href={categoryHref(n.pathKey!)}>{n.name}</Link></li>)}
    {tree.length === 0 && <li><button type="button" onClick={retry}>Reload shop categories</button></li>}</ul>;
}
