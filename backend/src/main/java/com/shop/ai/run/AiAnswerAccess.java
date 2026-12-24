package com.shop.ai.run;

import com.shop.admin.service.AdminAuthorization;
import com.shop.ai.agent.AiDefinition;
import com.shop.ai.run.AiRows.Read;
import com.shop.ai.tool.AiSubject;
import com.shop.ai.tool.AiTool;
import tools.jackson.databind.JsonNode;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 관리자가 끝난 답을 지금도 볼 수 있는가 (IM-1027). 그 답이 실제로 읽은 메뉴와 담당 범위(자식 실행까지)를 지금도 모두 가지고 있을 때만이다.
 * 기록이 없거나 읽을 수 없으면 가린다. 업무 자료를 읽지 않은 답은 그대로 보인다. 회원의 답은 본인 자료와 공개 자료뿐이라 보지 않는다.
 */
class AiAnswerAccess {

    private final AiMapper mapper;
    private final AdminAuthorization authz;
    private final Map<String, AiDefinition> definitions;
    private final Map<String, AiTool> tools = new HashMap<>();

    AiAnswerAccess(AiMapper mapper, AdminAuthorization authz, Map<String, AiDefinition> definitions) {
        this.mapper = mapper;
        this.authz = authz;
        this.definitions = definitions;
        for (AiDefinition d : definitions.values()) for (AiTool t : d.tools()) tools.put(t.name(), t);
    }

    /** 한 번의 요청 안에서 여러 답을 볼 때 권한을 한 번만 읽는다 */
    Viewer viewer(AiSubject subject) { return new Viewer(subject); }

    class Viewer {
        private final Long adminId;
        private Set<String> permissions;
        private List<Long> warehouses, brands;

        private Viewer(AiSubject subject) { this.adminId = subject instanceof AiSubject.Admin a ? (Long) a.adminUserId() : null; }

        boolean canSee(long runId, String agentCd) {
            if (adminId == null) return true;
            if (permissions == null) {
                permissions = new HashSet<>(authz.permissions(adminId));
                warehouses = authz.warehouseScopes(adminId);
                brands = authz.brandScopes(adminId);
            }
            AiDefinition d = definitions.get(agentCd);
            if (d == null) return false;
            if (d.review() && !reviewed(runId, d)) return false;
            return mapper.findReads(runId).stream().allMatch(this::still);
        }

        private boolean still(Read r) {
            AiTool t = tools.get(r.toolCd);
            if (t == null) return false;
            if (r.menuCd != null && !permissions.contains(r.menuCd + ":READ")) return false;
            boolean own = !t.ownMenus().isEmpty();
            if (!own && t.scope() == AiTool.Scope.NONE) return true;
            JsonNode s;
            try {
                s = r.appliedScopeJson == null ? null : AiRunStore.JSON.readTree(r.appliedScopeJson);
            } catch (tools.jackson.core.JacksonException e) {
                s = null;
            }
            if (s == null) return false;
            if (own) {
                if (!s.path("menus").isArray()) return false;
                for (JsonNode m : s.path("menus")) if (!permissions.contains(m.asString("") + ":READ")) return false;
            }
            return (!own && t.scope() != AiTool.Scope.WAREHOUSE || within(s.get("warehouses"), warehouses)) && (!own && t.scope() != AiTool.Scope.BRAND || within(s.get("brands"), brands));
        }

        /** 점검은 도구를 거치지 않고 코드가 읽는다: 상품, 그리고 할인 표시까지 보았으면(자식이 다 있으면) 가격 */
        private boolean reviewed(long runId, AiDefinition d) {
            AiRows.Reviewed r = mapper.findReviewed(runId);
            if (r == null || !permissions.contains("PRD_STYLE:READ")) return false;
            if (r.childCnt >= d.childLimit() && !permissions.contains("PRD_PRICE_CHANGE:READ")) return false;
            return r.childCnt == 0 || brands.contains(ALL) || r.brandId != null && brands.contains(r.brandId);
        }
    }

    private static final Long ALL = -1L;

    private static boolean within(JsonNode then, List<Long> now) {
        if (then == null) return false;
        if (now.contains(ALL)) return true;
        if (!then.isArray()) return false;   // 그때는 전체였는데 지금은 일부
        for (JsonNode id : then) if (!id.isIntegralNumber() || !now.contains(id.asLong())) return false;
        return true;
    }
}
