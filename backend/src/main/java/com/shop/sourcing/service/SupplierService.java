package com.shop.sourcing.service;

import com.shop.common.crypto.FieldCipher;
import com.shop.common.history.DataChangeLog;
import com.shop.common.history.StatusHistory;
import com.shop.common.web.BusinessException;
import com.shop.common.web.CamelRows;
import com.shop.common.web.ErrorCode;
import com.shop.sourcing.domain.SupplierRow;
import com.shop.sourcing.mapper.SourcingMapper;
import com.shop.sourcing.mapper.SourcingRowMapper;
import com.shop.system.service.SystemMasterService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 생산 협력사 (생산·소싱 WC-202 A~WC-206 A, WC-435 A, WC-437 A). 외부 업체 1행에 생산 칸을 1:1로 붙인다.
 * <ul>
 *   <li>해외 인도(FOB·CIF·DDP)는 외화로만 거래한다. 선급과 임가공은 아직 열지 않아 400 PURCHASE_ORDER_NOT_OPENED.</li>
 *   <li>거래 상태: 신규 검토 → 거래 중 ⇄ 신규 발주 보류 → 거래 종료. 보류는 진행 중인 발주를 막지 않는다. 종료는 끝나지 않은 일이 하나도 없을 때만이고,
 *       남아 있으면 409와 종류별 번호를 돌려준다. 종료한 뒤 다시 여는 길은 정한 것이 없어 두지 않는다.</li>
 *   <li>담당자 연락처는 통째로 암호화하고 가려서만 보인다. 원문은 가림 해제 API로만 (컨트롤러가 접속 기록).</li>
 * </ul>
 */
@Service
public class SupplierService {

    static final Map<String, Set<String>> NEXT = Map.of(
            "REVIEWING", Set.of("ACTIVE", "TERMINATED"),
            "ACTIVE", Set.of("NEW_ORDER_HOLD", "TERMINATED"),
            "NEW_ORDER_HOLD", Set.of("ACTIVE", "TERMINATED"),
            "TERMINATED", Set.of());
    static final int RECHECK_MONTHS = 12;   // 기업 규모 재확인 주기 COMPANY_SIZE_CONFIRM_CYCLE (WC-258 A)

    /** 업체 칸: 이미 있는 업체를 고르거나(externalVendorId) 새로 만든다 */
    public record NewVendor(String vendorCd, String vendorNm, String businessRegistrationNo, LocalDate contractStartDt, LocalDate contractEndDt, Long responsibleAdminUserId) {}

    public record Contact(String name, String role, String phone, String email) {}

    public record Terms(Boolean sewing, Boolean fabric, Boolean trim, Boolean fullPackage, String productionCountryCd, String paymentTermCd, Integer paymentDayCnt,
                        String defaultProductionMethodCd, String representativeNm, Integer taxInvoiceAgreedDayNo, String companySizeCd, LocalDate companySizeConfirmedDt,
                        BigDecimal priorYearRevenueAmt, Integer agreedLeadDayCnt, Integer defaultMoqPerColorQty, Integer defaultMoqPerOrderQty,
                        String tradeCurrencyCd, String incotermsCd, BigDecimal prepaymentRt) {}

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final SourcingMapper mapper;
    private final SourcingRowMapper rows;
    private final SystemMasterService vendors;
    private final StatusHistory statusHistory;
    private final DataChangeLog changeLog;
    private final FieldCipher cipher;
    private final Clock clock;
    private final List<SupplierOpenWork> openWorks;

    public SupplierService(SourcingMapper mapper, SourcingRowMapper rows, SystemMasterService vendors, StatusHistory statusHistory, DataChangeLog changeLog,
                           FieldCipher cipher, Clock clock, List<SupplierOpenWork> openWorks) {
        this.mapper = mapper;
        this.rows = rows;
        this.vendors = vendors;
        this.statusHistory = statusHistory;
        this.changeLog = changeLog;
        this.cipher = cipher;
        this.clock = clock;
        this.openWorks = openWorks;
    }

    @Transactional
    public long create(long adminUserId, Long externalVendorId, NewVendor vendor, Terms t, List<Contact> contacts) {
        if ((externalVendorId == null) == (vendor == null)) throw invalid("있는 업체를 고르거나 새 업체 정보를 넣어 주세요.");
        if (t == null) throw invalid("거래 조건이 필요합니다.");
        long id;
        if (externalVendorId != null) {
            Map<String, Object> v = mapper.findVendor(externalVendorId);
            if (v == null || !"PRODUCTION_SUPPLIER".equals(v.get("VENDOR_TYPE_CD")) || !"Y".equals(v.get("USE_YN"))) throw invalid("사용 중인 생산 협력사 업체가 아닙니다.");
            if (mapper.existsSupplier(externalVendorId)) throw conflict("이미 협력사로 등록한 업체입니다.");
            id = externalVendorId;
        } else {
            Map<String, Object> b = new LinkedHashMap<>();
            b.put("vendorCd", vendor.vendorCd());
            b.put("vendorTypeCd", "PRODUCTION_SUPPLIER");
            b.put("vendorNm", vendor.vendorNm());
            b.put("businessRegistrationNo", vendor.businessRegistrationNo());
            b.put("contractStartDt", str(vendor.contractStartDt()));
            b.put("contractEndDt", str(vendor.contractEndDt()));
            b.put("responsibleAdminUserId", vendor.responsibleAdminUserId());
            id = vendors.createVendor(adminUserId, b);
        }
        SupplierRow r = new SupplierRow();
        r.externalVendorId = id;
        apply(r, t);
        r.tradeStatusCd = "REVIEWING";
        r.tradeStatusChangedAt = now();
        contact(r, contacts);
        rows.insertSupplier(r);
        statusHistory.record("SCM_SUPPLIER", id, "TRADE_STATUS_CD", null, "REVIEWING", "협력사 등록", r.tradeStatusChangedAt);
        return id;
    }

    /** 조건·규모·평가·연락처 수정. contacts가 null이면 연락처는 그대로 */
    @Transactional
    public void edit(long id, long rowVer, Terms t, String evaluationGradeCd, LocalDate evaluatedDt, List<Contact> contacts) {
        SupplierRow r = lock(id, rowVer);
        if ("TERMINATED".equals(r.tradeStatusCd)) throw conflict("거래를 끝낸 협력사는 고칠 수 없습니다.");
        Map<String, Object> before = traded(r);
        apply(r, t);
        if ((evaluationGradeCd == null) != (evaluatedDt == null)) throw invalid("평가 등급과 평가 일자를 함께 넣어 주세요.");
        if (evaluationGradeCd != null && !Set.of("A", "B", "C", "D").contains(evaluationGradeCd)) throw invalid("평가 등급은 A, B, C, D입니다.");
        r.evaluationGradeCd = evaluationGradeCd;
        r.evaluatedDt = evaluatedDt;
        boolean contactChanged = contacts != null && !contacts.equals(contacts(id));   // 암호문은 저장할 때마다 달라 풀어 낸 내용으로 견준다
        if (contactChanged) contact(r, contacts);
        rows.updateSupplier(r);
        Map<String, Object[]> changes = new LinkedHashMap<>();
        if (contactChanged) changes.put("CONTACT_JSON_ENC", new Object[]{null, null});   // 바뀐 사실만. 지급 계좌 확인이 연락처가 언제부터 그대로인지 볼 때 쓴다 (28번)
        traded(r).forEach((k, v) -> { if (!Objects.equals(str(before.get(k)), str(v))) changes.put(k, new Object[]{before.get(k), v}); });
        if (!changes.isEmpty()) changeLog.record("SCM_SUPPLIER", id, changes, "SCREEN", null, null, now());
    }

    @Transactional
    public void changeTradeStatus(long id, long rowVer, String statusCd, String reason, LocalDate tradeEndDt) {
        SupplierRow r = lock(id, rowVer);
        String why = text(reason, 334, "까닭");
        if (statusCd == null || !NEXT.get(r.tradeStatusCd).contains(statusCd)) throw conflict("지금 상태에서 바꿀 수 없습니다: " + r.tradeStatusCd + " → " + statusCd);
        LocalDateTime now = now();
        if ("TERMINATED".equals(statusCd)) {
            if (tradeEndDt == null || tradeEndDt.isAfter(now.toLocalDate())) throw invalid("거래 종료 일자는 오늘이나 그 전이어야 합니다.");
            List<Map<String, Object>> open = new ArrayList<>(mapper.findOpenWork(id));
            for (SupplierOpenWork w : openWorks) for (SupplierOpenWork.Item i : w.find(id)) open.add(Map.of("KIND_CD", i.kindCd(), "REF_NO", i.refNo()));
            if (!open.isEmpty()) {
                Map<String, List<Object>> byKind = new LinkedHashMap<>();
                for (Map<String, Object> o : open) byKind.computeIfAbsent((String) o.get("KIND_CD"), k -> new ArrayList<>()).add(o.get("REF_NO"));
                throw new BusinessException(ErrorCode.SUPPLIER_STATE_CONFLICT, "끝나지 않은 일이 " + open.size() + "건 있어 거래를 끝낼 수 없습니다. 새 발주만 멈추려면 신규 발주 보류로 바꾸세요.",
                        Map.of("openWork", byKind));
            }
            r.tradeEndDt = tradeEndDt;
            if (r.contactJsonEnc != null) {   // 담당자 연락처의 보유 기산 (WC-257 A). 비우는 배치가 이 날짜를 본다
                r.piiRetentionReasonCd = "SUPPLIER_CONTACT";
                r.piiRetentionBaseDt = tradeEndDt;
                r.piiRetentionEndDt = tradeEndDt.plusMonths(12);
            }
        }
        String before = r.tradeStatusCd;
        r.tradeStatusCd = statusCd;
        r.tradeStatusChangedAt = now;
        rows.updateSupplier(r);
        statusHistory.record("SCM_SUPPLIER", id, "TRADE_STATUS_CD", before, statusCd, why, now);
    }

    // ---------------------------------------------------------------- 조회

    public Map<String, Object> detail(long id) {
        Map<String, Object> row = mapper.findSupplier(id);
        if (row == null) throw notFound();
        Map<String, Object> d = CamelRows.one(row);
        LocalDate confirmed = row.get("COMPANY_SIZE_CONFIRMED_DT") == null ? null : LocalDate.parse(row.get("COMPANY_SIZE_CONFIRMED_DT").toString());
        d.put("companySizeRecheck", confirmed == null || confirmed.plusMonths(RECHECK_MONTHS).isBefore(now().toLocalDate()));
        d.put("contacts", contacts(id).stream().map(SupplierService::mask).toList());
        d.put("nextTradeStatuses", NEXT.get((String) row.get("TRADE_STATUS_CD")).stream().sorted().toList());
        d.put("orders", CamelRows.all(mapper.findOrders(new SourcingMapper.OrderFilter(null, null, id, null, null, null, null, false, false, null, now().toLocalDate()), 20, 0)));
        d.put("statusHistory", CamelRows.all(mapper.findStatusHist("SCM_SUPPLIER", id)));
        return d;
    }

    /** 원문 연락처. 컨트롤러가 열람 사유와 접속 기록을 맡는다 */
    public List<Contact> contacts(long id) {
        Map<String, Object> row = mapper.findSupplierContact(id);
        byte[] enc = row == null ? null : (byte[]) row.get("CONTACT_JSON_ENC");
        return enc == null ? List.of() : List.of(JSON.readValue(cipher.decryptToString(enc), Contact[].class));
    }

    public void requireExists(long id) {
        if (!mapper.existsSupplier(id)) throw notFound();
    }

    // ---------------------------------------------------------------- 도우미

    private SupplierRow lock(long id, long rowVer) {
        List<SupplierRow> l = rows.lockSuppliers(List.of(id));
        if (l.isEmpty()) throw notFound();
        if (l.getFirst().rowVer != rowVer) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "다른 사람이 먼저 고쳤습니다. 다시 열어 주세요.");
        return l.getFirst();
    }

    private void apply(SupplierRow r, Terms t) {
        if (t.prepaymentRt() != null && t.prepaymentRt().signum() != 0 || "PREPAID_BALANCE".equals(t.paymentTermCd()) || "CMT".equals(t.defaultProductionMethodCd()))
            throw new BusinessException(ErrorCode.PURCHASE_ORDER_NOT_OPENED, "지금은 완성품 거래만 됩니다. 선급과 임가공은 아직 열지 않았습니다.");
        if (!yes(t.sewing()) && !yes(t.fabric()) && !yes(t.trim()) && !yes(t.fullPackage())) throw invalid("하는 일을 하나 이상 골라 주세요.");
        r.sewingRoleYn = yn(t.sewing());
        r.fabricRoleYn = yn(t.fabric());
        r.trimRoleYn = yn(t.trim());
        r.fullPackageRoleYn = yn(t.fullPackage());
        if (t.productionCountryCd() == null || !t.productionCountryCd().matches("[A-Z]{2}")) throw invalid("생산 국가는 영문 대문자 2자리입니다.");
        r.productionCountryCd = t.productionCountryCd();
        r.tradeCurrencyCd = oneOf(t.tradeCurrencyCd() == null ? "KRW" : t.tradeCurrencyCd(), Set.of("KRW", "USD", "CNY", "VND", "EUR", "JPY"), "거래 통화");
        r.incotermsCd = oneOf(t.incotermsCd() == null ? "DOMESTIC" : t.incotermsCd(), Set.of("DOMESTIC", "FOB", "CIF", "DDP"), "인도 조건");
        if ("KRW".equals(r.tradeCurrencyCd) && !"DOMESTIC".equals(r.incotermsCd)) throw invalid("해외에서 받는 거래는 외화로 합니다.");
        r.prepaymentRt = BigDecimal.ZERO;
        r.paymentTermCd = oneOf(t.paymentTermCd(), Set.of("MONTH_END", "SHIPMENT_BASED", "RECEIPT_BASED"), "결제 조건");
        r.paymentDayCnt = nonNegative(t.paymentDayCnt(), "지급 일수", true);
        r.defaultProductionMethodCd = oneOf(t.defaultProductionMethodCd(), Set.of("FOB", "ODM"), "기본 생산 방식");
        r.representativeNm = t.representativeNm() == null || t.representativeNm().isBlank() ? null : text(t.representativeNm(), 34, "대표자 이름");
        Integer day = t.taxInvoiceAgreedDayNo();
        if (day != null && day != 99 && (day < 1 || day > 31)) throw invalid("약정 세금계산서 발행일은 1~31일이나 말일(99)입니다.");
        r.taxInvoiceDayAgreedYn = yn(day != null);
        r.taxInvoiceAgreedDayNo = day;
        r.companySizeCd = oneOf(t.companySizeCd(), Set.of("SME", "MIDSIZE", "LARGE", "OVERSEAS"), "기업 규모");
        r.companySizeConfirmedDt = t.companySizeConfirmedDt();
        r.priorYearRevenueAmt = t.priorYearRevenueAmt();
        r.agreedLeadDayCnt = nonNegative(t.agreedLeadDayCnt(), "약정 납기 일수", false);
        r.defaultMoqPerColorQty = nonNegative(t.defaultMoqPerColorQty(), "컬러당 최소 수량", false);
        r.defaultMoqPerOrderQty = nonNegative(t.defaultMoqPerOrderQty(), "발주당 최소 수량", false);
    }

    /** 데이터 변경 로그 대상 9칸 (SY-67 A) */
    private static Map<String, Object> traded(SupplierRow r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("PRODUCTION_COUNTRY_CD", r.productionCountryCd);
        m.put("TRADE_CURRENCY_CD", r.tradeCurrencyCd);
        m.put("PAYMENT_TERM_CD", r.paymentTermCd);
        m.put("PAYMENT_DAY_CNT", r.paymentDayCnt);
        m.put("PREPAYMENT_RT", r.prepaymentRt == null ? null : r.prepaymentRt.stripTrailingZeros().toPlainString());
        m.put("INCOTERMS_CD", r.incotermsCd);
        m.put("DEFAULT_PRODUCTION_METHOD_CD", r.defaultProductionMethodCd);
        m.put("TAX_INVOICE_DAY_AGREED_YN", r.taxInvoiceDayAgreedYn);
        m.put("TAX_INVOICE_AGREED_DAY_NO", r.taxInvoiceAgreedDayNo);
        return m;
    }

    private void contact(SupplierRow r, List<Contact> contacts) {
        if (contacts == null || contacts.isEmpty()) {
            r.contactJsonEnc = null;
            return;
        }
        if (contacts.size() > 5) throw invalid("담당자는 5명까지입니다.");
        for (Contact c : contacts) {
            text(c.name(), 50, "담당자 이름");
            if (c.role() != null && c.role().length() > 50) throw invalid("담당자 역할은 50자까지입니다.");
            if (c.phone() != null && !c.phone().matches("[0-9+()\\- ]{0,20}")) throw invalid("전화번호 형식이 틀렸습니다.");
            if (c.email() != null && !c.email().isEmpty() && (c.email().length() > 100 || !c.email().matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+"))) throw invalid("이메일 형식이 틀렸습니다.");
        }
        r.contactJsonEnc = cipher.encrypt(JSON.writeValueAsString(contacts));
        if (r.contactJsonEnc.length > 3000) throw invalid("담당자 정보가 너무 깁니다.");
    }

    private static Contact mask(Contact c) {
        String n = c.name(), p = c.phone(), e = c.email();
        return new Contact(n == null || n.length() < 2 ? "*" : n.charAt(0) + "*".repeat(n.length() - 1), c.role(),
                p == null || p.length() < 4 ? null : "****-" + p.substring(p.length() - 4), e == null || !e.contains("@") ? null : e.charAt(0) + "***" + e.substring(e.indexOf('@')));
    }

    static String oneOf(String v, Set<String> allowed, String what) {
        if (v == null || !allowed.contains(v)) throw invalid(what + " 값이 아닙니다: " + v);
        return v;
    }

    private static Integer nonNegative(Integer v, String what, boolean required) {
        if (v == null ? required : v < 0 || v > 1_000_000) throw invalid(what + "은(는) 0 이상이어야 합니다.");
        return v;
    }

    private static String text(String v, int max, String what) {
        String s = v == null ? "" : v.strip();
        if (s.isEmpty() || s.length() > max) throw invalid(what + "은(는) 1~" + max + "자입니다.");
        return s;
    }

    private static boolean yes(Boolean b) { return Boolean.TRUE.equals(b); }

    private static String yn(Boolean b) { return yes(b) ? "Y" : "N"; }

    private static String str(Object o) { return o == null ? null : o.toString(); }

    private static BusinessException invalid(String m) { return new BusinessException(ErrorCode.SUPPLIER_INPUT_INVALID, m); }

    private static BusinessException conflict(String m) { return new BusinessException(ErrorCode.SUPPLIER_STATE_CONFLICT, m); }

    private static BusinessException notFound() { return new BusinessException(ErrorCode.SUPPLIER_NOT_FOUND, "협력사가 없습니다."); }

    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }
}
