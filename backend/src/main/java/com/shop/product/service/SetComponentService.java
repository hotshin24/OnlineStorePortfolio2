package com.shop.product.service;

import com.shop.common.actor.ActorContext;
import com.shop.common.actor.ActorType;
import com.shop.common.history.DataChangeLog;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.product.domain.LifecycleRows;
import com.shop.product.mapper.StyleLifecycleMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.*;

/**
 * 세트 구성 PRD_SET_COMPONENT 저장·확인·조회 (구현 IM-273 A, 상품 PC-105~PC-109 A, PC-153~PC-164 A, 재고 IC-503 A).
 * <ul>
 *   <li>저장은 세트 SKU 하나의 구성 목록 전체(PUT). 세트 SKU 행 FOR UPDATE → 기존 구성 행 FOR UPDATE 뒤 검사:
 *       ① 세트 스타일 구성 유형 SET ② 구성 SKU는 SINGLE 스타일 SKU, 자기 자신 아님 ③ 구성품 순번 1~구성품 수가 빠짐없이 한 번씩 ④ 최초 사용한 행의 구성 칸 그대로·삭제 안 함.</li>
 *   <li>구성 칸(구성 SKU·수량·순번)이 바뀐 행은 확인을 비우고, 표시·작업 기준 칸만 바뀌면 확인을 유지한다.</li>
 *   <li>확인은 저장한 관리자(행의 마지막 수정자, 없으면 등록자)가 아닌 관리자가 세트 SKU 단위로 한 번에 (PC-154 A).</li>
 *   <li>지정 항목 13개가 바뀌면 데이터 변경 로그 (IM-274 A). 반영 해석: 대상 ID는 세트 SKU ID, 상세에 구성 SKU ID.</li>
 * </ul>
 */
@Service
public class SetComponentService {

    public record Line(Long componentSkuId, Integer componentQty, Integer pieceSn, String componentRoleCd, String breakdownLabelActionCd,
                       String breakdownLabelPositionCn, String repackLabelActionCd, Integer breakdownWorkSortSn, Integer repackWorkSortSn,
                       String breakdownWorkInstructionCn, String repackWorkInstructionCn, String componentDisplayNm, Integer componentDisplaySortSn,
                       String componentPurchaseLinkYn, String setPurchaseLinkYn, Long componentPreviewStyleMediaId) {}

    public record Saved(long setSkuId, int lines, int verificationCleared) {}

    public record Verified(long setSkuId, int verifiedLines) {}

    private final StyleLifecycleMapper mapper;
    private final DataChangeLog changes;
    private final Clock clock;

    public SetComponentService(StyleLifecycleMapper mapper, DataChangeLog changes, Clock clock) {
        this.mapper = mapper;
        this.changes = changes;
        this.clock = clock;
    }

    @Transactional
    public Saved save(long setSkuId, List<Line> lines) {
        requireAdmin();
        Map<String, Object> set = mapper.lockSetSku(setSkuId);
        if (set == null) throw new BusinessException(ErrorCode.STYLE_NOT_FOUND, "SKU가 없습니다: " + setSkuId);
        if (!"SET".equals(set.get("STYLE_COMPOSITION_TYPE_CD"))) throw invalid("세트 스타일의 SKU가 아닙니다 (구성 유형 " + set.get("STYLE_COMPOSITION_TYPE_CD") + ").");
        int pieceQty = ((Number) set.get("PIECE_QTY")).intValue();
        long setStyleId = ((Number) set.get("STYLE_ID")).longValue();
        Map<Long, Map<String, Object>> cur = new LinkedHashMap<>();
        for (Map<String, Object> r : mapper.lockComponents(setSkuId)) cur.put(((Number) r.get("COMPONENT_SKU_ID")).longValue(), r);

        if (lines == null || lines.isEmpty()) throw invalid("구성 행이 없습니다.");
        Set<Long> skuIds = new LinkedHashSet<>();
        Set<Integer> pieces = new TreeSet<>();
        for (Line l : lines) {
            if (l.componentSkuId() == null || l.pieceSn() == null || l.componentRoleCd() == null) throw invalid("구성 SKU·구성품 순번·역할은 필수입니다.");
            if (l.componentSkuId() == setSkuId) throw invalid("세트 SKU 자신을 구성품으로 넣을 수 없습니다.");
            if (!skuIds.add(l.componentSkuId())) throw invalid("같은 구성 SKU가 두 번 있습니다: " + l.componentSkuId());
            if (!pieces.add(l.pieceSn())) throw invalid("구성품 순번이 겹칩니다: " + l.pieceSn());
            if (l.componentQty() != null && l.componentQty() < 1) throw invalid("구성 수량은 1 이상입니다.");
        }
        Set<Integer> want = new TreeSet<>();
        for (int i = 1; i <= pieceQty; i++) want.add(i);
        if (!pieces.equals(want)) throw invalid("구성품 순번은 1부터 구성품 수 " + pieceQty + "까지 빠짐없이 한 번씩입니다: " + pieces);
        Map<Long, String> types = new HashMap<>();
        for (Map<String, Object> r : mapper.findSkuStyles(List.copyOf(skuIds)))
            types.put(((Number) r.get("SKU_ID")).longValue(), (String) r.get("STYLE_COMPOSITION_TYPE_CD"));
        for (Long id : skuIds) {
            if (!types.containsKey(id)) throw invalid("없는 구성 SKU입니다: " + id);
            if (!"SINGLE".equals(types.get(id))) throw invalid("구성 SKU는 단품 스타일의 SKU여야 합니다: " + id);
        }
        for (Line l : lines)
            if (l.componentPreviewStyleMediaId() != null && !Objects.equals(mapper.findMediaStyle(l.componentPreviewStyleMediaId()), setStyleId))
                throw invalid("미리보기 미디어는 세트 스타일의 미디어여야 합니다: " + l.componentPreviewStyleMediaId());

        // 최초 사용한 행: 구성 칸 그대로, 빠지면 안 됨 (PC-155 A)
        for (Map.Entry<Long, Map<String, Object>> e : cur.entrySet()) {
            if (e.getValue().get("FIRST_USED_AT") == null) continue;
            Line l = lines.stream().filter(x -> x.componentSkuId().equals(e.getKey())).findFirst().orElse(null);
            if (l == null || qty(l) != num(e.getValue().get("COMPONENT_QTY")) || l.pieceSn() != num(e.getValue().get("PIECE_SN")))
                throw new BusinessException(ErrorCode.SET_COMPONENT_LOCKED, "풀기·되묶기에 쓴 구성 행은 구성 SKU·수량·순번을 고치거나 지울 수 없습니다: 구성 SKU " + e.getKey());
        }

        LocalDateTime now = LocalDateTime.now(clock);
        int cleared = 0;
        for (Map.Entry<Long, Map<String, Object>> e : cur.entrySet())
            if (!skuIds.contains(e.getKey()) && mapper.deleteComponent(setSkuId, e.getKey()) != 1)
                throw new BusinessException(ErrorCode.SET_COMPONENT_LOCKED, "쓴 구성 행은 지울 수 없습니다: 구성 SKU " + e.getKey());
        for (Line l : lines) {
            LifecycleRows.SetComponent c = row(setSkuId, l);
            Map<String, Object> old = cur.get(l.componentSkuId());
            if (old == null) {
                mapper.insertComponent(c);
                log(setSkuId, c.componentSkuId, Map.of(), c, now);
                continue;
            }
            c.clearVerification = old.get("VERIFIED_AT") != null && (c.componentQty != num(old.get("COMPONENT_QTY")) || c.pieceSn != num(old.get("PIECE_SN")));
            if (c.clearVerification) cleared++;
            mapper.updateComponent(c);
            log(setSkuId, c.componentSkuId, old, c, now);
        }
        return new Saved(setSkuId, lines.size(), cleared);
    }

    @Transactional
    public Verified verify(long adminId, long setSkuId) {
        requireAdmin();
        if (mapper.lockSetSku(setSkuId) == null) throw new BusinessException(ErrorCode.STYLE_NOT_FOUND, "SKU가 없습니다: " + setSkuId);
        List<Map<String, Object>> rows = mapper.lockComponents(setSkuId);
        if (rows.isEmpty()) throw invalid("확인할 구성 행이 없습니다.");
        for (Map<String, Object> r : rows) {
            if (r.get("VERIFIED_AT") != null) continue;
            Object type = r.get("UPDATED_BY_TYPE_CD") != null ? r.get("UPDATED_BY_TYPE_CD") : r.get("CREATED_BY_TYPE_CD");
            Object by = r.get("UPDATED_BY_TYPE_CD") != null ? r.get("UPDATED_BY") : r.get("CREATED_BY");
            if ("ADMIN".equals(String.valueOf(type)) && String.valueOf(adminId).equals(String.valueOf(by)))
                throw new BusinessException(ErrorCode.SET_VERIFY_SELF, "구성을 저장한 관리자는 확인할 수 없습니다: 구성 SKU " + r.get("COMPONENT_SKU_ID"));
        }
        LifecycleRows.Verify v = new LifecycleRows.Verify();
        v.setSkuId = setSkuId;
        v.adminId = adminId;
        v.at = LocalDateTime.now(clock);
        return new Verified(setSkuId, mapper.verifyComponents(v));
    }

    // ================================================================ 세트 풀기·되묶기 지원 (재고 모듈이 부름, 구현 IM-277 A~IM-280 A)

    public record Component(long componentSkuId, int componentQty, int breakdownTotalQty, int repackTotalQty) {}

    /**
     * 풀기·되묶기·정정 트랜잭션의 앞부분 (IC-503 A ②③④): 세트 SKU 행 FOR UPDATE → 구성 행 FOR UPDATE.
     * check면 세트 스타일·구성품 순번 1~구성품 수 완결·모든 행 다른 관리자 확인을 검사한다 (IC-378 C, PC-121 A, PC-154 A). 정정은 원래 처리가 이미 검사를 통과했으므로 건너뛴다.
     */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public List<Component> lockForConversion(long setSkuId, boolean check) {
        Map<String, Object> set = mapper.lockSetSku(setSkuId);
        if (set == null) throw new BusinessException(ErrorCode.SET_CONVERSION_INVALID, "SKU가 없습니다: " + setSkuId);
        List<Map<String, Object>> rows = mapper.lockComponents(setSkuId);
        if (check) {
            if (!"SET".equals(set.get("STYLE_COMPOSITION_TYPE_CD")))
                throw new BusinessException(ErrorCode.SET_CONVERSION_INVALID, "세트 스타일의 SKU만 풀고 묶을 수 있습니다 (구성 유형 " + set.get("STYLE_COMPOSITION_TYPE_CD") + ").");
            int pieceQty = num(set.get("PIECE_QTY"));
            Set<Integer> pieces = new TreeSet<>(), want = new TreeSet<>();
            for (Map<String, Object> r : rows) pieces.add(num(r.get("PIECE_SN")));
            for (int i = 1; i <= pieceQty; i++) want.add(i);
            if (rows.size() != pieceQty || !pieces.equals(want))
                throw new BusinessException(ErrorCode.SET_CONVERSION_INVALID, "구성품 순번이 1부터 구성품 수 " + pieceQty + "까지 빠짐없이 있어야 합니다: " + pieces);
            if (rows.stream().anyMatch(r -> r.get("VERIFIED_AT") == null))
                throw new BusinessException(ErrorCode.SET_CONVERSION_INVALID, "다른 관리자의 구성 확인을 마치지 않은 세트입니다.");
        }
        return rows.stream().map(r -> new Component(((Number) r.get("COMPONENT_SKU_ID")).longValue(), num(r.get("COMPONENT_QTY")),
                num(r.get("BREAKDOWN_COMPONENT_TOTAL_QTY")), num(r.get("REPACK_COMPONENT_TOTAL_QTY")))).toList();
    }

    /** 구성 행 누적 수량 반영 (IC-503 A ⑦, IC-504 A). use = 풀기·되묶기(사용 일시도), 정정은 누적만 */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void recordUse(long setSkuId, long componentSkuId, int breakdownDelta, int repackDelta, boolean use, LocalDateTime at) {
        LifecycleRows.ComponentUse u = new LifecycleRows.ComponentUse();
        u.setSkuId = setSkuId;
        u.componentSkuId = componentSkuId;
        u.breakdownDelta = breakdownDelta;
        u.repackDelta = repackDelta;
        u.use = use;
        u.at = at;
        if (mapper.addComponentUse(u) != 1) throw new BusinessException(ErrorCode.SET_CONVERSION_INVALID, "세트 구성 행이 없습니다: 구성 SKU " + componentSkuId);
    }

    public List<Map<String, Object>> list(long setSkuId) {
        return mapper.findComponents(setSkuId);
    }

    // ================================================================ 도우미

    /** 지정 항목 13개 중 바뀐 칸만 (IM-274 A) */
    private void log(long setSkuId, long componentSkuId, Map<String, Object> old, LifecycleRows.SetComponent c, LocalDateTime now) {
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("COMPONENT_ROLE_CD", c.componentRoleCd);
        after.put("COMPONENT_DISPLAY_NM", c.componentDisplayNm);
        after.put("COMPONENT_DISPLAY_SORT_SN", c.componentDisplaySortSn);
        after.put("COMPONENT_PURCHASE_LINK_YN", c.componentPurchaseLinkYn);
        after.put("SET_PURCHASE_LINK_YN", c.setPurchaseLinkYn);
        after.put("COMPONENT_PREVIEW_STYLE_MEDIA_ID", c.componentPreviewStyleMediaId);
        after.put("BREAKDOWN_LABEL_ACTION_CD", c.breakdownLabelActionCd);
        after.put("BREAKDOWN_LABEL_POSITION_CN", c.breakdownLabelPositionCn);
        after.put("REPACK_LABEL_ACTION_CD", c.repackLabelActionCd);
        after.put("BREAKDOWN_WORK_SORT_SN", c.breakdownWorkSortSn);
        after.put("REPACK_WORK_SORT_SN", c.repackWorkSortSn);
        after.put("BREAKDOWN_WORK_INSTRUCTION_CN", c.breakdownWorkInstructionCn);
        after.put("REPACK_WORK_INSTRUCTION_CN", c.repackWorkInstructionCn);
        Map<String, Object[]> diff = new LinkedHashMap<>();
        for (String col : DataChangeLog.SET_COMPONENT_COLUMNS) {
            Object b = norm(old.get(col)), a = norm(after.get(col));
            if (!Objects.equals(b, a)) diff.put(col, new Object[]{b, a});
        }
        if (!diff.isEmpty()) changes.record("PRD_SET_COMPONENT", setSkuId, diff, "SCREEN", null, "구성 SKU " + componentSkuId, now);
    }

    private static LifecycleRows.SetComponent row(long setSkuId, Line l) {
        LifecycleRows.SetComponent c = new LifecycleRows.SetComponent();
        c.setSkuId = setSkuId;
        c.componentSkuId = l.componentSkuId();
        c.componentQty = qty(l);
        c.pieceSn = l.pieceSn();
        c.componentRoleCd = l.componentRoleCd();
        c.breakdownLabelActionCd = Objects.requireNonNullElse(l.breakdownLabelActionCd(), "KEEP_LABEL");
        c.breakdownLabelPositionCn = l.breakdownLabelPositionCn();
        c.repackLabelActionCd = Objects.requireNonNullElse(l.repackLabelActionCd(), "KEEP_LABEL");
        c.breakdownWorkSortSn = l.breakdownWorkSortSn();
        c.repackWorkSortSn = l.repackWorkSortSn();
        c.breakdownWorkInstructionCn = l.breakdownWorkInstructionCn();
        c.repackWorkInstructionCn = l.repackWorkInstructionCn();
        c.componentDisplayNm = l.componentDisplayNm();
        c.componentDisplaySortSn = l.componentDisplaySortSn();
        c.componentPurchaseLinkYn = yn(l.componentPurchaseLinkYn());
        c.setPurchaseLinkYn = yn(l.setPurchaseLinkYn());
        c.componentPreviewStyleMediaId = l.componentPreviewStyleMediaId();
        return c;
    }

    private static int qty(Line l) {
        return l.componentQty() == null ? 1 : l.componentQty();
    }

    private static int num(Object v) {
        return ((Number) v).intValue();
    }

    private static Object norm(Object v) {
        if (v instanceof BigDecimal b) return b.longValue();
        if (v instanceof Number n) return n.longValue();
        return v;
    }

    private static String yn(String v) {
        if (v == null) return "Y";
        if (!v.equals("Y") && !v.equals("N")) throw invalid("Y 또는 N이어야 합니다: " + v);
        return v;
    }

    private static void requireAdmin() {
        if (ActorContext.current().type() != ActorType.ADMIN)
            throw new BusinessException(ErrorCode.ADMIN_ACTOR_REQUIRED, "세트 구성은 관리자만 고칠 수 있습니다.");
    }

    private static BusinessException invalid(String m) {
        return new BusinessException(ErrorCode.SET_COMPONENT_INVALID, m);
    }
}
