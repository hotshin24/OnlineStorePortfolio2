package com.shop.admin.query;

import com.shop.admin.query.AdminExcelExporter.Col;
import com.shop.admin.query.AdminQueryService.MemberSearch;
import com.shop.admin.query.AdminQueryService.OrderSearch;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 회원·주문 개인정보 다운로드 (관리자 AD-43 A, 시스템 SY-10 A, 구현 IM-690 A~IM-695 A).
 * <ul>
 *   <li>고른 항목 그룹만 원문이고 나머지는 화면처럼 가린 값 (IM-691 A). 고르지 않은 배송지는 "(가림)".</li>
 *   <li>파일은 받는 사람이 정한 암호로 암호화한다 (안전성 확보조치 기준 7조 5항, IM-692 A). 암호는 저장·기록하지 않는다.</li>
 *   <li>사유 코드와 설명 10자 이상이 언제나 필수 (IM-693 A).</li>
 *   <li>사유가 마케팅이면 문자·이메일 광고에 동의하지 않은 회원의 그 연락처를 비우고, 주문은 받을 수 없다 (IM-694 A).</li>
 *   <li>화면 목록과 같은 조건·기간 상한, 10,000행까지 (IM-695 A).</li>
 * </ul>
 * 접속 기록은 컨트롤러가 파일을 주기 전에 남긴다(PiiAccessLogger.download). 조건·항목·사유를 먼저 확인하고 나서 개인정보를 읽는다.
 */
@Service
@Transactional(readOnly = true)
public class AdminPiiDownloadService {

    public static final Set<String> MEMBER_GROUPS = Set.of("NAME", "MOBILE_PHONE", "EMAIL");
    public static final Set<String> ORDER_GROUPS = AdminQueryService.ORDER_GROUPS;
    static final int REASON_DESC_MIN = 10;
    static final int PASSWORD_MIN = 10, PASSWORD_MAX = 64, PASSWORD_KINDS = 3;
    static final String HIDDEN = "(가림)";
    static final String MARKETING = "MARKETING";

    /** 파일과 접속 기록에 남길 조건·대상 회원 (한 회원이 여러 줄이어도 1명) */
    public record Download(String fileName, byte[] body, String condition, List<Long> memberIds, int rows) {}

    private static final List<Col> MEMBER_COLS = List.of(new Col("MEMBER_NO", "회원번호"), new Col("MEMBER_NM", "이름"), new Col("MOBILE_PHONE", "휴대폰"),
            new Col("EMAIL", "이메일"), new Col("MEMBER_STATUS_CD", "상태", "MBR_MEMBER"), new Col("GRADE_NM", "등급"), new Col("JOINED_AT", "가입 일시"),
            new Col("LAST_LOGIN_AT", "최근 로그인"), new Col("SMS_AGREED_YN", "문자 광고 동의"), new Col("EMAIL_AGREED_YN", "이메일 광고 동의"),
            new Col("TEST_ACCOUNT_YN", "테스트 계정"));
    private static final List<Col> ORDER_COLS = List.of(new Col("ORDER_NO", "주문번호"), new Col("ORDERED_AT", "주문 일시"), new Col("ORDER_STATUS_CD", "주문 상태", "ORD_ORDER"),
            new Col("SALES_CHANNEL_CD", "판매 채널", "ORD_ORDER"), new Col("MEMBER_NO", "회원번호"), new Col("MEMBER_NM", "주문자 이름"),
            new Col("ORDERER_PHONE", "주문자 휴대폰"), new Col("ORDERER_EMAIL", "주문자 이메일"), new Col("RECIPIENT_NM", "수령인 이름"),
            new Col("RECIPIENT_PHONE", "수령인 휴대폰"), new Col("POSTAL_CODE_VAL", "우편번호"), new Col("ROAD_ADDR", "주소"), new Col("DETAIL_ADDR", "상세 주소"),
            new Col("REPRESENTATIVE_PRODUCT_NM", "대표 상품"), new Col("ORDER_ITEM_CNT", "상품 줄 수"), new Col("PAYMENT_AMT", "결제 금액"));

    private final AdminQueryService queries;
    private final AdminQueryMapper counts;
    private final AdminPiiDownloadMapper mapper;
    private final AdminExcelExporter exporter;
    private final FieldCipher cipher;
    private final Clock clock;

    public AdminPiiDownloadService(AdminQueryService queries, AdminQueryMapper counts, AdminPiiDownloadMapper mapper, AdminExcelExporter exporter,
                                   FieldCipher cipher, Clock clock) {
        this.queries = queries;
        this.counts = counts;
        this.mapper = mapper;
        this.exporter = exporter;
        this.cipher = cipher;
        this.clock = clock;
    }

    public Download members(MemberSearch s, Collection<String> groups, String password, AccessReason reason) {
        Set<String> g = check(groups, MEMBER_GROUPS, password, reason);
        StringBuilder c = new StringBuilder("회원 다운로드");
        AdminQueryMapper.Filter f = queries.memberFilter(s, c);
        requireSize(counts.countMembers(f));
        List<Map<String, Object>> rows = mapper.findMembers(f, AdminExcelExporter.MAX_ROWS);
        boolean marketing = MARKETING.equals(reason.code());
        for (Map<String, Object> r : rows) {
            if (!g.contains("NAME")) r.put("MEMBER_NM", AdminQueryService.maskName((String) r.get("MEMBER_NM")));
            String phone = decrypt(r.remove("MOBILE_PHONE_NUMBER_ENC")), email = decrypt(r.remove("EMAIL_ENC"));
            r.put("MOBILE_PHONE", marketing && !"Y".equals(r.get("SMS_AGREED_YN")) ? null : g.contains("MOBILE_PHONE") ? phone : AdminQueryService.maskPhone(phone));
            r.put("EMAIL", marketing && !"Y".equals(r.get("EMAIL_AGREED_YN")) ? null : g.contains("EMAIL") ? email : AdminQueryService.maskEmail(email));
        }
        return file("member_pii", MEMBER_COLS, rows, g, c, password);
    }

    public Download orders(OrderSearch s, Collection<String> groups, String password, AccessReason reason) {
        Set<String> g = check(groups, ORDER_GROUPS, password, reason);
        if (MARKETING.equals(reason.code()))
            throw invalid("주문 개인정보는 마케팅 사유로 받을 수 없습니다. 회원 명단에서 받아 주세요.");
        StringBuilder c = new StringBuilder("주문 다운로드");
        AdminQueryMapper.Filter f = queries.orderFilter(s, c);
        requireSize(counts.countOrders(f));
        List<Map<String, Object>> rows = mapper.findOrders(f, AdminExcelExporter.MAX_ROWS);
        boolean orderer = g.contains("ORDERER"), recipient = g.contains("RECIPIENT_CONTACT"), address = g.contains("DELIVERY_ADDRESS");
        for (Map<String, Object> r : rows) {
            String phone = decrypt(r.remove("MOBILE_PHONE_NUMBER_ENC")), email = decrypt(r.remove("EMAIL_ENC"));
            String to = decrypt(r.remove("RECIPIENT_MOBILE_PHONE_NUMBER_ENC"));
            Object detail = r.remove("DETAIL_ADDRESS_ENC");
            r.put("ORDERER_PHONE", orderer ? phone : AdminQueryService.maskPhone(phone));
            r.put("ORDERER_EMAIL", orderer ? email : AdminQueryService.maskEmail(email));
            r.put("RECIPIENT_PHONE", recipient ? to : AdminQueryService.maskPhone(to));
            r.put("DETAIL_ADDR", address ? decrypt(detail) : HIDDEN);
            if (!orderer) r.put("MEMBER_NM", AdminQueryService.maskName((String) r.get("MEMBER_NM")));
            if (!recipient) r.put("RECIPIENT_NM", AdminQueryService.maskName((String) r.get("RECIPIENT_NM")));
            if (!address) {
                r.put("POSTAL_CODE_VAL", HIDDEN);
                r.put("ROAD_ADDR", HIDDEN);
            }
        }
        return file("order_pii", ORDER_COLS, rows, g, c, password);
    }

    private Download file(String name, List<Col> cols, List<Map<String, Object>> rows, Set<String> g, StringBuilder c, String password) {
        List<Long> ids = rows.stream().map(r -> r.get("MEMBER_ID")).filter(Objects::nonNull).map(v -> ((Number) v).longValue()).distinct().toList();
        c.append(", 원문 항목=").append(new TreeSet<>(g)).append(", 행=").append(rows.size());
        byte[] body = EncryptedExcel.write(name, cols, exporter.named(cols, rows), password);
        return new Download(name + "_" + LocalDateTime.now(clock).format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmm")) + ".xlsx", body, c.toString(), ids, rows.size());
    }

    private static Set<String> check(Collection<String> groups, Set<String> allowed, String password, AccessReason reason) {
        if (reason.desc() == null || reason.desc().length() < REASON_DESC_MIN)
            throw new BusinessException(ErrorCode.ACCESS_REASON_REQUIRED, "개인정보를 내려받는 이유를 " + AccessReason.DESC_HEADER + "에 " + REASON_DESC_MIN + "자 이상 적어 주세요.");
        if (groups == null || groups.isEmpty() || !allowed.containsAll(groups))
            throw invalid("원문으로 받을 항목을 " + new TreeSet<>(allowed) + " 중에서 하나 이상 골라 주세요.");
        requirePassword(password);
        return new HashSet<>(groups);
    }

    /** 파일 암호: 10~64자, 공백 없이, 영문 대문자·소문자·숫자·특수문자 중 3종류 이상 (IM-692 A) */
    static void requirePassword(String p) {
        boolean ok = p != null && p.length() >= PASSWORD_MIN && p.length() <= PASSWORD_MAX && p.chars().allMatch(ch -> ch > 32 && ch < 127);
        if (ok) {
            int kinds = (p.matches(".*[A-Z].*") ? 1 : 0) + (p.matches(".*[a-z].*") ? 1 : 0) + (p.matches(".*[0-9].*") ? 1 : 0) + (p.matches(".*[^A-Za-z0-9].*") ? 1 : 0);
            ok = kinds >= PASSWORD_KINDS;
        }
        if (!ok) throw invalid("파일 암호는 " + PASSWORD_MIN + "~" + PASSWORD_MAX + "자이고 영문 대문자·소문자·숫자·특수문자 중 " + PASSWORD_KINDS + "종류 이상이어야 합니다.");
    }

    public static void requireSize(long total) {
        if (total > AdminExcelExporter.MAX_ROWS)
            throw new BusinessException(ErrorCode.ADMIN_EXPORT_TOO_LARGE, "한 번에 " + AdminExcelExporter.MAX_ROWS + "행까지 받을 수 있습니다. 지금 조건은 " + total + "행입니다.");
    }

    private static BusinessException invalid(String msg) {
        return new BusinessException(ErrorCode.ADMIN_QUERY_INVALID, msg);
    }

    private String decrypt(Object enc) {
        return enc instanceof byte[] b ? cipher.decryptToString(b) : null;
    }
}
