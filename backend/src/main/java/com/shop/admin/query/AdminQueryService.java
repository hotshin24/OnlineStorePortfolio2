package com.shop.admin.query;

import com.shop.admin.query.AdminExcelExporter.Col;
import com.shop.common.code.PolicyKey;
import com.shop.common.code.PolicyValues;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.crypto.Hasher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.admin.service.AdminAuthorization;
import com.shop.delivery.domain.NonOrderRecipient;
import com.shop.member.service.Normalize;
import com.shop.order.service.OrderPiiArchiveService;
import com.shop.system.service.PiiArchive;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import com.shop.common.time.BusinessCalendar;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * 관리자 주문·회원·출고 조회 (구현 IM-313 A~IM-319 A).
 * <ul>
 *   <li>목록·상세는 늘 가린 값이다. 이름은 가운데, 휴대폰은 가운데 4자리, 이메일은 앞 2자 뒤, 생년월일은 월·일, 상세 주소는 숨김.
 *       휴대폰·이메일을 가리려면 앱이 복호화해 가린 값만 응답에 넣고 원문은 넣지 않는다(공통 결정 5번 마스킹은 앱, IM-316 A 반영 해석).
 *       목록은 복호화하지 않고 이름만 가린다.</li>
 *   <li>원문은 가림 해제(unmask*)로만 주고, 고른 항목 그룹만 복호화한다 (IM-316 A).</li>
 *   <li>검색은 번호·해시가 정확히 같은 것만, 이름 부분 검색은 없다. 휴대폰·이메일은 정규화 뒤 HMAC의 모든 키 버전 (IM-317 A).</li>
 *   <li>쪽 번호 page(1부터)·size(기본 50, 최대 100)와 총건수 (IM-318 A).</li>
 * </ul>
 */
@Service
@Transactional(readOnly = true)
public class AdminQueryService {

    public static final Set<String> ORDER_GROUPS = Set.of("RECIPIENT_CONTACT", "DELIVERY_ADDRESS", "ORDERER");
    public static final Set<String> MEMBER_GROUPS = Set.of("CONTACT", "IDENTITY");
    public static final Set<String> SHIPMENT_GROUPS = Set.of("RECIPIENT_CONTACT", "DELIVERY_ADDRESS");
    static final int RECENT_ORDERS = 10;
    static final int RECENT_GRADE_HISTS = 20;

    /** 목록 결과와 접속 기록에 남길 조건 원문(개인정보 원문은 넣지 않음) */
    public record Page(int page, int size, long totalCnt, List<Map<String, Object>> items, String condition) {}

    /** 상세·가림 해제 결과와 접속 기록 정보주체 */
    /** condition: 접속 기록의 조회 조건 원문. 주문·출고·결제 화면이 연 대상 주문번호 (주문 OC-382 A), 회원 화면은 정보주체로 충분해 NULL */
    public record Result(Map<String, Object> body, PiiAccessLogger.Subject subject, Long warehouseId, String condition) {
        public Result(Map<String, Object> body, PiiAccessLogger.Subject subject, Long warehouseId) {
            this(body, subject, warehouseId, null);
        }
    }

    /** 상세 조회는 "order={주문번호}", 가림 해제는 고른 항목 그룹까지. 주문이 없는 출고 요청(비주문·협찬)은 NULL (OC-382 A) */
    static String orderCondition(Object orderNo, Collection<String> groups) {
        if (orderNo == null) return null;
        return "order=" + orderNo + (groups == null ? "" : ", groups=" + String.join(",", new TreeSet<>(groups)));
    }

    public record Paging(Integer page, Integer size) {}

    public record OrderSearch(LocalDate from, LocalDate to, String status, String orderNo, String memberNo, String recipientPhone, String ordererPhone,
                              boolean holdOnly, Integer supplyDueDays, boolean guestOnly, String salesChannel, boolean resaleOnly,
                              LocalDate paidFrom, LocalDate paidTo, boolean excludeTest) {

        public OrderSearch(LocalDate from, LocalDate to, String status, String orderNo, String memberNo, String recipientPhone, String ordererPhone) {
            this(from, to, status, orderNo, memberNo, recipientPhone, ordererPhone, false, null, false, null, false, null, null, false);
        }

        public OrderSearch(LocalDate from, LocalDate to, String status, String orderNo, String memberNo, String recipientPhone, String ordererPhone,
                           boolean holdOnly, Integer supplyDueDays, boolean guestOnly, String salesChannel, boolean resaleOnly) {
            this(from, to, status, orderNo, memberNo, recipientPhone, ordererPhone, holdOnly, supplyDueDays, guestOnly, salesChannel, resaleOnly, null, null, false);
        }
    }

    /** name·grade·excludeTest는 관리자 12 (IM-678 A, 이름 부분 검색은 기간 조건을 그대로 받음) */
    public record MemberSearch(LocalDate from, LocalDate to, String status, String memberNo, String email, String phone, String name, String grade,
                               boolean excludeTest) {
    }

    public record ShipmentSearch(LocalDate from, LocalDate to, String status, Long warehouseId, String orderNo, String shipmentNo, String trackingNo,
                                 String reason, String serviceType, boolean holdOnly, boolean openOnly, boolean overdue, boolean dueSoon,
                                 boolean shortageOnly, boolean cancelStalled, boolean dispatchStalled, boolean cutoffMissed, String sort, boolean missingOpen) {
        /** 못 받은 수량이 남은 박스 조건(IM-982) 전 호출과 같은 조건 */
        public ShipmentSearch(LocalDate from, LocalDate to, String status, Long warehouseId, String orderNo, String shipmentNo, String trackingNo,
                              String reason, String serviceType, boolean holdOnly, boolean openOnly, boolean overdue, boolean dueSoon,
                              boolean shortageOnly, boolean cancelStalled, boolean dispatchStalled, boolean cutoffMissed, String sort) {
            this(from, to, status, warehouseId, orderNo, shipmentNo, trackingNo, reason, serviceType, holdOnly, openOnly, overdue, dueSoon,
                    shortageOnly, cancelStalled, dispatchStalled, cutoffMissed, sort, false);
        }

        /** 당일 출고 마감 조건(IM-964 B) 전 호출과 같은 조건 */
        public ShipmentSearch(LocalDate from, LocalDate to, String status, Long warehouseId, String orderNo, String shipmentNo, String trackingNo,
                              String reason, String serviceType, boolean holdOnly, boolean openOnly, boolean overdue, boolean dueSoon,
                              boolean shortageOnly, boolean cancelStalled, boolean dispatchStalled, String sort) {
            this(from, to, status, warehouseId, orderNo, shipmentNo, trackingNo, reason, serviceType, holdOnly, openOnly, overdue, dueSoon,
                    shortageOnly, cancelStalled, dispatchStalled, false, sort);
        }

        /** 관리자 04 전 호출과 같은 7개 조건 */
        public ShipmentSearch(LocalDate from, LocalDate to, String status, Long warehouseId, String orderNo, String shipmentNo, String trackingNo) {
            this(from, to, status, warehouseId, orderNo, shipmentNo, trackingNo, null, null, false, false, false, false, false, false, false, null);
        }
    }

    private static final String REQ = "DLV_SHIPMENT_REQUEST";
    static final AdminExcelExporter.Sheet SHIPMENT_SHEET = new AdminExcelExporter.Sheet("DLV_SHIPMENT", "shipment_request", List.of(
            new Col("SHIPMENT_REQUEST_ID", "출고 요청 번호"), new Col("SHIPMENT_REQUEST_REASON_CD", "요청 원인", REQ), new Col("SHIPMENT_REQUEST_STATUS_CD", "상태", REQ),
            new Col("WAREHOUSE_NM", "창고"), new Col("ORDER_NO", "주문번호"), new Col("DELIVERY_SERVICE_TYPE_CD", "배송 서비스", REQ),
            new Col("REQUESTED_AT", "요청 일시"), new Col("LEGAL_SHIP_DUE_DT", "법정 출고 기한"), new Col("SHIP_DUE_DT", "적용 출고 기한"),
            new Col("SHIPMENT_HOLD_REASON_CD", "보류 사유", REQ), new Col("REQUEST_QTY", "요청 수량"), new Col("SHIPPED_QTY", "출고 수량"),
            new Col("OUT_OF_STOCK_QTY", "결품 수량"), new Col("CANCELED_QTY", "취소 수량"), new Col("REMAINING_SHIP_QTY", "남은 수량"),
            new Col("TRACKING_NOS", "송장번호")));

    private final AdminExcelExporter exporter;
    private final com.shop.member.service.MemberGradeService grades;
    private final AdminQueryMapper mapper;
    private final AdminQueryProperties props;
    private final FieldCipher cipher;
    private final Hasher hasher;
    private final Clock clock;

    private final BusinessCalendar calendar;

    private final PolicyValues policies;
    private final com.shop.order.service.ResaleCheckService resale;

    private final PiiArchive archive;
    private final AdminAuthorization authz;
    private final com.shop.freebie.FreebieOrderQuery freebies;

    public AdminQueryService(AdminQueryMapper mapper, AdminQueryProperties props, FieldCipher cipher, Hasher hasher, Clock clock,
                             BusinessCalendar calendar, AdminExcelExporter exporter, com.shop.member.service.MemberGradeService grades,
                             PolicyValues policies, com.shop.order.service.ResaleCheckService resale, PiiArchive archive, AdminAuthorization authz,
                             com.shop.freebie.FreebieOrderQuery freebies) {
        this.freebies = freebies;
        this.archive = archive;
        this.authz = authz;
        this.resale = resale;
        this.policies = policies;
        this.grades = grades;
        this.exporter = exporter;
        this.calendar = calendar;
        this.mapper = mapper;
        this.props = props;
        this.cipher = cipher;
        this.hasher = hasher;
        this.clock = clock;
    }

    // ================================================================ 주문

    public Page orders(OrderSearch s, Paging p) {
        StringBuilder c = new StringBuilder("주문 목록");
        AdminQueryMapper.Filter f = orderFilter(s, c);
        int[] pg = paging(p, c);
        long total = mapper.countOrders(f);
        List<Map<String, Object>> rows = total == 0 ? List.of() : mapper.findOrders(f, (pg[0] - 1) * pg[1], pg[1]);
        rows.forEach(r -> {
            r.put("MEMBER_NM", maskName((String) r.get("MEMBER_NM")));
            r.put("RECIPIENT_NM", maskName((String) r.get("RECIPIENT_NM")));
        });
        return new Page(pg[0], pg[1], total, rows, c.toString());
    }

    /** 주문 목록 조건. 개인정보 다운로드도 같은 조건을 쓴다 (IM-690 A) */
    AdminQueryMapper.Filter orderFilter(OrderSearch s, StringBuilder c) {
        AdminQueryMapper.Filter f = new AdminQueryMapper.Filter();
        f.status = cond(c, "상태", blankToNull(s.status()));
        f.orderNo = cond(c, "주문번호", blankToNull(s.orderNo()));
        f.memberNo = cond(c, "회원번호", blankToNull(s.memberNo()));
        f.recipientPhoneHashes = phone(c, "수령인 휴대폰", s.recipientPhone());
        f.ordererPhoneHashes = phone(c, "주문자 휴대폰", s.ordererPhone());
        // 추가 조건 (구현 IM-555 A): 보류 중, 공급 기한 n영업일 이내(오늘부터 법정 영업일로 셈, 출고 전 상품), 비회원, 판매 채널
        if (s.holdOnly()) { f.holdOnly = true; c.append(", 보류 중"); }
        if (s.supplyDueDays() != null) {
            if (s.supplyDueDays() < 0 || s.supplyDueDays() > 30) throw new BusinessException(ErrorCode.INVALID_REQUEST, "공급 기한 일수는 0~30입니다.");
            f.supplyDueTo = calendar.plusBusinessDays(LocalDate.now(clock), s.supplyDueDays());
            c.append(", 공급 기한 ").append(s.supplyDueDays()).append("영업일 이내(").append(f.supplyDueTo).append("까지)");
        }
        if (s.resaleOnly()) { f.resaleOnly = true; c.append(", 재판매 의심 보류"); }   // 보류 중만 보려면 holdOnly와 함께 (IM-853)
        if (s.guestOnly()) { f.guestOnly = true; c.append(", 비회원"); }
        f.salesChannel = cond(c, "판매 채널", blankToNull(s.salesChannel()));
        if (s.excludeTest()) { f.excludeTest = true; c.append(", 테스트 계정 주문 제외"); }
        boolean exact = f.orderNo != null || f.memberNo != null || f.recipientPhoneHashes != null || f.ordererPhoneHashes != null;
        // 결제 완료 일자 기간 (구현 IM-937 B): 홈 "결제 완료 주문" 카드가 통계와 같은 기준(결제 완료 일시)으로 연다. 이 기간이 있으면 주문 일시 기본 기간은 두지 않는다
        if (s.paidFrom() != null || s.paidTo() != null) {
            period(f, c, "결제 완료 일시", s.paidFrom(), s.paidTo(), false, props.orderDefaultDays(), props.orderMaxDays());
            f.paidFrom = f.from;
            f.paidTo = f.to;
            f.from = null;
            f.to = null;
            exact = true;
        }
        period(f, c, "주문 일시", s.from(), s.to(), exact, props.orderDefaultDays(), props.orderMaxDays());
        return f;
    }

    public Result order(String orderNo) {
        Map<String, Object> o = mapper.findOrder(orderNo);
        if (o == null) throw new BusinessException(ErrorCode.ORDER_NOT_FOUND, "주문을 찾을 수 없습니다.");
        long orderId = ((Number) o.get("ORDER_ID")).longValue();
        o.put("MEMBER_NM", maskName((String) o.get("MEMBER_NM")));
        o.put("RECIPIENT_NM", maskName((String) o.get("RECIPIENT_NM")));
        o.put("RECIPIENT_MOBILE_PHONE_MASKED", maskPhone(decrypt(o.remove("RECIPIENT_MOBILE_PHONE_NUMBER_ENC"))));
        o.put("DETAIL_ADDRESS_MASKED", "(상세 주소 가림)");
        // 탈퇴 회원 주문은 원문이 분리 보관에 있다 (구현 IM-864 B): 화면은 보관 중 표시와 파기 예정일만
        PiiArchive.Row archived = archive.find(OrderPiiArchiveService.ORDER_TABLE, orderId);
        o.put("PII_ARCHIVED_YN", archived == null ? "N" : "Y");
        o.put("PII_ARCHIVE_END_DT", archived == null ? null : archived.piiRetentionEndDt);
        o.put("CONTRACT_RESEND_CNT", mapper.countSendRequests("ORD_CONTRACT_DOCUMENT:" + orderId + ":"));   // 다시 보내기 창이 처음 본 수 (STB-94)
        List<Map<String, Object>> shipments = mapper.findOrderShipments(orderId);
        shipments.forEach(AdminQueryService::maskShipment);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("order", o);
        body.put("freebie", freebies.ofOrder(orderId));
        body.put("items", mapper.findOrderItems(orderId));
        body.put("payments", mapper.findOrderPayments(orderId));
        body.put("refunds", mapper.findOrderRefunds(orderId));
        body.put("shipmentRequests", mapper.findOrderShipmentRequests(orderId));
        body.put("shipments", shipments);
        body.put("waybills", mapper.findOrderWaybills(orderId));
        body.put("itemStatusHists", mapper.findOrderItemHists(orderId));
        body.put("resale", resale.check(orderId));   // 재판매 의심 근거: 기준을 넘은 상품의 회원·배송지 합계와 함께 센 주문번호 (IM-853)
        return new Result(body, PiiAccessLogger.Subject.order(asLong(o.get("MEMBER_ID")), orderNo), null, orderCondition(orderNo, null));
    }

    /** 분리 보관된 주문은 최고 관리자만 풀 수 있다 (IM-864 B). 거부는 403 ADMIN_PERMISSION_DENIED, 실패 접속 기록은 컨트롤러가 남긴다 */
    public Result unmaskOrder(String orderNo, Collection<String> groups, long adminUserId) {
        Set<String> g = groups(groups, ORDER_GROUPS);
        Map<String, Object> o = mapper.findOrder(orderNo);
        if (o == null) throw new BusinessException(ErrorCode.ORDER_NOT_FOUND, "주문을 찾을 수 없습니다.");
        Map<String, Object> pii = mapper.findOrderPii(((Number) o.get("ORDER_ID")).longValue());
        Map<String, String> kept = archivedOrder(pii, adminUserId);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("orderNo", orderNo);
        if (g.contains("RECIPIENT_CONTACT")) body.put("recipientContact", kept == null ? contact(pii) : archivedContact(kept));
        if (g.contains("DELIVERY_ADDRESS")) body.put("deliveryAddress", kept == null ? address(pii, true) : archivedAddress(pii, kept));
        if (g.contains("ORDERER") && pii.get("MEMBER_ID") != null) {
            Map<String, Object> m = new LinkedHashMap<>();
            if (kept == null) {
                m.put("memberNm", pii.get("MEMBER_NM"));
                m.put("mobilePhone", decrypt(pii.get("MOBILE_PHONE_NUMBER_ENC")));
                m.put("email", decrypt(pii.get("EMAIL_ENC")));
            } else {
                long memberId = asLong(pii.get("MEMBER_ID"));
                Map<String, String> c = archive.payload(archive.find("MBR_MEMBER_DETAIL", memberId));
                m.put("memberNm", archive.payload(archive.find("MBR_MEMBER", memberId)).get("MEMBER_NM"));
                m.put("mobilePhone", c.get("MOBILE_PHONE_NUMBER"));
                m.put("email", c.get("EMAIL"));
            }
            body.put("orderer", m);
        }
        body.put("groups", new TreeSet<>(g));
        return new Result(body, PiiAccessLogger.Subject.order(asLong(pii.get("MEMBER_ID")), orderNo), null, orderCondition(orderNo, g));
    }

    // ================================================================ 회원

    public Page members(MemberSearch s, Paging p) {
        StringBuilder c = new StringBuilder("회원 목록");
        AdminQueryMapper.Filter f = memberFilter(s, c);
        int[] pg = paging(p, c);
        long total = mapper.countMembers(f);
        List<Map<String, Object>> rows = total == 0 ? List.of() : mapper.findMembers(f, (pg[0] - 1) * pg[1], pg[1]);
        rows.forEach(r -> {
            r.put("MEMBER_NM", maskName((String) r.get("MEMBER_NM")));
            r.put("EMAIL_MASKED", maskEmail(decrypt(r.remove("EMAIL_ENC"))));   // 관리자 12 (IM-678 A): 목록에도 가린 연락처
            r.put("MOBILE_PHONE_MASKED", maskPhone(decrypt(r.remove("MOBILE_PHONE_NUMBER_ENC"))));
        });
        return new Page(pg[0], pg[1], total, rows, c.toString());
    }

    /** 회원 목록 조건. 개인정보 다운로드도 같은 조건을 쓴다 (IM-690 A) */
    AdminQueryMapper.Filter memberFilter(MemberSearch s, StringBuilder c) {
        AdminQueryMapper.Filter f = new AdminQueryMapper.Filter();
        f.status = cond(c, "상태", blankToNull(s.status()));
        f.memberNo = cond(c, "회원번호", blankToNull(s.memberNo()));
        String email = blankToNull(s.email());
        if (email != null) {
            f.emailHashes = hasher.hmacAllVersions(Normalize.email(email));
            c.append(", 이메일(해시 검색)");
        }
        f.phoneHashes = phone(c, "휴대폰", s.phone());
        f.memberNamePart = blankToNull(s.name());   // 접속 기록 조건 문장에는 이름 값을 남기지 않음
        if (f.memberNamePart != null) c.append(", 이름(부분 검색)");
        if (f.memberNamePart != null && (f.memberNamePart.length() > 16 || f.memberNamePart.contains("%") || f.memberNamePart.contains("_")))
            throw new BusinessException(ErrorCode.ADMIN_QUERY_INVALID, "이름은 16자까지, % _ 없이 적어 주세요.");
        f.gradeCd = cond(c, "등급", blankToNull(s.grade()));
        f.excludeTest = s.excludeTest();
        if (f.excludeTest) c.append(", 테스트 계정 뺌");
        boolean exact = f.memberNo != null || f.emailHashes != null || f.phoneHashes != null;
        period(f, c, "가입 일시", s.from(), s.to(), exact, props.memberDefaultDays(), props.memberMaxDays());
        return f;
    }

    public Result member(String memberNo) {
        Map<String, Object> m = mapper.findMember(memberNo);
        if (m == null) throw new BusinessException(ErrorCode.MEMBER_NOT_FOUND, "회원을 찾을 수 없습니다.");
        long memberId = ((Number) m.get("MEMBER_ID")).longValue();
        m.put("MEMBER_NM", maskName((String) m.get("MEMBER_NM")));
        m.put("BIRTH_DT", maskBirth(m.get("BIRTH_DT")));
        m.put("EMAIL_MASKED", maskEmail(decrypt(m.remove("EMAIL_ENC"))));
        m.put("MOBILE_PHONE_MASKED", maskPhone(decrypt(m.remove("MOBILE_PHONE_NUMBER_ENC"))));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("member", m);
        m.put("BASE_GRADE_CD", grades.baseGradeCd(memberId, (String) m.get("MANUAL_GRADE_YN"), ((Number) m.get("GRADE_ID")).longValue()));   // 수동 지정 전 등급 (IM-671 A)
        body.put("gradeHists", mapper.findMemberGradeHists(memberId, RECENT_GRADE_HISTS));
        body.put("consents", mapper.findMemberConsents(memberId));
        body.put("activeDeviceCnt", mapper.countActiveDevices(memberId, LocalDateTime.now(clock)));
        body.put("recentOrders", mapper.findMemberRecentOrders(memberId, RECENT_ORDERS));
        return new Result(body, PiiAccessLogger.Subject.member(memberId), null);
    }

    public Result unmaskMember(String memberNo, Collection<String> groups) {
        Set<String> g = groups(groups, MEMBER_GROUPS);
        Map<String, Object> m = mapper.findMember(memberNo);
        if (m == null) throw new BusinessException(ErrorCode.MEMBER_NOT_FOUND, "회원을 찾을 수 없습니다.");
        long memberId = ((Number) m.get("MEMBER_ID")).longValue();
        Map<String, Object> pii = mapper.findMemberPii(memberId);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("memberNo", memberNo);
        if (g.contains("CONTACT")) {
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("email", decrypt(pii.get("EMAIL_ENC")));
            c.put("mobilePhone", decrypt(pii.get("MOBILE_PHONE_NUMBER_ENC")));
            body.put("contact", c);
        }
        if (g.contains("IDENTITY")) {
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("memberNm", pii.get("MEMBER_NM"));
            c.put("birthDt", pii.get("BIRTH_DT"));
            body.put("identity", c);
        }
        body.put("groups", new TreeSet<>(g));
        return new Result(body, PiiAccessLogger.Subject.member(memberId), null);
    }

    // ================================================================ 출고 (출고 요청 단위)

    /** warehouseScopes: 담당 창고(전체 담당이면 null). 빈 목록이면 결과도 비어 있다 */
    public Page shipments(ShipmentSearch s, Paging p, List<Long> warehouseScopes) {
        StringBuilder c = new StringBuilder("출고 목록");
        AdminQueryMapper.Filter f = shipmentFilter(s, warehouseScopes, c);
        int[] pg = paging(p, c);
        if (warehouseScopes != null && warehouseScopes.isEmpty()) return new Page(pg[0], pg[1], 0, List.of(), c.toString());
        long total = mapper.countShipments(f);
        List<Map<String, Object>> rows = total == 0 ? List.of() : mapper.findShipments(f, (pg[0] - 1) * pg[1], pg[1]);
        rows.forEach(r -> r.put("RECIPIENT_NM", maskName((String) r.get("RECIPIENT_NM"))));
        return new Page(pg[0], pg[1], total, rows, c.toString());
    }

    /** 출고 정체 건수 (관리자 24 IM-811 B 홈 카드): 목록의 두 정체 조건과 같은 조회로 셈. 건수만이라 개인정보·접속 기록 없음 */
    public record StallCounts(long cancelStalledCnt, long dispatchStalledCnt, long cancelStalledHours, long dispatchStalledHours,
                              long cutoffMissedCnt, ShipCutoff cutoff, long dueSoonHours, long missingOpenCnt) {}

    /**
     * 당일 출고 마감 (구현 IM-964 B). time = 정책값 SHIP_CUTOFF_TIME, shipmentWorkDay = 오늘이 출고 작업일인가, passed = 오늘 마감이 지났는가(작업일일 때만).
     * 오늘 출고 대상은 [바로 앞 출고 작업일 마감, 오늘 마감) 사이에 결제된 주문이다. 마감 뒤 결제분은 다음 출고 작업일 대상 (DC-49 A)
     */
    public record ShipCutoff(@com.fasterxml.jackson.annotation.JsonFormat(pattern = "HH:mm") java.time.LocalTime time, boolean shipmentWorkDay, boolean passed) {}

    public ShipCutoff shipCutoff() {
        return shipCutoff(LocalDateTime.now(clock));
    }

    private ShipCutoff shipCutoff(LocalDateTime now) {
        java.time.LocalTime t = policies.time(PolicyKey.DELIVERY_SHIP_CUTOFF_TIME);
        boolean work = calendar.isOpen(now.toLocalDate(), BusinessCalendar.Kind.SHIPPING);
        return new ShipCutoff(t, work, work && !now.toLocalTime().isBefore(t));
    }

    /** 출고 기한 임박 시간 (정책값 SHIP_DUE_APPROACHING_HOURS, CM-47 A) */
    public long shipDueSoonHours() {
        return policies.number(PolicyKey.DELIVERY_SHIP_DUE_APPROACHING_HOURS);
    }

    /** 지금 보류 중인 주문의 사유별 건수 (AI 도구). 개인정보가 없어 열람 사유를 받지 않는다 */
    public List<Map<String, Object>> holdReasonCounts() { return mapper.countHoldsByReason(); }

    public StallCounts shipmentStallCounts(List<Long> warehouseScopes) {
        long ch = policies.number(PolicyKey.DELIVERY_CANCEL_STALLED_HOURS), dh = policies.number(PolicyKey.DELIVERY_DISPATCH_STALLED_HOURS);
        if (warehouseScopes != null && warehouseScopes.isEmpty()) return new StallCounts(0, 0, ch, dh, 0, shipCutoff(), shipDueSoonHours(), 0);
        ShipmentSearch missing = new ShipmentSearch(null, null, null, null, null, null, null, null, null, false, false, false, false, false, false, false, false, null, true);
        ShipmentSearch cancel = new ShipmentSearch(null, null, null, null, null, null, null, null, null, false, false, false, false, false, true, false, null);
        ShipmentSearch dispatch = new ShipmentSearch(null, null, null, null, null, null, null, null, null, false, false, false, false, false, false, true, null);
        ShipmentSearch cutoff = new ShipmentSearch(null, null, null, null, null, null, null, null, null, false, false, false, false, false, false, false, true, null);
        return new StallCounts(mapper.countShipments(shipmentFilter(cancel, warehouseScopes, new StringBuilder())),
                mapper.countShipments(shipmentFilter(dispatch, warehouseScopes, new StringBuilder())), ch, dh,
                mapper.countShipments(shipmentFilter(cutoff, warehouseScopes, new StringBuilder())), shipCutoff(), shipDueSoonHours(),
                mapper.countShipments(shipmentFilter(missing, warehouseScopes, new StringBuilder())));
    }

    /** 출고 목록 엑셀: 출고 요청 1건 = 1줄, 수량 합계와 송장번호 (구현 IM-651 A). 이름·회원 번호는 읽지도 않는다 (IM-652 A) */
    public AdminExcelExporter.File exportShipments(ShipmentSearch s, String reason, List<Long> warehouseScopes, long adminUserId, String ip) {
        AdminExcelExporter.requireReason(reason);
        StringBuilder c = new StringBuilder("출고 목록");
        AdminQueryMapper.Filter f = shipmentFilter(s, warehouseScopes, c);
        long total = warehouseScopes != null && warehouseScopes.isEmpty() ? 0 : mapper.countShipments(f);
        return exporter.export(SHIPMENT_SHEET, reason, c.toString(), total, n -> mapper.findShipmentExports(f, n), adminUserId, ip);
    }

    private AdminQueryMapper.Filter shipmentFilter(ShipmentSearch s, List<Long> warehouseScopes, StringBuilder c) {
        AdminQueryMapper.Filter f = new AdminQueryMapper.Filter();
        f.status = cond(c, "상태", blankToNull(s.status()));
        f.warehouseId = s.warehouseId();
        if (f.warehouseId != null) c.append(", 창고=").append(f.warehouseId);
        f.orderNo = cond(c, "주문번호", blankToNull(s.orderNo()));
        f.shipmentNo = cond(c, "출고 번호", blankToNull(s.shipmentNo()));
        f.trackingNo = cond(c, "송장번호", blankToNull(s.trackingNo()));
        f.warehouseIds = warehouseScopes;
        f.reason = cond(c, "원인", blankToNull(s.reason()));
        f.serviceType = cond(c, "서비스 유형", blankToNull(s.serviceType()));
        f.holdOnly = s.holdOnly();
        if (f.holdOnly) c.append(", 보류 중만");
        f.openOnly = s.openOnly();
        if (f.openOnly) c.append(", 미출고만");
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDate today = now.toLocalDate();
        if (s.overdue()) {
            f.overdueBefore = today;
            c.append(", 기한 초과");
        }
        if (s.dueSoon()) {
            // 임박 = 기한일 다음 날 0시까지 남은 시간 ≤ 정책값 (CM-47 A, 구현 IM-964 B). 지난 기한은 기한 초과 조건이 본다
            long hours = shipDueSoonHours();
            f.dueSoonFrom = today;
            f.dueSoonTo = now.plusHours(hours).toLocalDate().minusDays(1);
            c.append(", 기한 임박(").append(hours).append("시간 안)");
        }
        if (s.cutoffMissed()) {
            ShipCutoff k = shipCutoff(now);
            f.cutoffPaidTo = today.atTime(k.time());
            f.cutoffPaidFrom = k.passed() ? calendar.previous(today, BusinessCalendar.Kind.SHIPPING).atTime(k.time()) : f.cutoffPaidTo;
            c.append(", 당일 출고 마감(").append(k.time()).append(") 지난 미지시");
        }
        f.shortageOnly = s.shortageOnly();
        if (f.shortageOnly) c.append(", 결품 있음");
        f.missingOpen = s.missingOpen();
        if (f.missingOpen) c.append(", 못 받은 수량 남음");
        // 출고 정체 (IM-800 A): 기준 시간은 정책값 DELIVERY_POLICY, 출발 전 취소 확인 지연과 출발 대기 정체
        if (s.cancelStalled()) {
            f.cancelRequestedBefore = LocalDateTime.now(clock).minusHours(policies.number(PolicyKey.DELIVERY_CANCEL_STALLED_HOURS));
            c.append(", 취소 확인 지연");
        }
        if (s.dispatchStalled()) {
            f.awaitingBefore = LocalDateTime.now(clock).minusHours(policies.number(PolicyKey.DELIVERY_DISPATCH_STALLED_HOURS));
            c.append(", 출발 대기 정체");
        }
        if (s.sort() != null && !s.sort().isBlank() && !"DUE".equals(s.sort()) && !"REQUESTED".equals(s.sort()))
            throw new BusinessException(ErrorCode.ADMIN_QUERY_INVALID, "정렬은 DUE 또는 REQUESTED입니다.");
        f.sortDue = "DUE".equals(s.sort());
        if (f.sortDue) c.append(", 기한 순");
        // 미출고만·기한 조건은 기간 없이 (출고 요청은 파티션이 없고 (상태, 적용 기한) 인덱스로 읽음, 설계 배송 화면 ①)
        boolean exact = f.orderNo != null || f.shipmentNo != null || f.trackingNo != null || f.openOnly || s.overdue() || s.dueSoon()
                || s.cancelStalled() || s.dispatchStalled() || s.cutoffMissed() || s.missingOpen();
        period(f, c, "출고 요청 일시", s.from(), s.to(), exact, props.orderDefaultDays(), props.shipmentMaxDays());
        return f;
    }

    /** 출고 요청의 창고와 정보주체 (컨트롤러가 담당 범위를 먼저 본다) */
    public Result shipmentTarget(long shipmentRequestId) {
        Map<String, Object> r = mapper.findShipmentRequest(shipmentRequestId);
        if (r == null) throw new BusinessException(ErrorCode.SHIPMENT_REQUEST_NOT_FOUND, "출고 요청을 찾을 수 없습니다.");
        r.put("DELAY_NOTICE_CNT", mapper.countSendRequests("DLV_DELAYED:" + shipmentRequestId + ":"));   // 지연 안내 창이 처음 본 수 (STB-94)
        return new Result(r, PiiAccessLogger.Subject.order(asLong(r.get("MEMBER_ID")), (String) r.get("ORDER_NO")), asLong(r.get("WAREHOUSE_ID")), orderCondition(r.get("ORDER_NO"), null));
    }

    public Result shipment(long shipmentRequestId) {
        Result t = shipmentTarget(shipmentRequestId);
        Map<String, Object> r = t.body();
        List<Map<String, Object>> shipments = mapper.findRequestShipments(shipmentRequestId);
        NonOrderRecipient waiting = nonOrderRecipient(r);
        r.remove("NON_ORDER_RECIPIENT_JSON_ENC");
        // 비주문 출고: 첫 송장 전에는 요청의 암호문, 그 뒤에는 마지막 출고 행 (배송 DC-234 A)
        String nm = waiting != null ? waiting.recipientNm() : r.get("ORDER_ID") == null && !shipments.isEmpty()
                ? (String) shipments.getLast().get("RECIPIENT_NM") : (String) r.get("RECIPIENT_NM");
        r.put("RECIPIENT_NM", maskName(nm));
        shipments.forEach(AdminQueryService::maskShipment);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("request", r);
        body.put("freebie", freebies.ofRequest(shipmentRequestId));
        body.put("items", mapper.findShipmentRequestItems(shipmentRequestId));
        body.put("shipments", shipments);
        body.put("waybills", mapper.findRequestWaybills(shipmentRequestId));
        body.put("waybillItems", mapper.findRequestWaybillItems(shipmentRequestId));
        body.put("statusHists", mapper.findRequestStatusHists(shipmentRequestId));
        return new Result(body, t.subject(), t.warehouseId(), t.condition());
    }

    /** 출고가 있으면 출고 행마다 송장 수령인, 출고 전이면 주문 배송지(비주문 출고는 요청에 둔 받는 사람, DC-234 A) (IM-319 A 반영 해석) */
    public Result unmaskShipment(long shipmentRequestId, Collection<String> groups, long adminUserId) {
        Set<String> g = groups(groups, SHIPMENT_GROUPS);
        Result t = shipmentTarget(shipmentRequestId);
        List<Map<String, Object>> sources = new ArrayList<>(mapper.findRequestShipmentPii(shipmentRequestId));
        Long orderId = asLong(t.body().get("ORDER_ID"));
        if (sources.isEmpty() && orderId != null) sources.add(mapper.findOrderPii(orderId));
        Map<String, String> kept = orderId == null ? null : archivedOrder(mapper.findOrderPii(orderId), adminUserId);   // 출고 사본은 지워졌고 주문의 보관 행을 읽는다
        List<Map<String, Object>> recipients = new ArrayList<>();
        for (Map<String, Object> pii : sources) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("shipmentNo", pii.get("SHIPMENT_NO"));
            if (g.contains("RECIPIENT_CONTACT")) m.put("recipientContact", kept == null ? contact(pii) : archivedContact(kept));
            if (g.contains("DELIVERY_ADDRESS")) m.put("deliveryAddress", kept == null ? address(pii, false) : archivedAddress(pii, kept));
            recipients.add(m);
        }
        NonOrderRecipient waiting = nonOrderRecipient(t.body());
        if (waiting != null) recipients.add(waitingRecipient(waiting, g));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("shipmentRequestId", shipmentRequestId);
        body.put("recipients", recipients);
        body.put("groups", new TreeSet<>(g));
        return new Result(body, t.subject(), t.warehouseId(), orderCondition(t.body().get("ORDER_NO"), g));
    }

    // ================================================================ 도우미

    /** 첫 송장을 받기 전인 비주문 출고 요청의 받는 사람. 없으면 null */
    private NonOrderRecipient nonOrderRecipient(Map<String, Object> request) {
        byte[] enc = (byte[]) request.get("NON_ORDER_RECIPIENT_JSON_ENC");
        return enc == null ? null : NonOrderRecipient.decrypt(cipher, enc);
    }

    private static Map<String, Object> waitingRecipient(NonOrderRecipient p, Set<String> g) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("shipmentNo", null);
        if (g.contains("RECIPIENT_CONTACT")) {
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("recipientNm", p.recipientNm());
            c.put("recipientMobilePhone", p.mobilePhone());
            m.put("recipientContact", c);
        }
        if (g.contains("DELIVERY_ADDRESS")) {
            Map<String, Object> a = new LinkedHashMap<>();
            a.put("postalCode", p.postalCode());
            a.put("roadAddr", p.roadAddr());
            a.put("lotNumberAddr", p.lotNumberAddr());
            a.put("detailAddress", p.detailAddress());
            a.put("deliveryRequest", p.deliveryRequest());
            m.put("deliveryAddress", a);
        }
        return m;
    }

    /** 분리 보관된 주문이면 보관 원문, 아니면 null. 최고 관리자가 아니면 거부 (IM-864 B) */
    private Map<String, String> archivedOrder(Map<String, Object> pii, long adminUserId) {
        PiiArchive.Row r = archive.find(OrderPiiArchiveService.ORDER_TABLE, ((Number) pii.get("ORDER_ID")).longValue());
        if (r == null) return null;
        if (!authz.isSuperAdmin(adminUserId))
            throw new BusinessException(ErrorCode.ADMIN_PERMISSION_DENIED, "탈퇴 회원의 분리 보관 정보는 최고 관리자만 볼 수 있습니다.");
        return archive.payload(r);
    }

    private static Map<String, Object> archivedContact(Map<String, String> kept) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("recipientNm", kept.get("RECIPIENT_NM"));
        m.put("recipientMobilePhone", kept.get("RECIPIENT_MOBILE_PHONE_NUMBER"));
        return m;
    }

    /** 공동현관 출입·배송 요청은 보관하지 않아 없다 (IM-861 A) */
    private static Map<String, Object> archivedAddress(Map<String, Object> pii, Map<String, String> kept) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("postalCode", pii.get("POSTAL_CODE_VAL"));
        m.put("roadAddr", pii.get("ROAD_ADDR"));
        m.put("lotNumberAddr", pii.get("LOT_NUMBER_ADDR"));
        m.put("detailAddress", kept.get("DETAIL_ADDRESS"));
        return m;
    }

    private Map<String, Object> contact(Map<String, Object> pii) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("recipientNm", pii.get("RECIPIENT_NM"));
        m.put("recipientMobilePhone", decrypt(pii.get("RECIPIENT_MOBILE_PHONE_NUMBER_ENC")));
        return m;
    }

    private Map<String, Object> address(Map<String, Object> pii, boolean entrance) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("postalCode", pii.get("POSTAL_CODE_VAL"));
        m.put("roadAddr", pii.get("ROAD_ADDR"));
        m.put("lotNumberAddr", pii.get("LOT_NUMBER_ADDR"));
        m.put("detailAddress", decrypt(pii.get("DETAIL_ADDRESS_ENC")));
        if (entrance) m.put("entranceAccess", decrypt(pii.get("ENTRANCE_ACCESS_ENC")));
        m.put("deliveryRequest", decrypt(pii.get("DELIVERY_REQUEST_ENC")));
        return m;
    }

    private static void maskShipment(Map<String, Object> s) {
        s.put("RECIPIENT_NM", maskName((String) s.get("RECIPIENT_NM")));
    }

    private static Set<String> groups(Collection<String> groups, Set<String> allowed) {
        if (groups == null || groups.isEmpty() || !allowed.containsAll(groups))
            throw new BusinessException(ErrorCode.ADMIN_QUERY_INVALID, "가림 해제 항목 그룹은 " + new TreeSet<>(allowed) + " 중에서 하나 이상 골라 주세요.");
        return new HashSet<>(groups);
    }

    private List<byte[]> phone(StringBuilder c, String label, String phone) {
        String n = Normalize.phone(blankToNull(phone));
        if (n == null) return null;
        if (n.length() < 10 || n.length() > 11) throw new BusinessException(ErrorCode.ADMIN_QUERY_INVALID, label + " 번호가 틀립니다.");
        c.append(", ").append(label).append("(해시 검색)");
        return hasher.hmacAllVersions(n);
    }

    private static String cond(StringBuilder c, String label, String v) {
        if (v != null) c.append(", ").append(label).append('=').append(v);
        return v;
    }

    /**
     * 기간 [from, to] (일자 포함). 둘 다 비었으면 한 건 조건이 있을 때는 기간 없음, 없을 때는 오늘까지 기본 일수.
     * 한쪽만 주면 다른 쪽은 기본 일수로 채운다. 상한을 넘거나 거꾸로면 400 (IM-317 A).
     */
    private void period(AdminQueryMapper.Filter f, StringBuilder c, String label, LocalDate from, LocalDate to, boolean exact, int defaultDays, int maxDays) {
        if (from == null && to == null && exact) return;
        LocalDate today = LocalDate.now(clock);
        LocalDate t = to != null ? to : from != null ? from.plusDays(defaultDays - 1) : today;
        LocalDate fr = from != null ? from : t.minusDays(defaultDays - 1);
        if (fr.isAfter(t)) throw new BusinessException(ErrorCode.ADMIN_QUERY_INVALID, "조회 시작일이 종료일보다 늦습니다.");
        if (ChronoUnit.DAYS.between(fr, t) + 1 > maxDays)
            throw new BusinessException(ErrorCode.ADMIN_QUERY_INVALID, label + " 기간은 " + maxDays + "일까지입니다.");
        f.from = fr.atStartOfDay();
        f.to = t.plusDays(1).atStartOfDay();
        c.append(", ").append(label).append('=').append(fr).append('~').append(t);
    }

    private int[] paging(Paging p, StringBuilder c) {
        int page = p.page() == null ? 1 : p.page();
        int size = p.size() == null ? props.pageDefaultSize() : p.size();
        if (page < 1 || size < 1 || size > props.pageMaxSize())
            throw new BusinessException(ErrorCode.ADMIN_QUERY_INVALID, "쪽 번호는 1부터, 쪽 크기는 1~" + props.pageMaxSize() + "입니다.");
        c.append(", 쪽=").append(page).append('/').append(size);
        return new int[]{page, size};
    }

    private String decrypt(Object enc) {
        return enc instanceof byte[] b ? cipher.decryptToString(b) : null;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }

    private static Long asLong(Object v) {
        return v == null ? null : ((Number) v).longValue();
    }

    /** 홍길동 → 홍*동, 김수 → 김*, 남궁민수 → 남**수 */
    static String maskName(String n) {
        if (n == null || n.isEmpty()) return n;
        int len = n.codePointCount(0, n.length());
        if (len == 1) return "*";
        String first = n.substring(0, n.offsetByCodePoints(0, 1));
        if (len == 2) return first + "*";
        String last = n.substring(n.offsetByCodePoints(0, len - 1));
        return first + "*".repeat(len - 2) + last;
    }

    /** 01012345678 → 010-****-5678 */
    static String maskPhone(String phone) {
        if (phone == null) return null;
        String d = phone.replaceAll("[^0-9]", "");
        if (d.length() < 8) return "***";
        return d.substring(0, 3) + "-****-" + d.substring(d.length() - 4);
    }

    /** kim1234@example.com → ki*****@example.com */
    static String maskEmail(String email) {
        if (email == null) return null;
        int at = email.indexOf('@');
        if (at <= 0) return "***";
        int keep = Math.min(2, at);
        return email.substring(0, keep) + "*".repeat(at - keep) + email.substring(at);
    }

    /** 1990-05-17 → 1990-**-** */
    static String maskBirth(Object birth) {
        if (birth == null) return null;
        String s = birth.toString();
        return s.length() >= 4 ? s.substring(0, 4) + "-**-**" : "****";
    }
}
