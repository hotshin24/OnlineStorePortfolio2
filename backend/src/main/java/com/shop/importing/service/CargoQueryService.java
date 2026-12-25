package com.shop.importing.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.CamelRows;
import com.shop.common.web.ErrorCode;
import com.shop.importing.mapper.CargoShipmentMapper;
import com.shop.importing.mapper.CargoShipmentMapper.Filter;
import com.shop.sourcing.service.SourcingQueryService.Page;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** 선적과 부대비 조회. 담당 브랜드의 상품이 하나라도 실린 선적을 보인다 */
@Service
public class CargoQueryService {

    private final CargoShipmentMapper mapper;

    public CargoQueryService(CargoShipmentMapper mapper) {
        this.mapper = mapper;
    }

    public Page shipments(Filter f, int page, int size) {
        if (page < 1 || size < 1 || size > 200) throw CargoShipmentService.invalid("쪽 번호는 1부터, 한 쪽은 200개까지입니다.");
        if (f.stage() != null && !Set.of("SHIPPED", "ARRIVED", "DECLARED", "CLEARED").contains(f.stage())) throw CargoShipmentService.invalid("단계 값이 아닙니다: " + f.stage());
        if (f.brands() != null && f.brands().isEmpty()) return new Page(page, size, 0, List.of());
        return new Page(page, size, mapper.countShipments(f), CamelRows.all(mapper.findShipments(f, size, (long) (page - 1) * size)));
    }

    /** 상품 줄의 dutyDifferenceAmt는 세율로 계산한 관세 − 실제 관세. 0이 아니면 화면에 보인다 (WC-409 A) */
    public Map<String, Object> shipment(long id) {
        Map<String, Object> row = mapper.findShipment(id);
        if (row == null) throw new BusinessException(ErrorCode.CARGO_SHIPMENT_NOT_FOUND, "선적이 없습니다.");
        Map<String, Object> d = CamelRows.one(row);
        d.put("items", CamelRows.all(mapper.findShipmentItems(id)));
        d.put("charges", CamelRows.all(mapper.findCharges(id, null)));
        return d;
    }

    public List<Map<String, Object>> chargesOfOrder(String orderNo) { return CamelRows.all(mapper.findCharges(null, orderNo)); }

    public Page charges(CargoShipmentMapper.ChargeFilter f, int page, int size) {
        if (page < 1 || size < 1 || size > 200) throw CargoShipmentService.invalid("쪽 번호는 1부터, 한 쪽은 200개까지입니다.");
        if (f.typeCd() != null && !LandedCostChargeService.TYPES.contains(f.typeCd())) throw CargoShipmentService.invalid("비용 종류가 아닙니다: " + f.typeCd());
        if (f.statusCd() != null && !Set.of("RECEIVED", "ALLOCATED", "CANCELED").contains(f.statusCd())) throw CargoShipmentService.invalid("청구 상태가 아닙니다: " + f.statusCd());
        if (f.brands() != null && f.brands().isEmpty()) return new Page(page, size, 0, List.of());
        return new Page(page, size, mapper.countCharges(f), CamelRows.all(mapper.searchCharges(f, size, (long) (page - 1) * size)));
    }

    /** 등록 창의 고를 값: 아직 다 싣지 않은 예정 */
    public List<Map<String, Object>> shippable(List<Long> brands, String orderNo) {
        return brands != null && brands.isEmpty() ? List.of() : CamelRows.all(mapper.findShippable(brands, orderNo));
    }

    public List<Map<String, Object>> vendors() { return CamelRows.all(mapper.findVendors()); }

    public List<Long> brandsOfShipment(long id) { return mapper.findShipmentBrands(id); }

    /** 발주의 브랜드. 없는 발주면 빈 목록이고, 등록과 조회가 스스로 거절하거나 빈 값을 준다 */
    public List<Long> brandsOfOrder(String orderNo) { return brand(mapper.findOrderRef(orderNo, null)); }

    public List<Long> brandsOfOrderId(long orderId) { return brand(mapper.findOrderRef(null, orderId)); }

    private static List<Long> brand(Map<String, Object> ref) { return ref == null ? List.of() : List.of(((Number) ref.get("BRAND_ID")).longValue()); }

    public List<Long> brandsOfPlans(List<Long> planIds) {
        return planIds.isEmpty() ? List.of() : mapper.findPlans(planIds).stream().map(p -> ((Number) p.get("BRAND_ID")).longValue()).distinct().toList();
    }
}
