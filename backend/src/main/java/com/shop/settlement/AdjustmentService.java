package com.shop.settlement;

import com.shop.common.persistence.NamedLock;
import com.shop.common.persistence.RowVersions;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.product.media.MediaStorage;
import com.shop.settlement.AdjustmentRows.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * 손실·조정의 요청, 승인, 반려, 거둠 (IM-1603 A). 요청은 요청 표에만 있고 승인한 트랜잭션에서 원장 줄이 생긴다.
 * 요청한 사람은 로그인한 사람이고 승인하거나 반려할 수 없다. 내용은 고치지 않고, 틀리면 본인이 거두고 새로 올린다.
 * 잠그는 순서: 정산 달 → 요청 → 차이 건 → 원장.
 */
@Service
public class AdjustmentService {

    public static final String MENU = "SCM_SETTLEMENT_ADJUSTMENT";
    /**
     * 사람이 바로 올리는 유형. 나머지는 근거가 되는 업무(차지백, 배송 사고, 운송 손실 청구, 부대비, 제휴 지급, 창고 매각)가 제 합계와 함께 넣어야 하므로 여기서 받지 않는다.
     * 받으면 그 업무의 합계와 원장이 어긋난다. 정정도 같은 까닭으로 이 유형만 받는다
     */
    static final List<String> MANUAL = List.of("REFUND_OVERPAYMENT_LOSS", "INVENTORY_VALUATION", "CLOSED_MONTH_ADJUSTMENT", "OTHER");
    private static final Set<String> STATUS = Set.of("REQUESTED", "APPROVED", "REJECTED", "WITHDRAWN");
    private static final int FILE_MAX = 10 * 1024 * 1024, FILES = 5;
    private static final long AMT_MAX = 999_999_999_999_999L;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final AdjustmentMapper mapper;
    private final AdjustmentLedger ledger;
    private final SettlementSource source;
    private final NamedLock names;
    private final MediaStorage storage;
    private final Clock clock;

    public AdjustmentService(AdjustmentMapper mapper, AdjustmentLedger ledger, SettlementSource source, NamedLock names, MediaStorage storage, Clock clock) {
        this.mapper = mapper;
        this.ledger = ledger;
        this.source = source;
        this.names = names;
        this.storage = storage;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- 조회

    @Transactional(readOnly = true)
    public Options options() {
        String ym = mapper.findOpenMonth();
        return new Options(ym == null ? null : dashed(ym), MANUAL, mapper.findAccounts());
    }

    @Transactional(readOnly = true)
    public Page list(String status, String ym, boolean mine, long adminId, List<String> permissions, int page, int size) {
        if (status != null && !STATUS.contains(status)) throw invalid("요청 상태가 맞지 않습니다.");
        String m = ym == null ? null : month(ym);
        Long who = mine ? adminId : null;
        int s = Math.clamp(size, 1, 100), p = Math.max(page, 1);
        List<View> items = mapper.find(status, m, who, s, Math.multiplyExact(p - 1, s));
        items.forEach(v -> v.actions = actions(v, adminId, permissions));
        return new Page(SettlementViews.DB, source.fakeVendorYn(), p, s, mapper.count(status, m, who), mapper.count("REQUESTED", null, null), items);
    }

    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)   // 합계와 목록이 같은 때의 것이 되게
    public LedgerPage ledger(String ym, String type, int page, int size) {
        String m = ym == null ? null : month(ym);
        int s = Math.clamp(size, 1, 100), p = Math.max(page, 1);
        return new LedgerPage(SettlementViews.DB, source.fakeVendorYn(), p, s, mapper.countLedger(m, type), mapper.sumLedger(m, type), mapper.findLedgers(m, type, s, Math.multiplyExact(p - 1, s)));
    }

    @Transactional(readOnly = true)
    public View one(long id, long adminId, List<String> permissions) {
        View v = mapper.findOne(id);
        if (v == null) throw missing();
        v.actions = actions(v, adminId, permissions);
        return v;
    }

    private static Map<String, String> actions(View v, long adminId, List<String> permissions) {
        boolean waiting = "REQUESTED".equals(v.adjustmentRequestStatusCd), mine = v.requestedByAdminUserId != null && v.requestedByAdminUserId == adminId;
        String done = waiting ? null : "이미 끝난 요청입니다.";
        Map<String, String> m = new LinkedHashMap<>();
        if (permissions.contains(MENU + ":APPROVE")) for (String k : List.of("approve", "reject")) m.put(k, done != null ? done : mine ? "내가 올린 요청은 다른 사람이 판단합니다." : null);
        if (permissions.contains(MENU + ":WRITE") && mine) m.put("withdraw", done);
        if (permissions.contains(MENU + ":WRITE") && "APPROVED".equals(v.adjustmentRequestStatusCd) && "N".equals(v.correctionYn) && MANUAL.contains(v.adjustmentTypeCd)) m.put("correct", null);
        return m;
    }

    // ---------------------------------------------------------------- 증빙

    /** 공개 주소로 열리지 않는 폴더에 둔다(LocalMediaWebConfig). 올린 사람의 폴더라 남이 올린 파일을 제 요청에 붙일 수 없다. @return 요청에 적을 이름 */
    public String upload(long adminId, byte[] bytes) {
        if (bytes == null || bytes.length == 0 || bytes.length > FILE_MAX) throw invalid("증빙은 10MB까지 올릴 수 있습니다.");
        String name = UUID.randomUUID() + "." + kind(bytes);
        storage.put(folder(adminId) + name, bytes);
        return name;
    }

    private static String kind(byte[] b) {
        String head = HexFormat.of().formatHex(b, 0, Math.min(8, b.length));
        if (head.startsWith("25504446")) return "pdf";
        if (head.equals("89504e470d0a1a0a")) return "png";
        if (head.startsWith("ffd8ff")) return "jpg";
        throw invalid("증빙은 PDF, PNG, JPG만 올릴 수 있습니다.");
    }

    private static String folder(long adminId) { return "settlement-evidence/" + adminId + "/"; }

    public record File(String name, byte[] bytes) {}

    /** @param no 1부터. 저장할 때 적은 지문과 다르면 주지 않는다 */
    public File evidence(long id, int no) {
        String json = mapper.findEvidence(id);
        List<Map<String, String>> files = json == null ? List.of() : JSON.readValue(json, new TypeReference<>() {});
        if (no < 1 || no > files.size()) throw missing();
        Map<String, String> f = files.get(no - 1);
        byte[] bytes = storage.read(f.get("path"));
        if (!sha256(bytes).equals(f.get("sha256"))) throw new IllegalStateException("증빙 파일이 저장할 때와 다름: 요청 " + id + " " + no + "번째");
        return new File("evidence-" + id + "-" + no + f.get("path").substring(f.get("path").lastIndexOf('.')), bytes);
    }

    private String evidenceJson(long adminId, List<String> names, LocalDateTime now) {
        if (names == null || names.isEmpty()) return null;
        if (names.size() > FILES) throw invalid("증빙은 " + FILES + "개까지 붙일 수 있습니다.");
        List<Map<String, String>> out = new ArrayList<>();
        for (String n : names) {
            if (n == null || !n.matches("[0-9a-f-]{36}\\.(pdf|png|jpg)")) throw invalid("올린 증빙이 아닙니다.");
            byte[] bytes;
            try {
                bytes = storage.read(folder(adminId) + n);
            } catch (RuntimeException e) {
                throw invalid("올린 증빙을 찾을 수 없습니다. 다시 올리세요.");
            }
            Map<String, String> f = new LinkedHashMap<>();
            f.put("path", folder(adminId) + n);
            f.put("sha256", sha256(bytes));
            f.put("uploadedByAdminUserId", String.valueOf(adminId));
            f.put("attachedAt", now.toString());
            out.add(f);
        }
        return JSON.writeValueAsString(out);
    }

    private static String sha256(byte[] b) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---------------------------------------------------------------- 요청

    /** @return 요청 번호. 같은 화면 키를 같은 내용으로 다시 보내면 처음 요청 */
    @Transactional
    public long request(long adminId, Input in) {
        if (in.requestKey() == null) throw invalid("요청 키가 없습니다.");
        if (!MANUAL.contains(String.valueOf(in.adjustmentTypeCd()))) throw invalid("화면에서 바로 요청할 수 없는 유형입니다.");
        if (in.adjustmentAmt() == 0 || Math.abs(in.adjustmentAmt()) > AMT_MAX) throw invalid("금액을 확인하세요. 0원은 요청할 수 없습니다.");
        String reason = text(in.reasonCn(), "사유");
        LocalDateTime now = LocalDateTime.now(clock);
        if (in.occurredAt() == null || in.occurredAt().isAfter(now)) throw invalid("발생 일시는 지금보다 앞이어야 합니다.");
        if (mapper.findAccounts().stream().noneMatch(a -> a.accountCd.equals(in.accountCd()))) throw invalid("없는 계정입니다.");
        String original = month(in.originalYm());
        if (in.reconciliationDifferenceId() == null && (in.evidenceFiles() == null || in.evidenceFiles().isEmpty())) throw invalid("차이 건에서 온 것이 아니면 증빙이 필요합니다.");

        String open = ledger.openMonth();
        names.lock(List.of("SETTLEMENT_ADJ_KEY:" + in.requestKey()));
        Request r = new Request();
        r.adjustmentTypeCd = in.adjustmentTypeCd();
        r.adjustmentAmt = in.adjustmentAmt();
        r.originalYm = original;
        r.accountCd = in.accountCd();
        r.counterAccountCd = ledger.counter(r.adjustmentTypeCd, r.accountCd, in.counterAccountCd());
        r.reconciliationDifferenceId = in.reconciliationDifferenceId();
        r.occurredAt = in.occurredAt();
        r.reasonCn = reason;
        r.requestedByAdminUserId = adminId;
        r.ledgerKeyVal = in.reconciliationDifferenceId() == null ? "MANUAL:" + in.requestKey() : "DIFFERENCE:" + in.reconciliationDifferenceId();
        if (original.compareTo(open) > 0 || ("CLOSED_MONTH_ADJUSTMENT".equals(r.adjustmentTypeCd) && original.equals(open)))
            throw invalid("원래 연월은 지금 열린 달(" + dashed(open) + ")보다 " + ("CLOSED_MONTH_ADJUSTMENT".equals(r.adjustmentTypeCd) ? "앞이어야" : "늦지 않아야") + " 합니다.");
        if (r.reconciliationDifferenceId != null && mapper.lockOpenDifference(r.reconciliationDifferenceId) == null)
            throw new BusinessException(ErrorCode.SETTLEMENT_STATE, "이미 끝났거나 없는 차이 건입니다.");
        Request before = mapper.findRequestByKey(r.ledgerKeyVal);   // 차이 건이나 키를 잠근 뒤에 본다
        if (before != null && same(before, r) && (r.reconciliationDifferenceId == null || "REQUESTED".equals(before.adjustmentRequestStatusCd))) return before.adjustmentRequestId;
        if (before != null && r.reconciliationDifferenceId == null) throw new BusinessException(ErrorCode.SETTLEMENT_STATE, "같은 요청 키로 다른 내용을 보냈습니다.");
        r.evidenceJson = evidenceJson(adminId, in.evidenceFiles(), now);
        return save(r, open, now);
    }

    /** 승인된 줄을 반대 금액으로 되돌리는 요청. 유형, 계정, 원래 달은 원래 줄을 따른다. 바르게 다시 넣을 것이 있으면 새 요청을 따로 올린다 */
    @Transactional
    public long requestCorrection(long adminId, long requestId, String reasonCn) {
        String reason = text(reasonCn, "사유");
        String open = ledger.openMonth();
        Request q = mapper.lockRequest(requestId);
        View v = mapper.findOne(requestId);
        if (q == null || v == null) throw missing();
        if (v.adjustmentLedgerId == null) throw new BusinessException(ErrorCode.SETTLEMENT_STATE, "승인된 요청만 정정할 수 있습니다.");
        Ledger o = mapper.findLedger(v.adjustmentLedgerId);
        if ("Y".equals(o.correctionYn) || !MANUAL.contains(o.adjustmentTypeCd)) throw new BusinessException(ErrorCode.SETTLEMENT_STATE, "여기서 정정할 수 없는 줄입니다.");
        if (mapper.countCorrections(o.adjustmentLedgerId) > 0) throw new BusinessException(ErrorCode.SETTLEMENT_STATE, "이미 정정한 줄입니다.");
        Request r = new Request();
        r.adjustmentTypeCd = o.adjustmentTypeCd;
        r.adjustmentAmt = Math.negateExact(o.adjustmentAmt);
        r.originalYm = o.originalYm;
        r.accountCd = o.accountCd;
        r.counterAccountCd = o.counterAccountCd;
        r.correctionYn = "Y";
        r.originalAdjustmentLedgerId = o.adjustmentLedgerId;
        r.occurredAt = o.occurredAt;
        r.reasonCn = reason;
        r.requestedByAdminUserId = adminId;
        r.ledgerKeyVal = "CORRECTION:" + o.adjustmentLedgerId;
        return save(r, open, LocalDateTime.now(clock));
    }

    private long save(Request r, String open, LocalDateTime now) {
        if (mapper.countLive(r.ledgerKeyVal) > 0) throw new BusinessException(ErrorCode.SETTLEMENT_STATE, "같은 일의 요청이 이미 있습니다.");
        r.adjustmentYm = open;
        r.requestedAt = now;
        String prefix = "AR" + now.format(DateTimeFormatter.ofPattern("yyMM")) + "-";
        names.lock(List.of("SETTLEMENT_ADJ_NO:" + prefix));
        String last = mapper.findLastNo(prefix);
        int next = last == null ? 1 : Integer.parseInt(last.substring(7)) + 1;
        if (next > 9999) throw new BusinessException(ErrorCode.SETTLEMENT_STATE, "이 달의 조정 요청 번호를 다 썼습니다.");
        r.adjustmentRequestNo = prefix + String.format("%04d", next);
        mapper.insertRequest(r);
        return r.adjustmentRequestId;
    }

    private static boolean same(Request a, Request b) {
        return Objects.equals(a.requestedByAdminUserId, b.requestedByAdminUserId) && a.adjustmentTypeCd.equals(b.adjustmentTypeCd) && a.adjustmentAmt == b.adjustmentAmt && a.originalYm.equals(b.originalYm)
                && a.accountCd.equals(b.accountCd) && Objects.equals(a.counterAccountCd, b.counterAccountCd) && a.reasonCn.equals(b.reasonCn) && Objects.equals(a.reconciliationDifferenceId, b.reconciliationDifferenceId);
    }

    // ---------------------------------------------------------------- 판단

    /** @return 만든 원장 줄. 요청할 때의 달이 닫혔으면 승인하지 않는다. 다른 달로 슬쩍 옮기지 않기 위해서다 */
    @Transactional
    public long approve(long id, long adminId, long rowVer, String reason) {
        View v = mapper.findOne(id);
        if (v == null) throw missing();
        ledger.requireOpen(month(v.adjustmentYm));
        Request r = waiting(id, rowVer);
        byOther(r, adminId);
        if (r.reconciliationDifferenceId != null && mapper.lockOpenDifference(r.reconciliationDifferenceId) == null)
            throw new BusinessException(ErrorCode.SETTLEMENT_STATE, "그사이 다른 방법으로 처리한 차이 건입니다. 반려하세요.");
        LocalDateTime now = LocalDateTime.now(clock);
        Ledger l = new Ledger();
        l.ledgerKeyVal = r.ledgerKeyVal;
        l.adjustmentTypeCd = r.adjustmentTypeCd;
        l.adjustmentAmt = r.adjustmentAmt;
        l.adjustmentYm = r.adjustmentYm;
        l.originalYm = r.originalYm;
        l.accountCd = r.accountCd;
        l.counterAccountCd = r.counterAccountCd;
        l.correctionYn = r.correctionYn;
        l.originalAdjustmentLedgerId = r.originalAdjustmentLedgerId;
        l.reconciliationDifferenceId = r.reconciliationDifferenceId;
        l.reasonCn = r.reasonCn;
        l.occurredAt = r.occurredAt;
        l.requestedByAdminUserId = r.requestedByAdminUserId;
        l.approvedByAdminUserId = adminId;
        l.approvedAt = now;
        r.adjustmentLedgerId = ledger.post(l);
        decide(r, "APPROVED", adminId, optional(reason), now);
        return r.adjustmentLedgerId;
    }

    @Transactional
    public void reject(long id, long adminId, long rowVer, String reason) {
        String why = text(reason, "반려 사유");
        Request r = waiting(id, rowVer);
        byOther(r, adminId);
        decide(r, "REJECTED", adminId, why, LocalDateTime.now(clock));
    }

    @Transactional
    public void withdraw(long id, long adminId, long rowVer, String reason) {
        String why = text(reason, "거두는 사유");
        Request r = waiting(id, rowVer);
        if (r.requestedByAdminUserId == null || r.requestedByAdminUserId != adminId) throw new BusinessException(ErrorCode.SETTLEMENT_STATE, "내가 올린 요청만 거둘 수 있습니다.");
        decide(r, "WITHDRAWN", adminId, why, LocalDateTime.now(clock));
    }

    private Request waiting(long id, long rowVer) {
        Request r = mapper.lockRequest(id);
        if (r == null) throw missing();
        RowVersions.requireUpdated(r.rowVer == rowVer ? 1 : 0, "SCM_SETTLEMENT_ADJUSTMENT_REQUEST", id);
        if (!"REQUESTED".equals(r.adjustmentRequestStatusCd)) throw new BusinessException(ErrorCode.SETTLEMENT_STATE, "이미 끝난 요청입니다.");
        return r;
    }

    private static void byOther(Request r, long adminId) {
        if (r.requestedByAdminUserId != null && r.requestedByAdminUserId == adminId) throw new BusinessException(ErrorCode.SETTLEMENT_STATE, "내가 올린 요청은 다른 사람이 판단합니다.");
    }

    private void decide(Request r, String status, long adminId, String reason, LocalDateTime now) {
        r.adjustmentRequestStatusCd = status;
        r.decidedByAdminUserId = adminId;
        r.decidedAt = now;
        r.decisionReasonCn = reason;
        RowVersions.requireUpdated(mapper.decide(r), "SCM_SETTLEMENT_ADJUSTMENT_REQUEST", r.adjustmentRequestId);
    }

    // ----------------------------------------------------------------

    static String month(String ym) {
        try {
            YearMonth m = YearMonth.parse(String.valueOf(ym));
            return String.format("%04d%02d", m.getYear(), m.getMonthValue());
        } catch (DateTimeException e) {
            throw invalid("연월은 2026-11처럼 적습니다.");
        }
    }

    static String dashed(String ym) { return ym.substring(0, 4) + "-" + ym.substring(4); }

    private static String text(String s, String what) {
        String t = optional(s);
        if (t == null) throw invalid(what + "를 적으세요.");
        return t;
    }

    private static String optional(String s) {
        if (s == null || s.isBlank()) return null;
        if (s.strip().length() > 334) throw invalid("334자까지 적을 수 있습니다.");
        return s.strip();
    }

    private static BusinessException invalid(String m) { return new BusinessException(ErrorCode.SETTLEMENT_INVALID, m); }

    private static BusinessException missing() { return new BusinessException(ErrorCode.SETTLEMENT_NOT_FOUND, "없는 조정 요청입니다."); }
}
