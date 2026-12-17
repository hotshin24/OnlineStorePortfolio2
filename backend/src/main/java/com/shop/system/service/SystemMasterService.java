package com.shop.system.service;

import com.shop.common.actor.Actor;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.system.mapper.SystemMasterMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 영업일 달력·외부 업체 관리 (시스템 SY-20 A·SY-21 A, 관리자 시스템 화면 ③, 구현 IM-550 A).
 * <ul>
 *   <li>달력: 월 조회, 날짜 수정(세 구분·휴일 이름·휴일 구분). 오늘 이전 날짜는 이미 기한 계산에 쓰여 고치지 않는다(이미 저장한 기한도 그대로, 배송 DC-3 A).
 *       다음 해 행은 Flyway로 만든다 (SY-21 A).</li>
 *   <li>업체: 목록·상세·등록·수정·사용 중지·재개. 업체 코드는 바꾸지 않고 재사용하지 않는다 (SY-20 A, 선행 4).</li>
 *   <li>동시 수정: 행 버전 칸이 없어 화면에서 본 수정 일시 expectUpdatedAt(한 번도 고치지 않은 행은 null)이 잠근 행과 같을 때만 바꾼다. 다르면 409 MASTER_CHANGED (상품 마스터 IM-483 A와 같음).</li>
 *   <li>돌려주는 값은 바뀐 항목 이름이고, 작업 로그는 컨트롤러가 남긴다.</li>
 * </ul>
 */
@Service
public class SystemMasterService {

    public static final Set<String> HOLIDAY_TYPES = Set.of("WEEKEND", "PUBLIC_HOLIDAY", "SUBSTITUTE_HOLIDAY", "TEMPORARY_HOLIDAY", "COMPANY_HOLIDAY", "CARRIER_HOLIDAY");
    public static final Set<String> VENDOR_TYPES = Set.of("PG", "EASY_PAY", "IDENTITY_VERIFICATION", "COURIER", "NOTIFICATION", "AD_PLATFORM",
            "TAX_DOCUMENT_AGENCY", "CAPTCHA", "OTHER", "REPAIR_SHOP", "CONSULTATION_SOLUTION", "CALL_SYSTEM", "FILE_SCAN", "NON_SALE_ITEM_SUPPLIER",
            "PRODUCTION_SUPPLIER", "FORWARDER", "CUSTOMS_BROKER", "INSPECTION_AGENCY");
    private static final Pattern VENDOR_CD = Pattern.compile("^[A-Z][A-Z0-9_]{1,29}$");
    private static final Pattern BRN = Pattern.compile("^\\d{3}-\\d{2}-\\d{5}$");
    private static final List<String> CAL_FIELDS = List.of("businessDayYn", "shippingWorkYn", "carrierPickupYn", "holidayNm", "holidayTypeCd");
    private static final List<String> VENDOR_FIELDS = List.of("vendorTypeCd", "vendorNm", "businessRegistrationNo", "contractStartDt", "contractEndDt",
            "responsibleAdminUserId", "customerServicePhoneNo", "memoCn");

    private final SystemMasterMapper mapper;
    private final Clock clock;

    public SystemMasterService(SystemMasterMapper mapper, Clock clock) {
        this.mapper = mapper;
        this.clock = clock;
    }

    // ================================================================ 영업일 달력

    public List<Map<String, Object>> calendar(String month) {
        YearMonth ym;
        try {
            ym = YearMonth.parse(month);
        } catch (DateTimeParseException | NullPointerException e) {
            throw new BusinessException(ErrorCode.CALENDAR_INPUT_INVALID, "조회 월은 YYYY-MM입니다.");
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map<String, Object> r : mapper.findCalendar(ym.atDay(1), ym.atEndOfMonth())) rows.add(norm(r));
        return rows;
    }

    /** 날짜 하나를 고친다. 바뀐 항목 이름을 돌려준다 (없으면 빈 목록) */
    @Transactional
    public List<String> updateCalendarDay(long adminUserId, LocalDate dt, Map<String, Object> body) {
        if (!dt.isAfter(LocalDate.now(clock)))
            throw new BusinessException(ErrorCode.CALENDAR_PAST_DATE, "오늘과 지난 날짜는 이미 기한 계산에 쓰여 고칠 수 없습니다.");
        Map<String, Object> cur = mapper.lockCalendarDay(dt);
        if (cur == null) throw new BusinessException(ErrorCode.CALENDAR_DATE_NOT_FOUND, "달력에 없는 날짜입니다. 다음 해 행은 Flyway로 만듭니다.");
        cur = norm(cur);
        expect(cur, body);
        Map<String, Object> next = new LinkedHashMap<>();
        for (String k : CAL_FIELDS) next.put(k, body.containsKey(k) ? blank(body.get(k)) : cur.get(k));
        for (String k : List.of("businessDayYn", "shippingWorkYn", "carrierPickupYn"))
            if (!"Y".equals(next.get(k)) && !"N".equals(next.get(k))) throw calInvalid(k + "는 Y 또는 N입니다.");
        boolean allOpen = "Y".equals(next.get("businessDayYn")) && "Y".equals(next.get("shippingWorkYn")) && "Y".equals(next.get("carrierPickupYn"));
        if (allOpen) {
            next.put("holidayNm", null);   // 세 구분이 모두 Y인 날은 이름·구분이 없다 (SY-21 A)
            next.put("holidayTypeCd", null);
        } else {
            Object tp = next.get("holidayTypeCd");
            if (tp == null || !HOLIDAY_TYPES.contains(tp.toString())) throw calInvalid("하나라도 N이면 휴일 구분(" + HOLIDAY_TYPES + ")이 필요합니다.");
            Object nm = next.get("holidayNm");
            if (nm == null || nm.toString().length() > 30) throw calInvalid("하나라도 N이면 휴일 이름(30자 이내)이 필요합니다.");
        }
        List<String> changed = changed(cur, next, CAL_FIELDS);
        if (changed.isEmpty()) return changed;
        Actor a = Actor.admin(adminUserId);
        mapper.updateCalendarDay(dt, next, a.type().name(), a.id(), now());
        return changed;
    }

    // ================================================================ 외부 업체

    /** 담당 관리자 후보: 사용 중 관리자 (관리자 13, 구현 IM-702 A) */
    public List<Map<String, Object>> activeAdmins() {
        return mapper.findActiveAdmins();
    }

    public List<Map<String, Object>> vendors(String typeCd, String useYn) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map<String, Object> r : mapper.findVendors(blankStr(typeCd), blankStr(useYn))) rows.add(norm(r));
        return rows;
    }

    public Map<String, Object> vendor(long id) {
        Map<String, Object> r = mapper.findVendor(id);
        if (r == null) throw new BusinessException(ErrorCode.VENDOR_NOT_FOUND, "없는 외부 업체입니다.");
        return norm(r);
    }

    @Transactional
    public long createVendor(long adminUserId, Map<String, Object> body) {
        Object cd = body.get("vendorCd");
        if (cd == null || !VENDOR_CD.matcher(cd.toString()).matches()) throw vendorInvalid("업체 코드는 영문 대문자로 시작하는 대문자·숫자·_ 2~30자입니다.");
        if (mapper.existsVendorCode(cd.toString()))
            throw new BusinessException(ErrorCode.VENDOR_CODE_DUPLICATE, "이미 있거나 예전에 쓴 업체 코드입니다 (재사용 금지).");
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("vendorCd", cd.toString());
        for (String k : VENDOR_FIELDS) r.put(k, blank(body.get(k)));
        checkVendor(r);
        Actor a = Actor.admin(adminUserId);
        mapper.insertVendor(r, a.type().name(), a.id(), now());
        return ((Number) r.get("externalVendorId")).longValue();
    }

    /** 정보 수정 (코드·사용 여부 제외). 바뀐 항목 이름을 돌려준다 */
    @Transactional
    public List<String> updateVendor(long adminUserId, long id, Map<String, Object> body) {
        if (body.containsKey("vendorCd")) throw vendorInvalid("업체 코드는 바꿀 수 없습니다 (SY-20 A).");
        Map<String, Object> cur = lockVendor(id);
        expect(cur, body);
        Map<String, Object> next = new LinkedHashMap<>(cur);
        for (String k : VENDOR_FIELDS) if (body.containsKey(k)) next.put(k, blank(body.get(k)));
        checkVendor(next);
        return save(adminUserId, id, cur, next, VENDOR_FIELDS);
    }

    /** 사용 중지(새 연동에 쓰지 않음, 저장된 행은 그대로 가리킴). 사유 필수 (SY-20 A) */
    @Transactional
    public List<String> stopVendor(long adminUserId, long id, Map<String, Object> body) {
        Object reason = blank(body.get("useStopReasonDesc"));
        if (reason == null || reason.toString().length() > 200) throw vendorInvalid("사용 중지 사유(200자 이내)가 필요합니다.");
        Map<String, Object> cur = lockVendor(id);
        expect(cur, body);
        if ("N".equals(cur.get("useYn"))) throw new BusinessException(ErrorCode.MASTER_CHANGED, "이미 사용 중지된 업체입니다.");
        Map<String, Object> next = new LinkedHashMap<>(cur);
        next.put("useYn", "N");
        next.put("useStopReasonDesc", reason.toString());
        return save(adminUserId, id, cur, next, List.of("useYn", "useStopReasonDesc"));
    }

    @Transactional
    public List<String> resumeVendor(long adminUserId, long id, Map<String, Object> body) {
        Map<String, Object> cur = lockVendor(id);
        expect(cur, body);
        if ("Y".equals(cur.get("useYn"))) throw new BusinessException(ErrorCode.MASTER_CHANGED, "이미 사용 중인 업체입니다.");
        Map<String, Object> next = new LinkedHashMap<>(cur);
        next.put("useYn", "Y");
        next.put("useStopReasonDesc", null);
        return save(adminUserId, id, cur, next, List.of("useYn", "useStopReasonDesc"));
    }

    private Map<String, Object> lockVendor(long id) {
        Map<String, Object> r = mapper.lockVendor(id);
        if (r == null) throw new BusinessException(ErrorCode.VENDOR_NOT_FOUND, "없는 외부 업체입니다.");
        return norm(r);
    }

    private List<String> save(long adminUserId, long id, Map<String, Object> cur, Map<String, Object> next, List<String> fields) {
        List<String> changed = changed(cur, next, fields);
        if (changed.isEmpty()) return changed;
        Actor a = Actor.admin(adminUserId);
        mapper.updateVendor(id, next, a.type().name(), a.id(), now());
        return changed;
    }

    private void checkVendor(Map<String, Object> r) {
        Object tp = r.get("vendorTypeCd");
        if (tp == null || !VENDOR_TYPES.contains(tp.toString())) throw vendorInvalid("업체 유형이 값 목록에 없습니다.");
        Object nm = r.get("vendorNm");
        if (nm == null || nm.toString().length() > 50) throw vendorInvalid("업체 이름(50자 이내)이 필요합니다.");
        Object brn = r.get("businessRegistrationNo");
        if (brn != null && !BRN.matcher(brn.toString()).matches()) throw vendorInvalid("사업자등록번호는 000-00-00000입니다.");
        Object tel = r.get("customerServicePhoneNo");
        if (tel != null && tel.toString().length() > 20) throw vendorInvalid("고객센터 전화번호는 20자 이내입니다.");
        Object memo = r.get("memoCn");
        if (memo != null && memo.toString().length() > 1000) throw vendorInvalid("메모는 1,000자 이내입니다.");
        LocalDate s = date(r, "contractStartDt"), e = date(r, "contractEndDt");
        r.put("contractStartDt", s);
        r.put("contractEndDt", e);
        if (s != null && e != null && s.isAfter(e)) throw vendorInvalid("계약 시작 일자가 종료 일자보다 늦습니다.");
        Object adm = r.get("responsibleAdminUserId");
        if (adm != null) {
            try {
                r.put("responsibleAdminUserId", Long.parseLong(adm.toString()));
            } catch (NumberFormatException ex) {
                throw vendorInvalid("담당 관리자 ID는 숫자입니다.");
            }
        }
    }

    // ================================================================ 공통

    /** 화면에서 본 수정 일시와 같아야 한다 (상품 마스터 IM-483 A와 같은 규칙) */
    private static void expect(Map<String, Object> cur, Map<String, Object> body) {
        if (!body.containsKey("expectUpdatedAt"))
            throw new BusinessException(ErrorCode.MASTER_CHANGED, "화면에서 본 수정 일시(expectUpdatedAt, 고친 적 없으면 null)가 필요합니다.");
        Object e = body.get("expectUpdatedAt");
        LocalDateTime expected;
        try {
            expected = e == null ? null : LocalDateTime.parse(e.toString());
        } catch (DateTimeParseException ex) {
            throw new BusinessException(ErrorCode.MASTER_CHANGED, "수정 일시 형식이 잘못되었습니다.");
        }
        if (!Objects.equals(cur.get("updatedAt"), expected))
            throw new BusinessException(ErrorCode.MASTER_CHANGED, "다른 관리자가 먼저 바꿨습니다. 다시 불러오세요.");
    }

    private static List<String> changed(Map<String, Object> cur, Map<String, Object> next, List<String> fields) {
        List<String> out = new ArrayList<>();
        for (String k : fields) if (!Objects.equals(str(cur.get(k)), str(next.get(k)))) out.add(k);
        return out;
    }

    /** DATE는 LocalDate, DATETIME은 마이크로초까지 LocalDateTime으로 맞춘다 (JSON 응답·비교용) */
    static Map<String, Object> norm(Map<String, Object> r) {
        Map<String, Object> o = new LinkedHashMap<>();
        r.forEach((k, v) -> {
            if (v instanceof java.sql.Date d) v = d.toLocalDate();
            else if (v instanceof java.sql.Timestamp t) v = t.toLocalDateTime();
            if (v instanceof LocalDateTime t) v = t.truncatedTo(ChronoUnit.MICROS);
            o.put(k, v);
        });
        return o;
    }

    private static LocalDate date(Map<String, Object> r, String k) {
        Object v = r.get(k);
        if (v == null || v instanceof LocalDate) return (LocalDate) v;
        try {
            return LocalDate.parse(v.toString());
        } catch (DateTimeParseException e) {
            throw vendorInvalid(k + "는 YYYY-MM-DD입니다.");
        }
    }

    private static Object blank(Object v) {
        return v == null || v.toString().isBlank() ? null : (v instanceof String s ? s.trim() : v);
    }

    private static String blankStr(String v) {
        return v == null || v.isBlank() ? null : v;
    }

    private static String str(Object v) {
        return v == null ? null : v.toString();
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    private static BusinessException calInvalid(String m) {
        return new BusinessException(ErrorCode.CALENDAR_INPUT_INVALID, m);
    }

    private static BusinessException vendorInvalid(String m) {
        return new BusinessException(ErrorCode.VENDOR_INPUT_INVALID, m);
    }
}
