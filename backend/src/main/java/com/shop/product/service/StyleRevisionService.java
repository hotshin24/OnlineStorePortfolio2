package com.shop.product.service;

import com.shop.common.actor.ActorContext;
import com.shop.common.actor.ActorType;
import com.shop.common.history.StatusHistRow;
import com.shop.common.history.StatusHistory;
import com.shop.common.persistence.RowVersions;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.product.domain.StyleAdminRows;
import com.shop.product.domain.StyleAdminRows.State;
import com.shop.product.mapper.StyleAdminMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * 판매 중 수정 검수 (PC-25 A, PC-25-1 B, PC-103 A, PC-294 A, 구현 IM-190 A~IM-193 A).
 * <ul>
 *   <li>수정안으로 받는 칸: 상품명, 상세 콘텐츠 전부, 판매 상세 전부 (IM-191 A). 판매 기간·공개·채널·담당 MD는 기본 정보 수정으로 바로 고친다.</li>
 *   <li>수정안 JSON = 바꿀 칸만 {"style": {...}, "content": {...}, "saleDetail": {...}} + 요청 때 두 행의 행 버전 (IM-192 A). 승인 때 행 버전이 다르면 409.</li>
 *   <li>요청과 동시에 MODIFICATION_REQUESTED, 한 스타일에 하나. 철회·반려는 상태를 APPROVED로 되돌리고 이력에 사유 코드
 *       REVISION_WITHDRAWN·REVISION_REJECTED를 남긴다 (IM-193 A, 반영 해석: 상태 컬럼은 승인으로 돌아가므로 이후 상태는 APPROVED).</li>
 *   <li>승인은 요청자 ≠ 승인자, 필수 조건 재검사, 세 행 반영 → 상태 이력 → 표시 버전 교체(사유 REVISION_APPROVED, IM-195 A).</li>
 * </ul>
 */
@Service
public class StyleRevisionService {

    static final String REJECTED = "REVISION_REJECTED";
    static final String WITHDRAWN = "REVISION_WITHDRAWN";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Set<String> CONTENT_COLS = columns(StyleAdminRows.Content.class);
    private static final Set<String> SALE_COLS = columns(StyleAdminRows.SaleDetail.class);

    private final StyleAdminMapper mapper;
    private final StyleAdminService styles;
    private final DisplayPublisher publisher;
    private final DisplayVersioner versioner;
    private final StatusHistory history;
    private final Clock clock;
    private final ProductChangeLog changes;

    public StyleRevisionService(StyleAdminMapper mapper, StyleAdminService styles, DisplayPublisher publisher, DisplayVersioner versioner,
                                StatusHistory history, Clock clock, ProductChangeLog changes) {
        this.changes = changes;
        this.mapper = mapper;
        this.styles = styles;
        this.publisher = publisher;
        this.versioner = versioner;
        this.history = history;
        this.clock = clock;
    }

    /** 수정안. 칸 이름은 물리명, JSON 칸은 JSON 값 그대로. 바꾸는 행의 행 버전은 필수 */
    public record RevisionInput(String styleNm, Map<String, Object> content, Map<String, Object> saleDetail,
                                Long contentRowVersionNo, Long saleDetailRowVersionNo) {}

    public record Result(long styleId, String statusCd, int displayHistRows) {}

    // ---------------------------------------------------------------- 요청

    @Transactional
    public Result request(long adminId, long styleId, RevisionInput in) {
        requireAdmin();
        if (mapper.lockStyleOnly(styleId) == null) throw notFound(styleId);
        State st = mapper.findState(styleId);
        if ("MODIFICATION_REQUESTED".equals(st.registrationStatusCd)) throw conflict("이미 진행 중인 수정 검수가 있습니다.");
        if (!"APPROVED".equals(st.registrationStatusCd) || st.firstRegistrationApprovedAt == null)
            throw conflict("최초 승인된 스타일만 수정 검수를 요청할 수 있습니다: " + st.registrationStatusCd);
        Map<String, Object> rev = new LinkedHashMap<>();
        Map<String, Object> style = new LinkedHashMap<>();
        Map<String, Object> curStyle = mapper.findStyle(styleId);
        if (in.styleNm() != null && !in.styleNm().isBlank() && !in.styleNm().trim().equals(curStyle.get("STYLE_NM")))
            style.put("STYLE_NM", in.styleNm().trim());
        Map<String, Object> content = changed(in.content(), mapper.findContent(styleId), CONTENT_COLS, "상세 콘텐츠");
        Map<String, Object> sale = changed(in.saleDetail(), mapper.findSaleDetail(styleId), SALE_COLS, "판매 상세");
        if (style.isEmpty() && content.isEmpty() && sale.isEmpty()) throw invalid("바뀐 칸이 없습니다.");
        if (!style.isEmpty()) rev.put("style", style);
        if (!content.isEmpty()) {
            if (in.contentRowVersionNo() == null) throw invalid("상세 콘텐츠 행 버전은 필수입니다.");
            rev.put("content", content);
            rev.put("contentRowVersionNo", in.contentRowVersionNo());
        }
        if (!sale.isEmpty()) {
            if (in.saleDetailRowVersionNo() == null) throw invalid("판매 상세 행 버전은 필수입니다.");
            rev.put("saleDetail", sale);
            rev.put("saleDetailRowVersionNo", in.saleDetailRowVersionNo());
        }
        List<String> missing = styles.missing(merged(st, content), null);
        if (!missing.isEmpty())
            throw new BusinessException(ErrorCode.STYLE_INSPECTION_INCOMPLETE, "수정안을 적용하면 필수 항목이 빠집니다: " + String.join(", ", missing),
                    Map.of("missing", missing));
        LocalDateTime now = LocalDateTime.now(clock);
        StyleAdminRows.Transition t = new StyleAdminRows.Transition();
        t.styleId = styleId;
        if (mapper.startRevision(styleId, JSON.writeValueAsString(rev), t) != 1) throw conflict("최초 승인 상태가 아닙니다.");
        history.record("PRD_STYLE", styleId, "REGISTRATION_STATUS_CD", "APPROVED", "MODIFICATION_REQUESTED", null, now);
        return new Result(styleId, "MODIFICATION_REQUESTED", 0);
    }

    // ---------------------------------------------------------------- 승인·반려·철회

    @Transactional(isolation = Isolation.READ_COMMITTED)   // 잠금 뒤 읽기가 앞 트랜잭션 결과를 보게 (IM-196 A 반영 해석)
    public Result approve(long adminId, long styleId, String comment) {
        requireAdmin();
        DisplayPublisher.Locked l = publisher.lock(styleId);
        if (l == null) throw notFound(styleId);
        State st = mapper.findState(styleId);
        if (!"MODIFICATION_REQUESTED".equals(st.registrationStatusCd)) throw conflict("수정 검수 요청 상태가 아닙니다: " + st.registrationStatusCd);
        StatusHistRow req = history.last("PRD_STYLE", styleId, "REGISTRATION_STATUS_CD", "MODIFICATION_REQUESTED");
        Long requester = req != null && "ADMIN".equals(String.valueOf(req.getCreatedByTypeCd())) ? Long.valueOf(req.getCreatedBy()) : null;
        if (requester != null && requester == adminId)
            throw new BusinessException(ErrorCode.STYLE_SELF_APPROVAL, "수정 검수를 요청한 관리자는 승인할 수 없습니다.");
        Map<String, Object> rev = readMap(mapper.findPendingRevision(styleId));
        StyleAdminRows.Transition t = new StyleAdminRows.Transition();
        Object beforeName = mapper.findStyle(styleId).get("STYLE_NM");
        Map<String, Object> beforeContent = mapper.findContent(styleId), beforeSale = mapper.findSaleDetail(styleId);
        if (rev.get("style") instanceof Map<?, ?> s && s.get("STYLE_NM") != null)
            mapper.updateStyleName(styleId, s.get("STYLE_NM").toString(), t);
        if (rev.get("content") instanceof Map<?, ?> c) {
            StyleAdminRows.Content row = new StyleAdminRows.Content();
            fill(row, overlay(mapper.findContent(styleId), c));
            row.styleId = styleId;
            row.rowVersionNo = ((Number) rev.get("contentRowVersionNo")).longValue();
            RowVersions.requireUpdated(mapper.updateContent(row), "PRD_STYLE_CONTENT", styleId);
        }
        if (rev.get("saleDetail") instanceof Map<?, ?> d) {
            StyleAdminRows.SaleDetail row = new StyleAdminRows.SaleDetail();
            fill(row, overlay(mapper.findSaleDetail(styleId), d));
            row.styleId = styleId;
            row.rowVersionNo = ((Number) rev.get("saleDetailRowVersionNo")).longValue();
            RowVersions.requireUpdated(mapper.updateSaleDetail(row), "PRD_STYLE_SALE_DETAIL", styleId);
        }
        List<String> missing = styles.missing(mapper.findState(styleId), null);
        if (!missing.isEmpty())
            throw new BusinessException(ErrorCode.STYLE_APPROVAL_BLOCKED, "필수 항목이 맞지 않습니다: " + String.join(", ", missing), Map.of("missing", missing));
        if (mapper.finishRevision(styleId, t) != 1) throw conflict("수정 검수 요청 상태가 아닙니다.");
        // 데이터 변경 로그: 수정안 반영으로 바뀐 지정 항목 (IM-274 A)
        changes.styleName(styleId, beforeName, mapper.findStyle(styleId).get("STYLE_NM"));
        changes.content(styleId, beforeContent, mapper.findContent(styleId));
        changes.saleDetail(styleId, beforeSale, mapper.findSaleDetail(styleId));
        StatusHistRow h = history.record("PRD_STYLE", styleId, "REGISTRATION_STATUS_CD", "MODIFICATION_REQUESTED", "APPROVED", blank(comment), l.at);
        DisplayVersioner.Result r = versioner.refresh(l, new DisplayVersioner.Meta("REVISION_APPROVED", null, requester, adminId, h.statusHistId));
        return new Result(styleId, "APPROVED", r.total());
    }

    @Transactional
    public Result reject(long adminId, long styleId, String reason) {
        requireAdmin();
        if (blank(reason) == null) throw invalid("반려 사유는 필수입니다.");
        return close(styleId, REJECTED, reason.trim());
    }

    /** 철회: 요청한 MD나 같은 작성 권한 관리자 (IM-193 A) */
    @Transactional
    public Result withdraw(long adminId, long styleId, String reason) {
        requireAdmin();
        return close(styleId, WITHDRAWN, blank(reason));
    }

    private Result close(long styleId, String reasonCd, String desc) {
        if (mapper.lockStyleOnly(styleId) == null) throw notFound(styleId);
        StyleAdminRows.Transition t = new StyleAdminRows.Transition();
        if (mapper.finishRevision(styleId, t) != 1) throw conflict("수정 검수 요청 상태가 아닙니다.");
        history.record("PRD_STYLE", styleId, "REGISTRATION_STATUS_CD", "MODIFICATION_REQUESTED", "APPROVED", reasonCd, desc, LocalDateTime.now(clock));
        return new Result(styleId, "APPROVED", 0);
    }

    // ---------------------------------------------------------------- 도우미

    /** 요청 칸 중 지금 값과 다른 것만 (JSON 칸은 정규화해 비교). 모르는 칸은 400 */
    private static Map<String, Object> changed(Map<String, Object> in, Map<String, Object> cur, Set<String> allowed, String what) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (in == null) return out;
        for (Map.Entry<String, Object> e : in.entrySet()) {
            String col = e.getKey();
            if (!allowed.contains(col)) throw invalid(what + " 수정안 칸이 아닙니다: " + col);
            Object now = cur.get(col);
            Object v = e.getValue();
            boolean same = col.endsWith("_JSON")
                    ? Objects.equals(now == null ? null : JSON.readTree(now.toString()), v == null ? null : JSON.valueToTree(v))
                    : Objects.equals(norm(now), norm(v));
            if (!same) out.put(col, v);
        }
        return out;
    }

    /** 필수 조건 검사용: 지금 상태에 상세 콘텐츠 수정안을 덮은 사본 */
    private static State merged(State st, Map<String, Object> content) {
        if (content.containsKey("MANUFACTURER_NM")) st.manufacturerNm = str(content.get("MANUFACTURER_NM"));
        if (content.containsKey("IMPORTER_NM")) st.importerNm = str(content.get("IMPORTER_NM"));
        if (content.containsKey("MANUFACTURING_COUNTRY_JSON")) st.manufacturingCountryJson = json(content.get("MANUFACTURING_COUNTRY_JSON"));
        if (content.containsKey("ITEM_NOTICE_JSON")) st.itemNoticeJson = json(content.get("ITEM_NOTICE_JSON"));
        if (content.containsKey("DETAIL_ATTRIBUTE_JSON")) st.detailAttributeJson = json(content.get("DETAIL_ATTRIBUTE_JSON"));
        if (content.containsKey("SIZE_MEASUREMENT_JSON")) st.sizeMeasurementJson = json(content.get("SIZE_MEASUREMENT_JSON"));
        return st;
    }

    private static Map<String, Object> overlay(Map<String, Object> cur, Map<?, ?> rev) {
        Map<String, Object> out = new LinkedHashMap<>(cur);
        rev.forEach((k, v) -> out.put(k.toString(), k.toString().endsWith("_JSON") ? json(v) : v));
        return out;
    }

    /** 물리명 → 행 객체 칸 (UPPER_SNAKE → camelCase). 형 변환: 날짜·숫자·문자 */
    static void fill(Object row, Map<String, Object> cols) {
        for (Field f : row.getClass().getFields()) {
            String col = snake(f.getName());
            if (!cols.containsKey(col) || f.getDeclaringClass() != row.getClass()) continue;
            Object v = cols.get(col);
            try {
                Class<?> t = f.getType();
                if (v == null) {
                    if (!t.isPrimitive()) f.set(row, null);
                } else if (t == String.class) f.set(row, v instanceof Map || v instanceof List ? JSON.writeValueAsString(v) : v.toString());
                else if (t == Integer.class || t == int.class) f.set(row, ((Number) num(v)).intValue());
                else if (t == Long.class || t == long.class) f.set(row, ((Number) num(v)).longValue());
                else if (t == LocalDate.class) f.set(row, v instanceof java.sql.Date d ? d.toLocalDate() : v instanceof LocalDate ld ? ld : LocalDate.parse(v.toString()));
                else if (t == LocalDateTime.class) f.set(row, v instanceof Timestamp ts ? ts.toLocalDateTime() : v instanceof LocalDateTime x ? x : LocalDateTime.parse(v.toString()));
                else f.set(row, v);
            } catch (ReflectiveOperationException | RuntimeException e) {
                throw invalid(col + " 값 형식이 맞지 않습니다: " + v);
            }
        }
    }

    private static Object num(Object v) {
        return v instanceof Number ? v : new BigDecimal(v.toString());
    }

    private static Set<String> columns(Class<?> c) {
        Set<String> out = new TreeSet<>();
        for (Field f : c.getFields())
            if (f.getDeclaringClass() == c && !f.getName().equals("styleId") && !f.getName().equals("rowVersionNo")) out.add(snake(f.getName()));
        return Collections.unmodifiableSet(out);
    }

    private static String snake(String camel) {
        return camel.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toUpperCase(Locale.ROOT);
    }

    private static Object norm(Object v) {
        if (v == null) return null;
        if (v instanceof Timestamp t) return t.toLocalDateTime().toString();
        if (v instanceof java.sql.Date d) return d.toLocalDate().toString();
        if (v instanceof Number n) return new BigDecimal(n.toString()).stripTrailingZeros().toPlainString();
        return v.toString();
    }

    private static String json(Object v) {
        if (v == null) return null;
        if (v instanceof String s) return JSON.readTree(s).toString();
        return JSON.writeValueAsString(v);
    }

    private static String str(Object v) {
        return v == null ? null : v.toString();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> readMap(String json) {
        if (json == null) throw conflict("수정안이 없습니다.");
        return JSON.readValue(json, LinkedHashMap.class);
    }

    private static String blank(String v) {
        return v == null || v.isBlank() ? null : v.trim();
    }

    private static void requireAdmin() {
        if (ActorContext.current().type() != ActorType.ADMIN)
            throw new BusinessException(ErrorCode.ADMIN_ACTOR_REQUIRED, "수정 검수는 관리자만 할 수 있습니다.");
    }

    private static BusinessException invalid(String m) {
        return new BusinessException(ErrorCode.STYLE_REVISION_INVALID, m);
    }

    private static BusinessException conflict(String m) {
        return new BusinessException(ErrorCode.STYLE_STATE_CONFLICT, m);
    }

    private static BusinessException notFound(long id) {
        return new BusinessException(ErrorCode.STYLE_NOT_FOUND, "스타일이 없습니다: " + id);
    }
}
