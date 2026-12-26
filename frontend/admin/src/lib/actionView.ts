/** 상세의 단추 하나 (서버 com.shop.admin.web.ActionView). 고객센터, 기획전, 공지가 함께 쓴다 */
export type ActionView = { action: string; allowed: boolean; reason?: string | null; message?: string | null };

/** 권한이 없는 처리는 보이지 않고, 상태 때문이면 끄고 까닭을 적는다 */
export const actionOf = (list: ActionView[] | null | undefined, name: string) => {
  const a = list?.find((x) => x.action === name);
  return { shown: !!a && a.reason !== "NO_PERMISSION", allowed: !!a?.allowed, why: a?.allowed ? "" : (a?.message ?? "") };
};
