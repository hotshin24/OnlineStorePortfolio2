package com.shop.product.service;

import com.shop.common.actor.ActorContext;
import com.shop.common.actor.ActorType;
import com.shop.common.history.StatusHistory;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.product.domain.LifecycleRows;
import com.shop.product.mapper.StyleLifecycleMapper;
import com.shop.product.media.MediaStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.*;

/**
 * 스타일·컬러·SKU 판매 상태, 출시 전 취소, 승인 전 삭제 (구현 결정 IM-265 A~IM-272 A, 상품 정책명세 "판매 상태"·"단종과 삭제").
 * <ul>
 *   <li>판매 중지: 판매 중 → 판매 중지, 재개: 판매 중지 → 판매 중, 단종: 최초 승인 뒤 판매 준비·판매 중·판매 중지 → 단종(되돌릴 수 없음, PC-27 A).
 *       판매 중지 사유는 구현 상수 코드 5개 + 상세(기타면 필수), 상태 이력의 사유 칸 (IM-266 A, PC-29 B).</li>
 *   <li>단종은 같은 트랜잭션에서 하위 컬러·SKU도 단종(이미 단종이면 그대로, 행마다 상태 이력). 하위 사유는 상위와 같다 (IM-267 A).</li>
 *   <li>스타일을 단종하면 진행 중 표시 기록도 같은 트랜잭션에서 사유 단종으로 끝낸다 (STB-122).</li>
 *   <li>진행 중 주문·재고 확보는 건드리지 않고 결제 시작 때 다시 막는다 (IM-268 A, PaymentService.start).</li>
 *   <li>출시 전 취소: 최초 승인 전 어느 단계든, 검수 요청 중이면 함께 거두고, 결재 대기 가격 행을 철회한다 (IM-269 A).</li>
 *   <li>승인 전 삭제: 시즌 행 잠금(발번과 같은 순서) → 딸린 행 삭제 → 품번을 SYS_RETIRED_KEY로, 미디어 파일은 커밋 뒤 (IM-270 A~IM-272 A).</li>
 * </ul>
 * 반영 해석: 판매 중지는 판매 중일 때만(판매 준비는 CHECK가 최초 판매 개시 일시를 요구해 막힘, 숨김은 노출 여부로), 최초 승인 전 컬러는 CHECK가 판매 준비만 허용해
 * 단종 전파에서 빼고 그 컬러의 SKU도 뺀다, 후속 상품 대체(REPLACED)는 연관 상품(2차)이 없어 받지 않는다.
 * 권한·브랜드 범위는 컨트롤러가 검사한다 (IM-275 A).
 */
@Service
public class StyleLifecycleService {

    private static final Logger log = LoggerFactory.getLogger(StyleLifecycleService.class);

    /** 판매 중지 사유 (구현 상수, IM-266 A, 상품 PC-346 A로 LEGAL_ISSUE, 구현 IM-323 A) */
    public static final Set<String> SUSPEND_REASONS = Set.of("QUALITY_ISSUE", "CONTENT_ERROR", "PRICE_ERROR", "STOCK_ISSUE", "LEGAL_ISSUE", "OTHER");
    /** 화면에서 빼고 나면 지울 수 있는 것. 이것만 걸렸을 때는 무엇을 빼야 하는지 알린다 */
    private static final Map<String, String> FIRST_REMOVE = Map.of("STYLE_RELATION", "연관 상품", "WAITING_FABRIC", "확인을 기다리는 원단", "DRAFT_CLAIM", "승인 전의 기능성 표시");
    /** 단종 사유 (PRD DISCONTINUATION_REASON, REPLACED는 연관 상품 2차라 받지 않음) */
    public static final Set<String> DISCONTINUE_REASONS = Set.of("SEASON_END", "LOW_SALES", "QUALITY_ISSUE", "MATERIAL_UNAVAILABLE");
    /** 출시 전 취소 사유 (PRE_LAUNCH_CANCEL_REASON) */
    public static final Set<String> DROP_REASONS = Set.of("COST_OVER", "SAMPLE_REJECTED", "FACTORY_UNAVAILABLE", "PLAN_CHANGED");

    public enum Action { SUSPEND, RESUME, DISCONTINUE }

    public record Result(long id, String saleStatusCd, List<Long> cascadedColorIds, List<Long> cascadedSkuIds) {}

    public record Dropped(long styleId, List<Long> withdrawnPriceHistIds) {}

    public record Deleted(long styleId, String reservedStyleNo, int deletedMediaFiles) {}

    private final StyleLifecycleMapper mapper;
    private final DisplayPublisher publisher;
    private final StatusHistory history;
    private final PriceChangeService prices;
    private final MediaStorage storage;
    private final Clock clock;
    private final com.shop.inventory.service.StockRowService stockRows;
    private final org.springframework.context.ApplicationEventPublisher events;

    /** 단종이 커밋된 뒤 찜과 알림 신청을 지우라고 알림 (상품 42 세부 B) */
    public record Discontinued(Long styleId, Long styleColorId, Long skuId) {}

    public StyleLifecycleService(StyleLifecycleMapper mapper, DisplayPublisher publisher, StatusHistory history, PriceChangeService prices,
                                 MediaStorage storage, Clock clock, com.shop.inventory.service.StockRowService stockRows,
                                 org.springframework.context.ApplicationEventPublisher events) {
        this.events = events;
        this.stockRows = stockRows;
        this.mapper = mapper;
        this.publisher = publisher;
        this.history = history;
        this.prices = prices;
        this.storage = storage;
        this.clock = clock;
    }

    // ================================================================ 판매 상태 (IM-266 A, IM-267 A)

    @Transactional
    public Result changeStyle(long styleId, Action action, String reasonCd, String reasonDesc) {
        requireAdmin();
        DisplayPublisher.Locked locked = lock(styleId);
        Map<String, Object> s = mapper.findStyleStatus(styleId);
        if ("PRE_LAUNCH_CANCELED".equals(s.get("STYLE_STAGE_CD"))) throw conflict("출시 전 취소한 스타일입니다.");
        if (s.get("FIRST_REGISTRATION_APPROVED_AT") == null) throw conflict("최초 승인 전 스타일은 판매 상태를 바꿀 수 없습니다(출시 전 취소·삭제를 쓰세요).");
        LocalDateTime now = LocalDateTime.now(clock);
        String from = (String) s.get("SALE_STATUS_CD");
        Transition t = transition(action, from, reasonCd, reasonDesc);
        apply("PRD_STYLE", styleId, t, now);
        List<Long> colors = new ArrayList<>(), skus = new ArrayList<>();
        if (action == Action.DISCONTINUE)
            for (Map<String, Object> c : mapper.findColorsOfStyle(styleId)) {
                if (c.get("FIRST_APPROVED_AT") == null) continue;   // 승인 전 컬러는 판매 준비만 (CHECK), 전파에서 뺌
                long colorId = id(c.get("STYLE_COLOR_ID"));
                if (!"DISCONTINUED".equals(c.get("SALE_STATUS_CD"))) {
                    apply("PRD_STYLE_COLOR", colorId, new Transition((String) c.get("SALE_STATUS_CD"), "DISCONTINUED", t.reasonCd, t.desc), now);
                    colors.add(colorId);
                }
                skus.addAll(cascadeSkus(colorId, t, now));
            }
        if (action == Action.DISCONTINUE) publisher.closeDiscontinued(locked, now);   // 화면에서 사라지므로 표시 기록도 같은 트랜잭션에서 끝낸다 (STB-122)
        return new Result(styleId, t.to, colors, skus);
    }

    @Transactional
    public Result changeColor(long styleColorId, Action action, String reasonCd, String reasonDesc) {
        requireAdmin();
        Map<String, Object> c0 = mapper.findColorStatus(styleColorId);
        if (c0 == null) throw notFound("컬러", styleColorId);
        lock(id(c0.get("STYLE_ID")));
        Map<String, Object> c = mapper.findColorStatus(styleColorId);
        if (c.get("FIRST_APPROVED_AT") == null) throw conflict("승인 전 컬러는 판매 상태를 바꿀 수 없습니다.");
        LocalDateTime now = LocalDateTime.now(clock);
        Transition t = transition(action, (String) c.get("SALE_STATUS_CD"), reasonCd, reasonDesc);
        apply("PRD_STYLE_COLOR", styleColorId, t, now);
        List<Long> skus = action == Action.DISCONTINUE ? cascadeSkus(styleColorId, t, now) : List.of();
        return new Result(styleColorId, t.to, List.of(), skus);
    }

    @Transactional
    public Result changeSku(long skuId, Action action, String reasonCd, String reasonDesc) {
        requireAdmin();
        Map<String, Object> k0 = mapper.findSkuStatus(skuId);
        if (k0 == null) throw notFound("SKU", skuId);
        lock(id(k0.get("STYLE_ID")));
        Map<String, Object> k = mapper.findSkuStatus(skuId);
        if (k.get("COLOR_FIRST_APPROVED_AT") == null) throw conflict("승인 전 컬러의 SKU는 판매 상태를 바꿀 수 없습니다.");
        Transition t = transition(action, (String) k.get("SALE_STATUS_CD"), reasonCd, reasonDesc);
        apply("PRD_SKU", skuId, t, LocalDateTime.now(clock));
        return new Result(skuId, t.to, List.of(), List.of());
    }

    private List<Long> cascadeSkus(long styleColorId, Transition t, LocalDateTime now) {
        List<Long> out = new ArrayList<>();
        for (Map<String, Object> k : mapper.findSkusOfColor(styleColorId)) {
            if ("DISCONTINUED".equals(k.get("SALE_STATUS_CD"))) continue;
            long skuId = id(k.get("SKU_ID"));
            apply("PRD_SKU", skuId, new Transition((String) k.get("SALE_STATUS_CD"), "DISCONTINUED", t.reasonCd, t.desc), now);
            out.add(skuId);
        }
        return out;
    }

    private record Transition(String from, String to, String reasonCd, String desc) {}

    private static Transition transition(Action action, String from, String reasonCd, String reasonDesc) {
        String desc = blank(reasonDesc);
        if (desc != null && desc.length() > 334) throw invalid("상세 사유는 334자 이내입니다.");
        return switch (action) {
            case SUSPEND -> {
                if (reasonCd == null || !SUSPEND_REASONS.contains(reasonCd)) throw invalid("판매 중지 사유 코드가 잘못됐습니다: " + reasonCd);
                if ("OTHER".equals(reasonCd) && desc == null) throw invalid("기타 사유는 상세가 필수입니다.");
                if (!"ON_SALE".equals(from)) throw conflict("판매 중일 때만 판매 중지할 수 있습니다: " + from);
                yield new Transition(from, "SUSPENDED", reasonCd, desc);
            }
            case RESUME -> {
                if (!"SUSPENDED".equals(from)) throw conflict("판매 중지 상태가 아닙니다: " + from);
                yield new Transition(from, "ON_SALE", null, desc);
            }
            case DISCONTINUE -> {
                if ("REPLACED".equals(reasonCd)) throw invalid("후속 상품 대체는 연관 상품(2차)이 생긴 뒤 받습니다.");
                if (reasonCd == null || !DISCONTINUE_REASONS.contains(reasonCd)) throw invalid("단종 사유 코드가 잘못됐습니다: " + reasonCd);
                if ("DISCONTINUED".equals(from)) throw conflict("이미 단종했습니다.");
                yield new Transition(from, "DISCONTINUED", reasonCd, desc);
            }
        };
    }

    private void apply(String table, long id, Transition t, LocalDateTime now) {
        LifecycleRows.SaleStatus s = new LifecycleRows.SaleStatus();
        s.id = id;
        s.fromCd = t.from;
        s.toCd = t.to;
        s.at = now;
        if ("DISCONTINUED".equals(t.to)) {
            events.publishEvent(new Discontinued("PRD_STYLE".equals(table) ? id : null, "PRD_STYLE_COLOR".equals(table) ? id : null, "PRD_SKU".equals(table) ? id : null));
            s.discontinuedAt = now;
            s.discontinuationReasonCd = t.reasonCd;
        }
        int n = switch (table) {
            case "PRD_STYLE" -> mapper.updateStyleSaleStatus(s);
            case "PRD_STYLE_COLOR" -> mapper.updateColorSaleStatus(s);
            default -> mapper.updateSkuSaleStatus(s);
        };
        if (n != 1) throw conflict("판매 상태가 바뀌었습니다. 다시 확인하세요.");
        history.record(table, id, "SALE_STATUS_CD", t.from, t.to, t.reasonCd, t.desc, now);
    }

    // ================================================================ 출시 전 취소 (IM-269 A)

    @Transactional
    public Dropped drop(long adminId, long styleId, String reasonCd, String reasonDesc) {
        requireAdmin();
        if (reasonCd == null || !DROP_REASONS.contains(reasonCd)) throw invalid("출시 전 취소 사유 코드가 잘못됐습니다: " + reasonCd);
        String desc = blank(reasonDesc);
        lock(styleId);
        Map<String, Object> s = mapper.findStyleStatus(styleId);
        if ("PRE_LAUNCH_CANCELED".equals(s.get("STYLE_STAGE_CD"))) throw conflict("이미 출시 전 취소한 스타일입니다.");
        if (s.get("FIRST_REGISTRATION_APPROVED_AT") != null) throw conflict("최초 승인 뒤에는 출시 전 취소를 할 수 없습니다(단종을 쓰세요).");
        LocalDateTime now = LocalDateTime.now(clock);
        LifecycleRows.Drop d = new LifecycleRows.Drop();
        d.styleId = styleId;
        d.fromStageCd = (String) s.get("STYLE_STAGE_CD");
        d.reasonCd = reasonCd;
        d.at = now;
        d.cancelInspection = "REVIEW_REQUESTED".equals(s.get("REGISTRATION_STATUS_CD"));
        if (mapper.dropStyle(d) != 1) throw conflict("스타일 상태가 바뀌었습니다. 다시 확인하세요.");
        if (d.cancelInspection)   // 검수 요청을 거둔 행: 사유 코드가 있는 되돌림 행이라 승인 근거 조회에서 빠진다
            history.record("PRD_STYLE", styleId, "REGISTRATION_STATUS_CD", "REVIEW_REQUESTED", "DRAFT", "PRE_LAUNCH_DROPPED", "출시 전 취소로 검수 요청 거둠", now);
        history.record("PRD_STYLE", styleId, "STYLE_STAGE_CD", d.fromStageCd, "PRE_LAUNCH_CANCELED", reasonCd, desc, now);
        // 결재 대기·반영 전 가격 행 철회 (사유 OTHER + "출시 전 취소"). 특가를 철회하면 복귀 행도 함께 빠지므로 남은 행만 다시 본다
        List<Long> withdrawn = new ArrayList<>();
        for (Map<String, Object> r : mapper.findWaitingPriceHists(styleId)) {
            long id = id(r.get("PRICE_HIST_ID"));
            if (withdrawn.contains(id)) continue;
            withdrawn.addAll(prices.withdrawRow(adminId, id, "OTHER", "출시 전 취소").withdrawnPriceHistIds());
        }
        return new Dropped(styleId, withdrawn);
    }

    // ================================================================ 승인 전 삭제 (IM-270 A~IM-272 A)

    @Transactional
    public Deleted delete(long styleId) {
        requireAdmin();
        if (mapper.lockSeasonOfStyle(styleId) == null) throw notFound("스타일", styleId);   // 발번과 같은 시즌 잠금 (IM-272 A)
        lock(styleId);
        Map<String, Object> s = mapper.findStyleForDelete(styleId);
        if (s.get("FIRST_REGISTRATION_APPROVED_AT") != null)
            throw new BusinessException(ErrorCode.STYLE_DELETE_BLOCKED, "최초 승인 뒤 스타일은 지울 수 없습니다(단종을 쓰세요).");
        Map<String, Object> refs = mapper.countBlockingRefs(styleId);
        List<String> blocking = refs.entrySet().stream().filter(e -> ((Number) e.getValue()).longValue() > 0).map(Map.Entry::getKey).sorted().toList();
        if (!blocking.isEmpty())
            throw new BusinessException(ErrorCode.STYLE_DELETE_BLOCKED, FIRST_REMOVE.keySet().containsAll(blocking)
                    ? "먼저 빼 주세요: " + String.join(", ", blocking.stream().map(FIRST_REMOVE::get).toList())
                    : "다른 업무 행이 가리켜 지울 수 없습니다. 출시 전 취소를 쓰세요: " + String.join(", ", blocking), Map.of("references", blocking));
        List<String> paths = mapper.findMediaPaths(styleId);
        mapper.deleteSetComponentsOfStyle(styleId);
        stockRows.deleteUntouched(styleId);   // SKU 등록 때 생긴 수량 0 현재고 행 (구현 IM-620 A)
        mapper.deleteSkusOfStyle(styleId);
        mapper.deleteMediaOfStyle(styleId);
        mapper.deleteColorsOfStyle(styleId);
        mapper.deleteSaleDetail(styleId);
        mapper.deleteContent(styleId);
        LifecycleRows.Reserved r = new LifecycleRows.Reserved();
        r.retiredKeyTypeCd = "STYLE_NO";
        r.retiredKeyVal = (String) s.get("STYLE_NO");
        r.sourceTableNm = "PRD_STYLE";
        r.sourceRowId = styleId;
        r.retirementReasonCd = "PRE_APPROVAL_DELETE";
        r.sourceCreatedAt = (LocalDateTime) normTime(s.get("CREATED_AT"));
        mapper.insertReserved(r);   // 지우기 전에 같은 트랜잭션에서 옮긴다 (선행 4, PC-122 A)
        if (mapper.deleteStyle(styleId) != 1) throw conflict("스타일 상태가 바뀌었습니다. 다시 확인하세요.");
        if (!paths.isEmpty())
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    for (String p : paths)
                        try {
                            storage.delete(p);
                        } catch (RuntimeException e) {
                            log.warn("삭제한 스타일 {}의 미디어 파일을 지우지 못함: {} ({})", styleId, p, e.toString());
                        }
                }
            });
        return new Deleted(styleId, r.retiredKeyVal, paths.size());
    }

    // ================================================================ 도우미

    private DisplayPublisher.Locked lock(long styleId) {
        DisplayPublisher.Locked l = publisher.lock(styleId);
        if (l == null) throw notFound("스타일", styleId);
        return l;
    }

    private static Object normTime(Object v) {
        return v instanceof java.sql.Timestamp t ? t.toLocalDateTime() : v;
    }

    private static long id(Object v) {
        return ((Number) v).longValue();
    }

    private static String blank(String v) {
        return v == null || v.isBlank() ? null : v.trim();
    }

    private static void requireAdmin() {
        if (ActorContext.current().type() != ActorType.ADMIN)
            throw new BusinessException(ErrorCode.ADMIN_ACTOR_REQUIRED, "스타일 관리는 관리자만 할 수 있습니다.");
    }

    private static BusinessException invalid(String m) {
        return new BusinessException(ErrorCode.STYLE_INPUT_INVALID, m);
    }

    private static BusinessException conflict(String m) {
        return new BusinessException(ErrorCode.STYLE_STATE_CONFLICT, m);
    }

    private static BusinessException notFound(String what, long id) {
        return new BusinessException(ErrorCode.STYLE_NOT_FOUND, what + "이(가) 없습니다: " + id);
    }
}
