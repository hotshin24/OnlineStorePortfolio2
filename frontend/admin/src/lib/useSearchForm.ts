import { useState, type FormEvent } from "react";
import { useSearchParams } from "react-router";

// 목록 검색 상태 (공용, 관리자 02 주문 목록에서 빼서 관리자 03부터 함께 씀): 검색 조건·쪽은 주소(?…)에 두고(IM-557 A),
// 입력 칸은 draft, 주소가 바뀌면(뒤로 가기) 입력 칸도 주소 값으로. 검색은 조건이 그대로여도 다시 읽는다(refetch).
export function useSearchForm<K extends string>(keys: readonly K[], defaults: (p: URLSearchParams) => Partial<Record<K, string>>) {
  const [params, setParams] = useSearchParams();
  const toForm = (p: URLSearchParams) => ({ ...(Object.fromEntries(keys.map((k) => [k, p.get(k) ?? ""])) as Record<K, string>), ...defaults(p) });
  const toParams = (f: Record<K, string>) => {
    const p = new URLSearchParams();
    for (const k of keys) if (f[k] && f[k] !== "false") p.set(k, f[k].trim());
    return p;
  };
  const applied = toForm(params);
  const [draft, setDraft] = useState(applied);
  const [synced, setSynced] = useState(params.toString());
  if (synced !== params.toString()) {
    setSynced(params.toString());
    setDraft(applied);
  }
  const query = toParams(applied);
  return {
    draft,
    query,
    set: (k: K, v: string) => setDraft((d) => ({ ...d, [k]: v })),
    /** 검색: 쪽을 1로. 조건이 그대로면 refetch */
    submit: (refetch: () => unknown) => (e: FormEvent) => {
      e.preventDefault();
      const next = toParams({ ...draft, page: "" } as Record<K, string>);
      if (next.toString() === query.toString()) void refetch();
      else setParams(next);
    },
    go: (patch: Partial<Record<K, string>>) => setParams(toParams({ ...applied, ...patch })),
    reset: () => setParams(new URLSearchParams()),
  };
}
