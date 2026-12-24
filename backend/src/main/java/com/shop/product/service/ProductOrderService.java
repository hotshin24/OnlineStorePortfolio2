package com.shop.product.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.product.domain.OrderableSku;
import com.shop.product.domain.OrderedLine;
import com.shop.product.domain.PayCheckSku;
import com.shop.product.mapper.ProductMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 주문 생성 전 상품 판매 조건 확인 (주문 OC-327 A·OC-333 A의 상품 쪽). 주문 모듈이 자기 트랜잭션 안에서 부른다.
 * 스타일·판매 상세는 잠그지 않고 일반 읽기로 읽는다 (OC-329 A). 구매 한도·구매 대상 판정은 회원 수량이 필요해 주문 모듈이 한다.
 */
@Service
@Transactional(propagation = Propagation.MANDATORY, readOnly = true)
public class ProductOrderService {

    private final ProductMapper mapper;

    public ProductOrderService(ProductMapper mapper) {
        this.mapper = mapper;
    }

    /**
     * SKU마다 판매 조건을 확인하고 스냅샷 원천을 돌려준다(요청 순서 그대로). 하나라도 못 맞추면 예외:
     * 보이지 않음·판매 중 아님·가격 행 없음·판매가 &gt; 정가·고시 버전 없음은 PRODUCT_NOT_ORDERABLE, 예약 판매 컬러는 PREORDER_NOT_SUPPORTED (IM-46 A).
     */
    public List<OrderableSku> requireOrderable(SalesChannel channel, Collection<Long> skuIds, LocalDateTime now) {
        Map<Long, OrderableSku> byId = mapper.findOrderableSkus(now, channel.name(), skuIds).stream()
                .collect(Collectors.toMap(k -> k.skuId, Function.identity()));
        Map<Long, OrderableSku> out = new LinkedHashMap<>();
        for (Long id : skuIds) {
            OrderableSku k = byId.get(id);
            if (k == null) throw notOrderable(id, "판매하지 않는 상품입니다.");
            if ("Y".equals(k.preorderYn))
                throw new BusinessException(ErrorCode.PREORDER_NOT_SUPPORTED, "예약 판매 상품은 아직 주문할 수 없습니다. SKU " + id);
            // 판매 기간 = 스타일 ∩ 컬러 ∩ SKU (NULL이면 상위를 따름), 상위가 막히면 판매하지 않음 — 상품 상세 표시와 같은 판정
            LocalDateTime start = first(k.skuSaleStartAt, k.colorSaleStartAt, k.styleSaleStartAt);
            LocalDateTime end = first(k.skuSaleEndAt, k.colorSaleEndAt, k.styleSaleEndAt);
            k.saleState = ProductQueryService.state(now, ProductQueryService.worst(k.styleSaleStatusCd, k.colorSaleStatusCd, k.skuSaleStatusCd), start, end);
            if (!"ON_SALE".equals(k.saleState)) throw notOrderable(id, "판매 중인 상품이 아닙니다.");
            if (k.salePriceHistId == null || k.listPriceAmt == null) throw notOrderable(id, "가격이 정해지지 않은 상품입니다.");
            if (k.salePriceAmt.compareTo(k.listPriceAmt) > 0) throw notOrderable(id, "가격 정보가 맞지 않는 상품입니다.");
            if (k.itemNoticeHistId == null) throw notOrderable(id, "상품 정보 고시가 게시되지 않은 상품입니다.");
            out.put(id, k);
        }
        return List.copyOf(out.values());
    }

    /**
     * 결제 시작 때 다시 확인 (구현 IM-268 A, STB-69). 주문을 만든 뒤 결제할 때까지 바뀐 것을 잡는다.
     * <ul>
     *   <li>지금 기준: 공개된 적이 있는지, 판매 상태, 판매 기간, 컬러를 내리는 시각 (OC-327 A), 1회 구매 한도 (OC-333 A).</li>
     *   <li>주문 때 기준: 가격과 고시 사본이 원본과 같은지 (OC-303 A, OC-328 A). 그 뒤 값이 오르거나 내려도 주문한 금액으로 결제한다.</li>
     * </ul>
     * 진행 중 주문·확보는 그대로 두고 결제만 막으며, 막힌 주문은 결제 기한이 지나면 만료 배치가 확보를 푼다.
     * 채널 노출과 숨김(DISPLAY_YN)은 보지 않는다: 정책이 정한 조건이 아니고, 이미 주문한 고객은 다른 기기로도 결제할 수 있다.
     */
    public void requirePayable(Collection<OrderedLine> lines, LocalDateTime orderedAt, LocalDateTime now) {
        if (lines.isEmpty()) return;
        Map<Long, PayCheckSku> byId = mapper.findPayCheckSkus(lines.stream().map(l -> l.skuId).toList()).stream()
                .collect(Collectors.toMap(k -> k.skuId, Function.identity()));
        List<Long> blocked = lines.stream().filter(l -> !onSale(byId.get(l.skuId), now)).map(l -> l.skuId).toList();
        if (!blocked.isEmpty()) throw notPayable("지금은 판매하지 않는 상품이 있어 결제할 수 없습니다. SKU " + blocked, blocked);

        Map<Long, Integer> styleQty = new LinkedHashMap<>();
        for (OrderedLine l : lines) {
            PayCheckSku k = byId.get(l.skuId);
            if (k.skuPerOrderLimitQty != null && l.qty > k.skuPerOrderLimitQty) throw limit(k, k.skuPerOrderLimitQty);
            int q = styleQty.merge(k.styleId, l.qty, Integer::sum);
            if (k.perOrderLimitQty != null && q > k.perOrderLimitQty) throw limit(k, k.perOrderLimitQty);
        }
        List<Long> mismatched = lines.stream()
                .filter(l -> byId.get(l.skuId).styleId != l.styleId || mapper.countMatchingOrderLine(l, byId.get(l.skuId).styleColorId, orderedAt) != 1)
                .map(l -> l.skuId).toList();
        if (!mismatched.isEmpty()) throw notPayable("상품 정보가 주문과 맞지 않아 결제할 수 없습니다. SKU " + mismatched, mismatched);
    }

    private static boolean onSale(PayCheckSku k, LocalDateTime now) {
        if (k == null || "PRE_LAUNCH_CANCELED".equals(k.styleStageCd)) return false;
        if (k.styleFirstDisplayedAt == null || k.colorFirstDisplayedAt == null) return false;
        if (k.colorDisplayEndAt != null && !now.isBefore(k.colorDisplayEndAt)) return false;
        return "ON_SALE".equals(ProductQueryService.state(now, ProductQueryService.worst(k.styleSaleStatusCd, k.colorSaleStatusCd, k.skuSaleStatusCd),
                first(k.skuSaleStartAt, k.colorSaleStartAt, k.styleSaleStartAt), first(k.skuSaleEndAt, k.colorSaleEndAt, k.styleSaleEndAt)));
    }

    private static BusinessException notPayable(String message, List<Long> skuIds) {
        return new BusinessException(ErrorCode.PRODUCT_NOT_ORDERABLE, message, Map.of("skuIds", skuIds));
    }

    private static BusinessException limit(PayCheckSku k, int max) {
        return new BusinessException(ErrorCode.PURCHASE_LIMIT_EXCEEDED, "한 번에 " + max + "개까지 살 수 있습니다. " + k.styleNo);
    }

    /** 출고 요청 상품에 복사할 묶음 배송 가능 여부 (배송 DC-176 A). 판매 상세가 없는 SKU는 오류 (1:1 필수, PC-297 A) */
    public Map<Long, String> bundleDeliveryYn(Collection<Long> skuIds) {
        Map<Long, String> out = new LinkedHashMap<>();
        for (var b : mapper.findSkuBundles(skuIds)) out.put(b.skuId, b.bundleDeliveryYn);
        for (Long id : skuIds)
            if (!out.containsKey(id)) throw new IllegalStateException("SKU " + id + "의 스타일 판매 상세가 없습니다.");
        return out;
    }

    /**
     * 지금 1개 값(판매가 + 사이즈 추가 금액). 비주문 출고 상품의 신고 가액에 쓴다 (배송 DC-80 B, 구현 IM-836 A).
     * 판매 여부는 보지 않는다. 가격이 아직 없는 상품은 0, 없는 SKU는 결과에서 빠진다.
     */
    public Map<Long, Long> unitPrices(Collection<Long> skuIds) {
        Map<Long, Long> out = new LinkedHashMap<>();
        for (var r : mapper.findSkuUnitPrices(skuIds)) out.put(((Number) r.get("SKU_ID")).longValue(), ((Number) r.get("UNIT_PRICE_AMT")).longValue());
        return out;
    }

    private static BusinessException notOrderable(Long skuId, String message) {
        return new BusinessException(ErrorCode.PRODUCT_NOT_ORDERABLE, message + " SKU " + skuId);
    }

    @SafeVarargs
    private static <T> T first(T... v) {
        for (T x : v) if (x != null) return x;
        return null;
    }
}
