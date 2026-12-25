package com.shop.product.service;

import com.shop.common.actor.ActorContext;
import com.shop.common.actor.ActorType;
import com.shop.common.persistence.RowVersions;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.product.domain.DisplayAudit;
import com.shop.product.domain.DisplaySource;
import com.shop.product.mapper.ProductDisplayMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 컬러·SKU 노출 전환 (IM-169 A: 서비스만, 관리자 HTTP API는 상품 관리자 API 때).
 * N → Y 전환이 처음 공개 조건이면 공개 시작 배치와 같은 코어로 첫 버전을 쓴다. 스타일이 아직 공개 전이면 Y만 저장하고
 * 스타일 공개 배치가 그 컬러를 스타일과 같은 게시 시각으로 쓴다 (PC-305 A, PC-308 A). 이미 보인 뒤의 숨김·복구는 버전을 닫지 않는다.
 */
@Service
public class ProductDisplayService {

    private final ProductDisplayMapper mapper;
    private final DisplayPublisher publisher;

    public ProductDisplayService(ProductDisplayMapper mapper, DisplayPublisher publisher) {
        this.mapper = mapper;
        this.publisher = publisher;
    }

    public record Switched(boolean published, int histRows) {}

    @Transactional
    public Switched setColorDisplay(long styleColorId, boolean display, long rowVer) {
        requireAdmin();
        Long styleId = mapper.findStyleIdOfColor(styleColorId);
        if (styleId == null) throw new BusinessException(ErrorCode.PRODUCT_NOT_FOUND, "컬러가 없습니다: " + styleColorId);
        DisplayPublisher.Locked l = publisher.lock(styleId);
        String yn = display ? "Y" : "N";
        RowVersions.requireUpdated(mapper.setColorDisplayYn(styleColorId, yn, rowVer, new DisplayAudit()), "PRD_STYLE_COLOR", styleColorId);
        l.color(styleColorId).displayYn = yn;
        if (!display || l.style.firstDisplayedAt == null) return new Switched(false, 0);
        DisplayPublisher.Published p = publisher.publish(l);
        return new Switched(p.colorIds().contains(styleColorId), p.histRows());
    }

    @Transactional
    public Switched setSkuDisplay(long skuId, boolean display, long rowVer) {
        requireAdmin();
        Long styleId = mapper.findStyleIdOfSku(skuId);
        if (styleId == null) throw new BusinessException(ErrorCode.PRODUCT_NOT_FOUND, "SKU가 없습니다: " + skuId);
        DisplayPublisher.Locked l = publisher.lock(styleId);
        String yn = display ? "Y" : "N";
        RowVersions.requireUpdated(mapper.setSkuDisplayYn(skuId, yn, rowVer, new DisplayAudit()), "PRD_SKU", skuId);
        DisplaySource.Sku k = l.skus.stream().filter(x -> x.skuId == skuId).findFirst().orElseThrow();
        k.displayYn = yn;
        if (!display || l.color(k.styleColorId).firstDisplayedAt == null) return new Switched(false, 0);
        boolean started = publisher.startSkuSchedule(l, k);
        boolean size = publisher.sizeGuideChanged(l, k.styleColorId);
        return new Switched(started, (started ? 1 : 0) + (size ? 1 : 0));
    }

    private static void requireAdmin() {
        if (ActorContext.current().type() != ActorType.ADMIN)
            throw new BusinessException(ErrorCode.ADMIN_ACTOR_REQUIRED, "노출 전환은 관리자만 할 수 있습니다.");
    }
}
