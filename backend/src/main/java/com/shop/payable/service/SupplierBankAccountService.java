package com.shop.payable.service;

import com.shop.admin.domain.ActionLogRow;
import com.shop.admin.mapper.AdminMapper;
import com.shop.common.code.CodeCache;
import com.shop.common.code.PolicyKey;
import com.shop.common.code.PolicyValues;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.crypto.Hasher;
import com.shop.common.history.StatusHistory;
import com.shop.common.persistence.NamedLock;
import com.shop.common.persistence.RowVersions;
import com.shop.common.web.BusinessException;
import com.shop.common.web.CamelRows;
import com.shop.common.web.ErrorCode;
import com.shop.payable.domain.SupplierBankAccountRow;
import com.shop.payable.mapper.SupplierBankAccountMapper;
import com.shop.sourcing.mapper.SourcingMapper;
import com.shop.sourcing.service.SupplierService.Contact;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.security.MessageDigest;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 협력사 지급 계좌 (4차, WC-428 C). 등록, 확인, 승인을 서로 다른 세 사람이 각각 한다.
 * 확인은 협력사가 불러 준 번호를 다시 넣어 등록한 번호와 같은지 보는 것이고, 등록한 번호는 화면에 보이지 않는다. 번호 원문을 다시 보는 기능은 없다.
 */
@Service
public class SupplierBankAccountService {

    /** accountSn이 비었으면 새 계좌, 있으면 그 계좌의 다음 버전 */
    public record AccountForm(Long supplierVendorId, Integer accountSn, String currencyCd, String bankCd, String bankIdentifierCd, String accountNumber, String accountHolderNm,
                              String accountHolderDifferenceReasonCn, LocalDateTime changeRequestedAt, String changeReasonCn) {
        /** 로그에 번호와 이름이 남지 않게 */
        @Override public String toString() { return "AccountForm[supplierVendorId=" + supplierVendorId + ", accountSn=" + accountSn + "]"; }
    }

    /** contactIndex는 저장된 담당자의 순서(0부터). 계약서와 공공 등록 정보는 연락처와 그것을 확인한 시각을 직접 넣는다 */
    public record VerifyForm(String heardAccountNumber, String verificationMethodCd, String verificationContactSourceCd, Integer contactIndex, String contactNo, LocalDateTime contactConfirmedAt,
                             String verificationResultCn) {
        @Override public String toString() { return "VerifyForm[" + verificationMethodCd + ", " + verificationContactSourceCd + "]"; }
    }

    /** matched가 거짓이면 번호가 달랐다. 실패 기록은 이미 저장됐다 */
    public record Verified(boolean matched, int triesLeft) {}

    static final int MAX_MISMATCH = 5;
    private static final String TABLE = "SCM_SUPPLIER_BANK_ACCOUNT", STATUS = "SUPPLIER_BANK_ACCOUNT_STATUS_CD";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final SupplierBankAccountMapper mapper;
    private final SourcingMapper suppliers;
    private final AdminMapper admins;
    private final FieldCipher cipher;
    private final Hasher hasher;
    private final CodeCache codes;
    private final PolicyValues policy;
    private final StatusHistory statusHistory;
    private final NamedLock names;
    private final AccountProof proof;
    private final AccountProofCheckRules proofs;
    private final Clock clock;

    public SupplierBankAccountService(SupplierBankAccountMapper mapper, SourcingMapper suppliers, AdminMapper admins, FieldCipher cipher, Hasher hasher, CodeCache codes, PolicyValues policy,
                                      StatusHistory statusHistory, NamedLock names, AccountProof proof, AccountProofCheckRules proofs, Clock clock) {
        this.mapper = mapper;
        this.suppliers = suppliers;
        this.admins = admins;
        this.cipher = cipher;
        this.hasher = hasher;
        this.codes = codes;
        this.policy = policy;
        this.statusHistory = statusHistory;
        this.names = names;
        this.proof = proof;
        this.proofs = proofs;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- 등록

    @Transactional
    public long register(long adminUserId, AccountForm f) {
        if (f == null || f.supplierVendorId() == null) throw invalid("협력사를 골라 주세요.");
        String no = normalize(f.accountNumber());
        if (!SyntheticAccounts.contains(no)) throw invalid("미리 정한 시연용 계좌번호만 등록할 수 있습니다.");
        boolean won = "KRW".equals(f.currencyCd());
        if (!won && !Set.of("USD", "CNY", "VND", "EUR", "JPY").contains(String.valueOf(f.currencyCd()))) throw invalid("통화를 골라 주세요.");
        if ((f.bankCd() == null) == (f.bankIdentifierCd() == null)) throw invalid("국내 은행과 해외 은행 가운데 하나만 넣어 주세요.");
        if (f.bankCd() != null && !codes.selectable("BANK", f.bankCd())) throw invalid("은행을 골라 주세요.");
        if (won && f.bankCd() == null) throw invalid("원화 계좌는 국내 은행을 골라 주세요.");
        if (f.bankIdentifierCd() != null && !f.bankIdentifierCd().matches("[A-Z0-9]{8}([A-Z0-9]{3})?")) throw invalid("해외 은행 코드(SWIFT)는 영문 대문자와 숫자 8자리나 11자리입니다.");
        LocalDateTime now = now();
        if (f.changeRequestedAt() == null || f.changeRequestedAt().isAfter(now)) throw invalid("협력사가 계좌를 알려 온 시각을 넣어 주세요.");
        String why = text(f.changeReasonCn(), "등록·변경 사유", 334), holder = text(f.accountHolderNm(), "예금주", 100);
        String different = f.accountHolderDifferenceReasonCn() == null || f.accountHolderDifferenceReasonCn().isBlank() ? null : text(f.accountHolderDifferenceReasonCn(), "예금주가 다른 까닭", 167);

        if (suppliers.shareSupplier(f.supplierVendorId()) == null) throw invalid("협력사가 없습니다.");
        Map<String, Object> s = mapper.findSupplier(f.supplierVendorId());
        if ("TERMINATED".equals(s.get("TRADE_STATUS_CD"))) throw conflict("거래를 끝낸 협력사입니다.");
        if (!squash(holder).equals(squash((String) s.get("VENDOR_NM"))) && different == null) throw invalid("예금주가 협력사 이름과 다릅니다. 까닭을 적어 주세요.");
        names.lock(List.of("SUPPLIER_ACCOUNT:" + f.supplierVendorId()));   // 같은 협력사의 순번과 버전이 겹치지 않게

        SupplierBankAccountRow a = new SupplierBankAccountRow();
        a.supplierVendorId = f.supplierVendorId();
        a.accountVer = 1;
        if (f.accountSn() == null) a.accountSn = mapper.nextSn(f.supplierVendorId());
        else {
            List<SupplierBankAccountRow> vs = mapper.lockVersions(f.supplierVendorId(), f.accountSn());
            if (vs.isEmpty()) throw notFound();
            if (vs.stream().anyMatch(v -> Set.of("REGISTERED", "VERIFIED").contains(v.supplierBankAccountStatusCd))) throw conflict("이 계좌에 아직 심사 중인 버전이 있습니다.");
            if (!vs.getFirst().currencyCd.equals(f.currencyCd())) throw invalid("같은 계좌의 새 버전은 통화가 같아야 합니다. 통화가 다르면 새 계좌로 등록하세요.");
            a.accountSn = f.accountSn();
            a.accountVer = vs.stream().mapToInt(v -> v.accountVer).max().orElseThrow() + 1;
        }
        a.currencyCd = f.currencyCd();
        a.bankCd = f.bankCd();
        a.bankIdentifierCd = f.bankIdentifierCd();
        a.accountNumberEnc = cipher.encrypt(prefix(a) + no);
        a.maskedAccountNo = mask(no);
        a.hashKeyVer = hasher.currentVersion();
        a.accountNumberHash = hasher.hmac(a.hashKeyVer, no);
        a.accountHolderNm = holder;
        a.accountHolderDifferenceReasonCn = different;
        a.supplierBankAccountStatusCd = "REGISTERED";
        a.changeRequestedAt = f.changeRequestedAt();
        a.changeReasonCn = why;
        a.registeredByAdminUserId = adminUserId;
        mapper.insert(a);
        statusHistory.record(TABLE, a.supplierBankAccountId, STATUS, null, "REGISTERED", "계좌 등록", now);
        return a.supplierBankAccountId;
    }

    // ---------------------------------------------------------------- 확인

    /**
     * 협력사가 불러 준 번호가 등록한 번호와 같으면 확인됨. 다르면 실패를 남기고 5번째에 반려한다.
     * 실패 기록과 반려가 되돌아가지 않게, 번호가 다를 때는 예외를 던지지 않고 결과로 돌려준다
     */
    @Transactional
    public Verified verify(long adminUserId, long id, long rowVer, VerifyForm f, String requestIp) {
        SupplierBankAccountRow a = lock(id, rowVer, "REGISTERED");
        if (a.registeredByAdminUserId == adminUserId) throw self("내가 등록한 계좌입니다. 다른 사람이 확인해야 합니다.");
        if (f == null || !Set.of("PHONE", "VISIT", "VIDEO_CALL").contains(String.valueOf(f.verificationMethodCd()))) throw invalid("확인 방법을 골라 주세요. 메일 답장은 확인이 아닙니다.");
        LocalDateTime now = now();
        String result = text(f.verificationResultCn(), "확인 내용", 334), contact;
        LocalDateTime confirmed;
        switch (String.valueOf(f.verificationContactSourceCd())) {
            case "SUPPLIER_CONTACT" -> {
                Map<String, Object> s = mapper.findSupplier(a.supplierVendorId);
                byte[] enc = (byte[]) s.get("CONTACT_JSON_ENC");
                List<Contact> cs = enc == null ? List.of() : List.of(JSON.readValue(cipher.decryptToString(enc), Contact[].class));
                if (f.contactIndex() == null || f.contactIndex() < 0 || f.contactIndex() >= cs.size()) throw invalid("전화한 담당자를 골라 주세요.");
                contact = cs.get(f.contactIndex()).phone();
                confirmed = time(s.get("CONTACT_CHANGED_AT"));
                int hold = policy.number(PolicyKey.SOURCING_SUPPLIER_CONTACT_HOLD_DAYS);
                if (confirmed.isAfter(a.changeRequestedAt.minusDays(hold)))
                    throw conflict("담당자 연락처가 계좌 변경 요청 전 " + hold + "일 안에 바뀌어 저장된 연락처를 쓸 수 없습니다. 계약서나 공공 등록 정보의 번호로 확인하세요.");
            }
            case "CONTRACT", "OFFICIAL_REGISTRY" -> {
                contact = f.contactNo();
                confirmed = f.contactConfirmedAt();
                if (confirmed == null || confirmed.isAfter(now)) throw invalid("그 연락처를 확인한 시각을 넣어 주세요.");
                if ("CONTRACT".equals(f.verificationContactSourceCd()) && !confirmed.isBefore(a.changeRequestedAt)) throw invalid("계약서의 연락처는 계좌 변경 요청보다 먼저 확인된 것이어야 합니다.");
            }
            default -> throw invalid("연락처를 어디서 찾았는지 골라 주세요. 변경 요청에 적힌 번호는 쓸 수 없습니다.");
        }
        if (contact == null || !contact.matches("[0-9+()\\- ]{7,20}")) throw invalid("전화번호를 확인해 주세요.");
        if (normalize(f.heardAccountNumber()).isEmpty()) throw invalid("협력사가 불러 준 계좌번호를 넣어 주세요.");

        if (!MessageDigest.isEqual(hasher.hmac(a.hashKeyVer, normalize(f.heardAccountNumber())), a.accountNumberHash)) {
            failed(adminUserId, id, requestIp, now);
            int left = MAX_MISMATCH - mapper.countMismatches(id);
            if (left <= 0) reject(a, "번호를 " + MAX_MISMATCH + "번 틀려 반려함", now);
            return new Verified(false, Math.max(0, left));
        }
        a.verificationMethodCd = f.verificationMethodCd();
        a.verificationContactSourceCd = f.verificationContactSourceCd();
        a.verificationContactConfirmedAt = confirmed;
        a.maskedVerificationContactNo = mask(contact.replaceAll("[^0-9]", ""));
        a.verifiedByAdminUserId = adminUserId;
        a.verifiedAt = now;
        a.verificationResultCn = result;
        move(a, "VERIFIED", "협력사가 불러 준 번호와 같음", now);
        return new Verified(true, MAX_MISMATCH);
    }

    // ---------------------------------------------------------------- 승인, 반려, 중지, 종료

    /** 앞 버전을 끝내고 새 버전을 쓰기 시작한다. 두 일시는 같은 값이라 겹치지도 비지도 않는다 */
    @Transactional
    public void approve(long adminUserId, long id, long rowVer) {
        proof.requireReady();
        SupplierBankAccountRow at = mapper.find(id);
        if (at == null) throw notFound();
        suppliers.shareSupplier(at.supplierVendorId);
        List<SupplierBankAccountRow> vs = mapper.lockVersions(at.supplierVendorId, at.accountSn);
        SupplierBankAccountRow a = check(vs, id, rowVer, "VERIFIED");
        if (a.registeredByAdminUserId == adminUserId || a.verifiedByAdminUserId == adminUserId) throw self("등록하거나 확인한 계좌입니다. 다른 사람이 승인해야 합니다.");
        requireBound(a);
        LocalDateTime now = now();
        for (SupplierBankAccountRow old : vs)
            if (Set.of("APPROVED", "SUSPENDED").contains(old.supplierBankAccountStatusCd)) end(old, "버전 " + a.accountVer + "로 바뀜", now);
        a.approvedByAdminUserId = adminUserId;
        a.approvedAt = now;
        a.applyStartAt = now;
        move(a, "APPROVED", "계좌 승인", now);
        proof.accountApproved(a, adminUserId);   // 이 값과 다르면 지급하지 않는다 (WC-457 A)
    }

    @Transactional
    public void reject(long id, long rowVer, String reason) {
        reject(lock(id, rowVer, "REGISTERED", "VERIFIED"), text(reason, "반려하는 까닭", 167), now());
    }

    /** 사기가 의심되면 바로 멈춘다. 다시 쓰려면 새 버전을 등록해 확인과 승인을 다시 받는다. 이 계좌로 요청하거나 승인한 지급은 승인과 송금이 막히고, 다른 계좌로 저절로 바뀌지 않는다 */
    @Transactional
    public void suspend(long id, long rowVer, String reason) {
        SupplierBankAccountRow a = lock(id, rowVer, "APPROVED");
        a.statusChangeReasonCn = text(reason, "멈추는 까닭", 167);
        move(a, "SUSPENDED", a.statusChangeReasonCn, now());
        proof.accountClosed(a);
    }

    @Transactional
    public void end(long id, long rowVer, String reason) {
        end(lock(id, rowVer, "APPROVED", "SUSPENDED"), text(reason, "끝내는 까닭", 167), now());
    }

    private void end(SupplierBankAccountRow a, String why, LocalDateTime now) {
        a.applyEndAt = now;
        a.statusChangeReasonCn = why;
        a.piiRetentionEndDt = now.toLocalDate().plusMonths(12);
        move(a, "ENDED", why, now);
        proof.accountClosed(a);
    }

    private void reject(SupplierBankAccountRow a, String why, LocalDateTime now) {
        a.statusChangeReasonCn = why;
        a.piiRetentionEndDt = now.toLocalDate().plusDays(30);
        move(a, "REJECTED", why, now);
    }

    // ---------------------------------------------------------------- 지급이 쓰는 것

    /**
     * 지급에 적을 계좌를 잡는다. 협력사와 통화가 같고 승인된 것만. 이 잠금은 커밋까지 남아 그사이 계좌를 멈추거나 바꾸지 못한다.
     *
     * @param accountId 비었으면 그 통화로 승인된 계좌가 하나일 때만 그것
     */
    AccountProof.Account use(long supplierId, String currencyCd, Long accountId) {
        if (accountId == null) {
            List<Long> ids = mapper.findApprovedIds(supplierId, currencyCd);
            if (ids.size() != 1) throw conflict(ids.isEmpty() ? "승인된 " + currencyCd + " 계좌가 없습니다. 계좌를 먼저 등록하고 확인과 승인을 받으세요." : "승인된 계좌가 여러 개입니다. 하나를 골라 주세요.");
            accountId = ids.getFirst();
        }
        SupplierBankAccountRow a = mapper.share(accountId);
        if (a == null || a.supplierVendorId != supplierId || !a.currencyCd.equals(currencyCd)) throw invalid("이 협력사의 " + currencyCd + " 계좌가 아닙니다.");
        if (!"APPROVED".equals(a.supplierBankAccountStatusCd)) throw conflict("지급에 적힌 계좌가 지금 승인된 계좌가 아닙니다. 지급을 돌려보내 새 계좌로 다시 요청하세요.");
        return proof.requireAccount(a);
    }

    /** 암호문이 이 협력사, 이 계좌, 이 버전의 것인지. 다른 행의 암호문이나 해시를 DB에서 옮겨 넣었으면 여기서 멈춘다 */
    private void requireBound(SupplierBankAccountRow a) {
        String plain = cipher.decryptToString(a.accountNumberEnc), p = prefix(a);
        if (!plain.startsWith(p) || !MessageDigest.isEqual(hasher.hmac(a.hashKeyVer, plain.substring(p.length())), a.accountNumberHash) || !mask(plain.substring(p.length())).equals(a.maskedAccountNo))
            throw conflict("계좌 정보가 등록할 때와 다릅니다. 이 계좌를 쓰지 말고 관리자에게 알려 주세요.");
    }

    // ---------------------------------------------------------------- 파기

    /** 끝난 뒤 12개월(반려는 30일)이 지났고 나갈 지급이 없는 계좌의 번호와 이름을 비운다. 한 건이 트랜잭션 하나 */
    public List<Long> purgeTargets(int limit) {
        LocalDateTime now = now();
        return mapper.findPurgeIds(now.toLocalDate(), now.minusMonths(12), limit);
    }

    @Transactional
    public boolean purge(long id) {
        SupplierBankAccountRow at = mapper.find(id);
        if (at == null) return false;
        SupplierBankAccountRow a = mapper.lockVersions(at.supplierVendorId, at.accountSn).stream().filter(v -> v.supplierBankAccountId == id).findFirst().orElseThrow();
        if (!purgeTargets(Integer.MAX_VALUE).contains(id)) return false;   // 잠근 뒤 다시 본다
        a.maskedVerificationContactNo = null;
        if (a.verificationResultCn != null) a.verificationResultCn = PURGED;
        if (a.statusChangeReasonCn != null) a.statusChangeReasonCn = PURGED;
        a.piiPurgedAt = now();
        RowVersions.requireUpdated(mapper.update(a), TABLE, a.supplierBankAccountId);
        mapper.purgeHistoryReasons(a);
        return true;
    }

    // ---------------------------------------------------------------- 조회

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(Long supplierId, String statusCd) {
        List<Map<String, Object>> all = CamelRows.all(mapper.findAccounts(supplierId, statusCd, null));
        all.forEach(this::proofFailed);
        return all;
    }

    /** proofFailed: 승인된 계좌가 승인한 때와 다르면 true. 어느 칸인지는 주지 않는다. 키가 없어 볼 수 없으면 null */
    private Map<String, Object> proofFailed(Map<String, Object> m) {
        m.put("proofFailed", "APPROVED".equals(m.get("supplierBankAccountStatusCd")) ? proofs.accountFailed(((Number) m.get("supplierBankAccountId")).longValue()) : Boolean.FALSE);
        return m;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> detail(long id) {
        return proofFailed(CamelRows.one(mapper.findAccounts(null, null, id).stream().findFirst().orElseThrow(SupplierBankAccountService::notFound)));
    }

    // ---------------------------------------------------------------- 도우미

    private void failed(long adminUserId, long id, String requestIp, LocalDateTime now) {
        ActionLogRow r = new ActionLogRow();
        r.loggedAt = now;
        r.adminUserId = adminUserId;
        r.actionTypeCd = "STATUS_CHANGE";
        r.screenFunctionCd = "SCM_SUPPLIER";
        r.targetTableNm = TABLE;
        r.targetRowId = id;
        r.requestIp = requestIp == null ? "-" : requestIp;
        r.resultCd = "FAILED";
        r.referenceJson = "{\"action\": \"협력사 계좌 확인\", \"reason\": \"번호가 다름\"}";   // 넣은 번호는 적지 않는다
        admins.insertActionLog(r);
    }

    private SupplierBankAccountRow lock(long id, long rowVer, String... allowed) {
        SupplierBankAccountRow at = mapper.find(id);
        if (at == null) throw notFound();
        suppliers.shareSupplier(at.supplierVendorId);
        return check(mapper.lockVersions(at.supplierVendorId, at.accountSn), id, rowVer, allowed);
    }

    private static SupplierBankAccountRow check(List<SupplierBankAccountRow> vs, long id, long rowVer, String... allowed) {
        SupplierBankAccountRow a = vs.stream().filter(v -> v.supplierBankAccountId == id).findFirst().orElseThrow(SupplierBankAccountService::notFound);
        if (a.rowVer != rowVer) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "다른 사람이 먼저 처리했습니다. 다시 열어 주세요.");
        if (!List.of(allowed).contains(a.supplierBankAccountStatusCd)) throw conflict("지금 상태에서 할 수 없습니다: " + a.supplierBankAccountStatusCd);
        return a;
    }

    private void move(SupplierBankAccountRow a, String to, String why, LocalDateTime now) {
        String from = a.supplierBankAccountStatusCd;
        a.supplierBankAccountStatusCd = to;
        RowVersions.requireUpdated(mapper.update(a), TABLE, a.supplierBankAccountId);
        statusHistory.record(TABLE, a.supplierBankAccountId, STATUS, from, to, why, now);
    }

    static String prefix(SupplierBankAccountRow a) { return a.supplierVendorId + ":" + a.accountSn + ":" + a.accountVer + "|"; }

    private static String normalize(String no) { return no == null ? "" : no.replaceAll("[\\s-]", "").toUpperCase(java.util.Locale.ROOT); }

    private static String squash(String nm) { return nm.replaceAll("\\s", "").toUpperCase(java.util.Locale.ROOT); }

    static String mask(String no) { return "*".repeat(Math.max(0, no.length() - 4)) + no.substring(Math.max(0, no.length() - 4)); }

    private static LocalDateTime time(Object v) { return v instanceof java.sql.Timestamp t ? t.toLocalDateTime() : (LocalDateTime) v; }

    /** 파기한 글 칸에 남기는 말. 비울 수 없는 칸(NOT NULL, 확인 칸 여섯이 함께 있어야 하는 CHECK)이라 덮어쓴다 */
    static final String PURGED = "(파기함)";
    private static final java.util.regex.Pattern DATE = java.util.regex.Pattern.compile("(?<![0-9][-./ ]?)20[0-9]{2}([-./])[0-9]{1,2}\\1[0-9]{1,2}(?![-./ ]?[0-9])");
    private static final java.util.regex.Pattern DIGITS = java.util.regex.Pattern.compile("\\p{Nd}(?:[\\s\\p{Punct}\\p{Pd}·]*\\p{Nd}){5,}");

    /**
     * 사유와 확인 내용에 계좌번호나 전화번호가 남지 않게 한다. 끊어 적거나 띄어 쓰거나 전각으로 적어도 숫자가 6개 이상 이어지면 받지 않는다.
     * 날짜 하나(2026-12-01)는 된다. 이름은 이 검사로 막지 못하므로 파기할 때 글 칸을 함께 덮는다
     */
    private static String text(String v, String label, int max) {
        String t = v == null ? "" : v.strip();
        if (t.isEmpty() || t.length() > max) throw invalid(label + "을(를) 1~" + max + "자로 적어 주세요.");
        String flat = java.text.Normalizer.normalize(t, java.text.Normalizer.Form.NFKC).replaceAll("\\p{Cf}", "");
        if (DIGITS.matcher(DATE.matcher(flat).replaceAll("날짜")).find()) throw invalid(label + "에 계좌번호나 전화번호를 적지 마세요.");
        return t;
    }

    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }

    private static BusinessException invalid(String m) { return new BusinessException(ErrorCode.SUPPLIER_BANK_ACCOUNT_INPUT_INVALID, m); }

    private static BusinessException conflict(String m) { return new BusinessException(ErrorCode.SUPPLIER_BANK_ACCOUNT_STATE_CONFLICT, m); }

    private static BusinessException self(String m) { return new BusinessException(ErrorCode.SUPPLIER_BANK_ACCOUNT_SELF_APPROVAL, m); }

    private static BusinessException notFound() { return new BusinessException(ErrorCode.SUPPLIER_BANK_ACCOUNT_NOT_FOUND, "계좌가 없습니다."); }
}
