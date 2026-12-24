package com.shop.delivery.service;

import com.shop.common.code.CodeCache;
import com.shop.common.code.CodeRows;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 배송할 수 있는 지역인지 (차수 결정 1차-9 B, STB-47 A, 구현 IM-993). 새로 배송지를 정하는 자리에서만 부른다:
 * 금액 미리 보기, 주문 생성, 결제 시작, 관리자 배송지 변경, 비주문 출고. 이미 결제된 주문의 출고·취소·환불과 주소록은 부르지 않는다.
 * 막을 구간은 공통코드 REMOTE_AREA_POSTAL_CODE(V32)에 있다. 목록을 읽지 못하면 통과시키지 않는다.
 */
@Component
public class DeliveryAreas {

    private static final Logger log = LoggerFactory.getLogger(DeliveryAreas.class);
    static final String GROUP = "REMOTE_AREA_POSTAL_CODE";
    private static final Pattern POSTAL_CODE = Pattern.compile("[0-9]{5}");

    private final CodeCache codes;

    public DeliveryAreas(CodeCache codes) {
        this.codes = codes;
    }

    /** 배송할 수 없는 지역이면 DELIVERY_AREA_NOT_SUPPORTED(속성 remoteAreaCd), 확인할 수 없으면 DELIVERY_AREA_CHECK_UNAVAILABLE */
    public void requireDeliverable(String postalCode) {
        List<CodeRows.Value> ranges = codes.values(GROUP).values().stream().filter(v -> codes.selectable(GROUP, v.codeCd)).toList();
        if (ranges.isEmpty() || !ranges.stream().allMatch(DeliveryAreas::valid)) {
            log.error("배송 제한 지역 목록 {}이 비었거나 틀려 주문을 받지 않음. 쓸 수 있는 행 {}개", GROUP, ranges.size());
            throw new BusinessException(ErrorCode.DELIVERY_AREA_CHECK_UNAVAILABLE, "지금 배송 가능 지역을 확인할 수 없습니다. 잠시 뒤 다시 시도하세요.");
        }
        if (postalCode == null || !POSTAL_CODE.matcher(postalCode).matches()) throw new BusinessException(ErrorCode.INVALID_REQUEST, "우편번호는 숫자 5자리입니다.");
        for (CodeRows.Value v : ranges)
            if (v.attr2Val.compareTo(postalCode) <= 0 && postalCode.compareTo(v.attr3Val) <= 0)
                throw new BusinessException(ErrorCode.DELIVERY_AREA_NOT_SUPPORTED, "제주·도서산간 지역으로는 아직 배송하지 않습니다. 다른 배송지를 골라 주세요.", Map.of("remoteAreaCd", v.attr1Val));
    }

    private static boolean valid(CodeRows.Value v) {
        return v.attr1Val != null && v.attr2Val != null && v.attr3Val != null && POSTAL_CODE.matcher(v.attr2Val).matches() && POSTAL_CODE.matcher(v.attr3Val).matches()
                && v.attr2Val.compareTo(v.attr3Val) <= 0;
    }
}
