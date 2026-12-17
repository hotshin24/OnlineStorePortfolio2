package com.shop.inventory.service;

import com.shop.common.persistence.IdRow;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inventory.domain.NewStockRow;
import com.shop.inventory.mapper.StockMapper;
import com.shop.inventory.mapper.StockSetupMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

/**
 * 현재고 행의 생김새 (재고 2-2 A, 구현 IM-620 A·IM-621 A). SKU를 등록하는 트랜잭션에서 사용 중인 창고마다 수량 0인 행을 만들고,
 * 빠진 행은 기초 재고 입력·창고 이동 등록이 만든다. 기본값은 재고 등급 기준의 오늘 유효한 "등급 없음" 행에서 읽고, 그 행이 없으면 막는다.
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class StockRowService {

    private final StockSetupMapper mapper;
    private final StockMapper stocks;
    private final Clock clock;

    public StockRowService(StockSetupMapper mapper, StockMapper stocks, Clock clock) {
        this.stocks = stocks;
        this.mapper = mapper;
        this.clock = clock;
    }

    /** SKU 등록 트랜잭션에서: 사용 중인 창고마다 1행 */
    public void createForSku(long skuId) {
        insert(skuId, null);
    }

    /** 그 창고의 현재고 ID. 없으면 만든다. 창고가 없거나 중지됐거나 SKU가 없으면 null */
    public Long ensure(long skuId, long warehouseId) {
        Long id = stocks.findStockId(skuId, warehouseId);   // 있으면 잠그지 않는다 (잠금은 호출자가 현재고 ID 순으로, 4-12 A)
        if (id != null) return id;
        insert(skuId, warehouseId);
        return mapper.lockStockId(skuId, warehouseId);
    }

    /** 스타일 구성 유형을 바꾼 트랜잭션에서 (재고 IC-325 A) */
    public void syncComposition(long styleId) {
        mapper.syncComposition(styleId, new IdRow(styleId));
    }

    /** 승인 전 스타일 삭제 트랜잭션에서: 한 번도 쓰지 않은 행 (상품 쪽이 쓴 행이 없음을 먼저 확인) */
    public void deleteUntouched(long styleId) {
        mapper.deleteUntouchedOfStyle(styleId);
    }

    private void insert(long skuId, Long warehouseId) {
        NewStockRow r = new NewStockRow();
        r.skuId = skuId;
        r.warehouseId = warehouseId;
        r.now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        r.baseDt = r.now.toLocalDate();
        if (mapper.countNoneStandard(r.baseDt) != 1)
            throw new BusinessException(ErrorCode.STOCK_GRADE_STANDARD_MISSING, "오늘 유효한 '등급 없음' 재고 기준이 없어 현재고 행을 만들 수 없습니다.");
        mapper.insertRows(r);
    }
}
