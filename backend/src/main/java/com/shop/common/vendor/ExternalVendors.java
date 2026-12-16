package com.shop.common.vendor;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 외부 업체 코드 → 업체 행 (SYS_EXTERNAL_VENDOR, 시스템 SY-20 A, 구현 IM-549 A).
 * 설정값은 바뀌지 않는 업체 코드로 두고(예: shop.delivery.carrier-vendor-cd), 쓸 때마다 코드로 행을 찾는다.
 * 사용 중지(USE_YN = N)·삭제된 업체는 새 연동에 쓰지 않는다 (SY-20 A). 앱이 뜰 때 설정한 코드가 모두 쓸 수 있는지 확인하고, 아니면 기동을 멈춘다.
 */
@Component
public class ExternalVendors {

    /** 업체 코드를 담는 설정 키 (IM-549 A) */
    public static final List<String> CODE_KEYS = List.of("shop.delivery.carrier-vendor-cd", "shop.notification.message-vendor-cd",
            "shop.notification.email-vendor-cd", "shop.member.identity-vendor-cd");

    private final VendorMapper mapper;
    private final Environment env;

    public ExternalVendors(VendorMapper mapper, Environment env) {
        this.mapper = mapper;
        this.env = env;
    }

    /** 쓸 수 있는 업체의 ID. 없거나 사용 중지면 503 VENDOR_NOT_AVAILABLE */
    public long id(String vendorCd) {
        Map<String, Object> v = mapper.findByCode(vendorCd);
        if (v == null || v.get("deletedAt") != null || !"Y".equals(v.get("useYn")))
            throw new BusinessException(ErrorCode.VENDOR_NOT_AVAILABLE, "쓸 수 있는 외부 업체가 아닙니다: " + vendorCd);
        return ((Number) v.get("externalVendorId")).longValue();
    }

    @EventListener(ApplicationReadyEvent.class)
    public void checkConfigured() {
        for (String key : CODE_KEYS) {
            String cd = env.getProperty(key);
            if (cd == null || cd.isBlank()) throw new IllegalStateException("외부 업체 코드 설정이 없습니다: " + key);
            try {
                id(cd);
            } catch (BusinessException e) {
                throw new IllegalStateException(key + " = " + cd + ": " + e.getMessage(), e);
            }
        }
    }
}
