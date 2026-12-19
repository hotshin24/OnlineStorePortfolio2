package com.shop.product.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.product.domain.OrderableSku;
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
     * 결제 시작 때 다시 확인 (구현 IM-268 A): 주문 뒤 판매 중지·단종·출시 전 취소된 SKU가 있으면 PRODUCT_NOT_ORDERABLE.
     * 진행 중 주문·확보는 그대로 두고 결제만 막으며, 막힌 주문은 결제 기한이 지나면 만료 배치가 확보를 푼다.
     */
    public void requireStillSellable(Collection<Long> skuIds) {
        if (skuIds.isEmpty()) return;
        List<Long> blocked = mapper.findBlockedSkus(skuIds);
        if (!blocked.isEmpty())
            throw new BusinessException(ErrorCode.PRODUCT_NOT_ORDERABLE, "판매가 중지된 상품이 있어 결제할 수 없습니다. SKU " + blocked, Map.of("skuIds", blocked));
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
