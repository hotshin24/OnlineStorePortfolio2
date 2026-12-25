package com.shop.ai.tool;

import java.util.Collection;
import java.util.Map;
import java.util.Set;

/**
 * 성공한 조회로 정말 자료를 보았는가 (STB-158 HX-32). 실행이 끝날 때(화면의 "확인하지 못한 자료", 저장하는 실행 상태)와 저장된 기록을 다시 읽을 때가 같은 규칙을 쓴다.
 * 볼 권한이 없어 빠진 것은 0건이 아니라 조회하지 못한 것이다.
 */
public final class AiSeen {

    /** 번호 하나를 찾는 도구. 0건이면 자료가 없다는 뜻이 아니라 그 번호를 찾지 못한 것이다. 담당 밖의 번호도 같은 답이라 있는지 알려 주지 않는다 (D20) */
    private static final Set<String> BY_NUMBER = Set.of("price_request", "style_prices", "style_facts", "style_info", "batch_run");
    /** 볼 수 있는 것만 돌려주는 도구 → 보는 메뉴. 도구의 ownMenus와 같다(AiCatalogTest가 맞댄다) */
    public static final Map<String, Set<String>> OWN = Map.of("today_todo", Set.of("ORD_ORDER", "DLV_SHIPMENT", "PAY_PAYMENT", "INV_STOCK", "PRD_STYLE", "PRD_PRICE_CHANGE"), "style_facts", Set.of("INV_STOCK", "SYS_STAT_PRODUCT"));

    private AiSeen() {}

    /** 찾은 것이 없는 번호 조회면 그 까닭, 아니면 null */
    public static String notFound(String tool, int resultCnt) {
        return resultCnt > 0 || !BY_NUMBER.contains(tool) ? null : tool.equals("batch_run") ? "그 번호를 찾지 못함" : "그 번호를 찾지 못함: 없거나 담당 밖";
    }

    /** 볼 수 있는 것만 받았으면 그 까닭, 아니면 null. menus와 allWarehouses는 조회한 때의 것이다 */
    public static String partly(String tool, Collection<String> menus, boolean allWarehouses) {
        Set<String> own = OWN.get(tool);
        if (own == null || menus == null) return null;
        return menus.containsAll(own) && (allWarehouses || !tool.equals("style_facts")) ? null : "볼 권한이 있는 것만";
    }

    /** 기록할 건수. 요약 하나로만 답하는 번호 조회는 찾았으면 1건이다 */
    public static int count(AiToolGate.Outcome o) { return o.rows().isEmpty() && !o.summary().isEmpty() && BY_NUMBER.contains(o.tool()) ? 1 : o.rows().size(); }

    /** 이 조회로 자료를 보았는가. 목록의 0건은 본 것이다 */
    public static boolean read(AiToolGate.Outcome o) { return o.ok() && notFound(o.tool(), count(o)) == null; }

    /** 성공했지만 다 보지는 못한 까닭, 다 보았으면 null */
    public static String gap(AiToolGate.Outcome o) {
        String none = notFound(o.tool(), count(o));
        return none != null ? none : partly(o.tool(), o.menus(), o.warehouses() != null && o.warehouses().all());
    }
}
