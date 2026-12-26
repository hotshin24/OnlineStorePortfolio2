"use client";

import { useEffect, useState } from "react";
import { DISPLAY_MENU_ENABLED } from "@/config/display";
import { visibleTree, type CategoryNode } from "@/lib/category";
import type { SalesChannel } from "@/lib/channel";

export function useCategoryRecovery(initial: CategoryNode[], channel: SalesChannel) {
  const [recovered, setTree] = useState<CategoryNode[]>([]);
  const tree = initial.length ? initial : recovered;
  const [attempt, setAttempt] = useState(0);
  useEffect(() => {
    if (tree.length) return;
    const controller = new AbortController();
    let timer: ReturnType<typeof setTimeout>;
    let tries = 0;
    const read = async () => {
      try {
        const response = await fetch(`/api/${DISPLAY_MENU_ENABLED ? "menus" : "categories"}`, {
          headers: { "X-Sales-Channel": channel }, cache: "no-store", signal: controller.signal,
        });
        if (!response.ok) throw new Error("Categories unavailable");
        const nodes = visibleTree(await response.json() as CategoryNode[]);
        if (!controller.signal.aborted) setTree(nodes);
      } catch {
        if (!controller.signal.aborted && ++tries < 4) timer = setTimeout(read, 1000 * 2 ** tries);
      }
    };
    void read();
    return () => { controller.abort(); clearTimeout(timer); };
  }, [tree.length, channel, attempt]);
  return { tree, retry: () => setAttempt((n) => n + 1) };
}
