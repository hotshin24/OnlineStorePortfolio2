package com.shop.delivery.service;

import com.shop.common.code.CodeCache;
import com.shop.common.code.CodeRows;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 배송할 수 있는 지역인지 (차수 결정 1차-9 B, STB-47 A, 구현 IM-993). 새로 배송지를 정하는 자리에서만 부른다:
 * 금액 미리 보기, 주문 생성, 결제 시작, 관리자 배송지 변경, 비주문 출고. 이미 결제된 주문의 출고·취소·환불과 주소록은 부르지 않는다.
 * 우편번호만 보면 우편번호를 바꿔 적은 요청이 지나가므로 도로명·지번 주소의 앞부분과 법정동 코드도 본다. "제주로" 같은 길 이름을 막지 않게 시도 이름(줄임말이면 시군구까지)으로 시작할 때만 거절한다.
 * 막을 구간은 공통코드 REMOTE_AREA_POSTAL_CODE(V32, V41)에 있다. 도서산간 구분(ATTR1)이 비어 있는 행은 배송 가능 여부와 배송비를 아직 확인하지 못한 지역이라 안내만 다르게 하고 똑같이 막는다 (대기-57 A). 목록을 읽지 못하면 통과시키지 않는다.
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

    /** 금액 미리 보기처럼 우편번호만 알 때 */
    public void requireDeliverable(String postalCode) {
        requireDeliverable(postalCode, null, null, null);
    }

    /** 배송할 수 없는 지역이면 DELIVERY_AREA_NOT_SUPPORTED(속성 remoteAreaCd), 확인 중인 지역이면 DELIVERY_AREA_UNVERIFIED, 목록을 읽을 수 없으면 DELIVERY_AREA_CHECK_UNAVAILABLE */
    public void requireDeliverable(String postalCode, String roadAddr, String lotNumberAddr, String legalDongCd) {
        List<CodeRows.Value> ranges = codes.values(GROUP).values().stream().filter(v -> codes.selectable(GROUP, v.codeCd)).toList();
        if (ranges.isEmpty() || !ranges.stream().allMatch(DeliveryAreas::valid)) {
            log.error("배송 제한 지역 목록 {}이 비었거나 틀려 주문을 받지 않음. 쓸 수 있는 행 {}개", GROUP, ranges.size());
            throw new BusinessException(ErrorCode.DELIVERY_AREA_CHECK_UNAVAILABLE, "지금 배송 가능 지역을 확인할 수 없습니다. 잠시 뒤 다시 시도하세요.");
        }
        if (postalCode == null || !POSTAL_CODE.matcher(postalCode).matches()) throw new BusinessException(ErrorCode.INVALID_REQUEST, "우편번호는 숫자 5자리입니다.");
        for (CodeRows.Value v : ranges)
            if ((v.attr2Val.compareTo(postalCode) <= 0 && postalCode.compareTo(v.attr3Val) <= 0) || starts(roadAddr, v.attr4Val) || starts(lotNumberAddr, v.attr4Val)
                    || (legalDongCd != null && legalDongCd.startsWith(v.attr5Val))) {
                if (v.attr1Val == null) throw new BusinessException(ErrorCode.DELIVERY_AREA_UNVERIFIED, "배송 가능 여부와 배송비를 확인하고 있는 지역입니다. 다른 배송지를 골라 주세요.");
                throw new BusinessException(ErrorCode.DELIVERY_AREA_NOT_SUPPORTED, "제주·도서산간 지역으로는 아직 배송하지 않습니다. 다른 배송지를 골라 주세요.", Map.of("remoteAreaCd", v.attr1Val));
            }
    }

    /** 주소가 이 지역 이름(쉼표로 나눈 여러 표기) 중 하나로 시작하는지. 띄어쓰기는 무시한다 */
    private static boolean starts(String addr, String areas) {
        if (addr == null) return false;
        String a = addr.replaceAll("\\s+", "");
        return Arrays.stream(areas.split(",")).map(x -> x.replaceAll("\\s+", "")).anyMatch(x -> !x.isEmpty() && a.startsWith(x));
    }

    private static boolean valid(CodeRows.Value v) {
        return v.attr2Val != null && v.attr3Val != null && v.attr4Val != null && !v.attr4Val.isBlank() && v.attr5Val != null && !v.attr5Val.isBlank() && POSTAL_CODE.matcher(v.attr2Val).matches() && POSTAL_CODE.matcher(v.attr3Val).matches()
                && v.attr2Val.compareTo(v.attr3Val) <= 0;
    }
}
