package com.shop.payable.service;

import com.shop.admin.service.ActionLogWriter;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.actor.ActorType;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.crypto.Hasher;
import com.shop.common.crypto.ProofSigner;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.payable.domain.SupplierBankAccountRow;
import com.shop.payable.domain.SupplierPaymentRow;
import com.shop.payable.mapper.SupplierBankAccountMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 승인한 협력사 계좌와 지급이 뒤에 바뀌면 송금 전에 멈춘다 (WC-457 A, 확정_계좌위변조확인.md).
 * <p>계좌와 지급에 일이 생길 때마다 관리자 작업 로그의 참고 JSON에 비밀키로 만든 확인 값을 한 줄 남긴다. 업무와 같은 트랜잭션이다.
 * 줄마다 순번과 앞 줄의 값을 함께 넣어, 줄을 지우거나 끼워 넣으면 이어지지 않는다. 서버의 DB 계정은 이 로그에 넣고 읽기만 할 수 있다.
 * <p>지금 행으로 다시 만든 값이 승인 때와 다르거나, 줄이 없거나, 이어지지 않으면 409로 막는다. 어느 칸이 다른지는 어디에도 적지 않는다.
 * 부르는 쪽이 계좌 행(공유 이상)과 지급 행을 잠근 채여야 한다. 계좌, 로그, 지급을 모두 옛 상태로 되돌린 것은 DB만으로 찾지 못한다: 서버 로그에 한 줄씩 남겨 조사할 때 견준다.
 */
@Component
public class AccountProof {

    static final String ACCOUNT = "SCM_SUPPLIER_BANK_ACCOUNT", PAYMENT = "SCM_SUPPLIER_PAYMENT";
    static final String BLOCKED = "승인한 계좌와 다릅니다. 다시 확인하고 승인받아야 합니다";
    private static final Logger log = LoggerFactory.getLogger(AccountProof.class);
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Set<String> FROM_ROW = Set.of("ACCOUNT_APPROVED", "PAYMENT_REQUESTED", "PAYMENT_APPROVED", "PAYMENT_STARTED");

    private final SupplierBankAccountMapper mapper;
    private final ProofSigner signer;
    private final FieldCipher cipher;
    private final Hasher hasher;
    private final ActionLogWriter actionLog;
    private final Clock clock;

    public AccountProof(SupplierBankAccountMapper mapper, ProofSigner signer, FieldCipher cipher, Hasher hasher, ActionLogWriter actionLog, Clock clock) {
        this.mapper = mapper;
        this.signer = signer;
        this.cipher = cipher;
        this.hasher = hasher;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    /** 확인을 마친 계좌. mac은 지급의 기록에 함께 넣어 지급이 어느 승인을 가리키는지 묶는다 */
    public record Account(long id, int ver, String mac) {}

    /** @param why 막는 까닭. 맞으면 null. 로그에만 남기고 화면에는 주지 않는다 */
    record Result(String why, String mac) {}

    private record Entry(String kind, Integer seq, String keyVer, String prev, String mac, String at) {}

    // ---------------------------------------------------------------- 적기

    void requireReady() { signer.requireReady(); }

    boolean ready() { return signer.ready(); }

    /** 계좌 승인. 계좌번호는 암호문을 풀어 쓴다 */
    void accountApproved(SupplierBankAccountRow a, long adminUserId) {
        signer.requireReady();
        String no = plainNumber(a);
        if (no == null) throw new IllegalStateException("계좌 암호문이 맞지 않음: " + a.supplierBankAccountId);
        append(ACCOUNT, a.supplierBankAccountId, a.accountVer, "ACCOUNT_APPROVED", accountFields(a, no), adminUserId);
    }

    /** 사용 중지, 종료. 키가 없어도 멈추는 일은 되어야 하므로, 그때는 확인할 수 없는 줄을 남겨 되살리지 못하게 한다 */
    void accountClosed(SupplierBankAccountRow a) { append(ACCOUNT, a.supplierBankAccountId, a.accountVer, "ACCOUNT_" + a.supplierBankAccountStatusCd, List.of(), actor(a.approvedByAdminUserId)); }

    void paymentRequested(SupplierPaymentRow p, Account a) {
        signer.requireReady();
        append(PAYMENT, p.supplierPaymentId, a.ver(), "PAYMENT_REQUESTED", paymentFields(p, a, "PAYMENT_REQUESTED"), p.requestedByAdminUserId);
    }

    void paymentApproved(SupplierPaymentRow p, Account a) {
        signer.requireReady();
        append(PAYMENT, p.supplierPaymentId, a.ver(), "PAYMENT_APPROVED", paymentFields(p, a, "PAYMENT_APPROVED"), p.approvedByAdminUserId);
    }

    /** 송금 시작. 이체 참조 번호까지 넣어, 송금 중에 번호나 계좌가 바뀌면 매일 확인이 찾는다 */
    void paymentStarted(SupplierPaymentRow p, Account a, long adminUserId) {
        signer.requireReady();
        append(PAYMENT, p.supplierPaymentId, a.ver(), "PAYMENT_STARTED", paymentFields(p, a, "PAYMENT_STARTED"), adminUserId);
    }

    /** 돌려보냄, 취소. 끝난 승인을 DB에서 되살려도 마지막 줄이 승인이 아니라 막힌다 */
    void paymentMoved(SupplierPaymentRow p, String kind) {
        if (p.supplierBankAccountId != null) append(PAYMENT, p.supplierPaymentId, null, kind, List.of(), actor(p.requestedByAdminUserId));
    }

    private void append(String table, long id, Integer ver, String kind, List<?> fields, long adminUserId) {
        List<Entry> es = entries(table, id);
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        int seq = es.stream().mapToInt(e -> e.seq() == null ? 0 : e.seq()).max().orElse(0) + 1;
        String prev = es.isEmpty() ? null : es.getLast().mac(), v = signer.ready() ? signer.version() : null;
        Entry e = new Entry(kind, seq, v, prev, null, now.toString());
        String mac = v == null ? null : mac(e, table, id, fields);
        ObjectNode n = JSON.createObjectNode();
        n.putObject("proof").put("kind", kind).put("seq", seq).put("keyVer", v).put("prev", prev).put("at", e.at()).put("mac", mac);
        actionLog.writeWithReasonTogether(adminUserId, "STATUS_CHANGE", ACCOUNT.equals(table) ? "SCM_SUPPLIER" : "SCM_SUPPLIER_PAYMENT", null, JSON.writeValueAsString(n), null, now, table, id);
        log.info("확인 값 적음 {} id={} ver={} {} seq={} mac={}", table, id, ver, kind, seq, mac == null ? "키 없음" : mac.substring(0, 8));
    }

    // ---------------------------------------------------------------- 견주기

    /** 승인 상태인 계좌가 승인한 그대로인지. 아니면 막고, 막은 사실은 따로 커밋해 남긴다 */
    Account requireAccount(SupplierBankAccountRow a) {
        signer.requireReady();
        Result r = checkAccount(a);
        if (r.why() != null) throw blocked(ACCOUNT, a.supplierBankAccountId, r.why());
        return new Account(a.supplierBankAccountId, a.accountVer, r.mac());
    }

    /** @param last 마지막 줄이어야 하는 것. 승인하기 전에는 PAYMENT_REQUESTED, 송금하기 전에는 PAYMENT_APPROVED */
    void requirePayment(SupplierPaymentRow p, Account a, String last) {
        signer.requireReady();
        String why = checkPayment(p, a, last);
        if (why != null) throw blocked(PAYMENT, p.supplierPaymentId, why);
    }

    Result checkAccount(SupplierBankAccountRow a) {
        List<Entry> es = entries(ACCOUNT, a.supplierBankAccountId);
        String why = chain(es, ACCOUNT, a.supplierBankAccountId);
        if (why != null) return new Result(why, null);
        if (!"ACCOUNT_APPROVED".equals(es.getLast().kind())) return new Result("마지막 기록이 승인이 아님", null);
        Result r = approval(a, es.getLast());
        return r.why() == null && mapper.countLaterApproved(a) > 0 ? new Result("더 새로운 버전이 승인된 적이 있음", null) : r;
    }

    private Result approval(SupplierBankAccountRow a, Entry e) {
        String no = plainNumber(a);
        if (no == null) return new Result("암호문, 해시, 가린 번호가 서로 맞지 않음", null);
        String mac = mac(e, ACCOUNT, a.supplierBankAccountId, accountFields(a, no));
        return ProofSigner.same(mac, e.mac()) ? new Result(null, mac) : new Result("승인한 값과 다름", null);
    }

    /** 송금 중인 지급의 계좌. 그사이 멈추거나 끝났을 수 있으므로 상태는 보지 않고 승인한 때의 값과 같은지만 본다 */
    Result checkApproval(SupplierBankAccountRow a) {
        List<Entry> es = entries(ACCOUNT, a.supplierBankAccountId);
        String why = chain(es, ACCOUNT, a.supplierBankAccountId);
        if (why != null) return new Result(why, null);
        return "ACCOUNT_APPROVED".equals(es.getFirst().kind()) ? approval(a, es.getFirst()) : new Result("승인 기록이 없음", null);
    }

    /** 요청하거나 승인한 뒤 이 지급의 행이나 기록이 바뀌었나. 계좌가 멈춘 것은 바뀐 것이 아니다 */
    boolean tampered(SupplierPaymentRow p) {
        if (!signer.ready() || p.supplierBankAccountId == null) return false;
        List<Entry> of = entries(ACCOUNT, p.supplierBankAccountId);
        SupplierBankAccountRow a = mapper.find(p.supplierBankAccountId);
        return of.isEmpty() || checkPayment(p, new Account(a.supplierBankAccountId, a.accountVer, of.getFirst().mac()), "PAYMENT_" + p.supplierPaymentStatusCd) != null;
    }

    String checkPayment(SupplierPaymentRow p, Account a, String last) {
        List<Entry> es = entries(PAYMENT, p.supplierPaymentId);
        String why = chain(es, PAYMENT, p.supplierPaymentId);
        if (why != null) return why;
        List<String> steps = List.of("PAYMENT_REQUESTED", "PAYMENT_APPROVED", "PAYMENT_STARTED");
        int n = steps.indexOf(last) + 1;   // 끝에서 n줄이 요청, 승인, 송금 시작이어야 한다
        if (es.size() < n) return "요청이나 승인 기록이 없음";
        for (int i = 0; i < n; i++) {
            Entry e = es.get(es.size() - n + i);
            if (!steps.get(i).equals(e.kind())) return "마지막 기록이 지급의 상태와 다름";
            if (!ProofSigner.same(mac(e, PAYMENT, p.supplierPaymentId, paymentFields(p, a, e.kind())), e.mac())) return "요청하거나 승인한 값과 다름";
        }
        return null;
    }

    /** 기록이 있고, 순번이 1부터 빠짐없고, 앞 기록의 값으로 이어지고, 키를 아는지. 행의 값이 들어가지 않는 줄은 여기서 값까지 본다 */
    private String chain(List<Entry> es, String table, long id) {
        if (es.isEmpty()) return "기록이 없음";
        String prev = null;
        for (int i = 0; i < es.size(); i++) {
            Entry e = es.get(i);
            if (e.kind() == null || e.seq() == null || e.seq() != i + 1 || e.at() == null) return "순번이 이어지지 않음";
            if (!java.util.Objects.equals(prev, e.prev())) return "앞 기록과 이어지지 않음";
            if (!signer.knows(e.keyVer())) return "키 버전을 모름";
            if (e.mac() == null || !FROM_ROW.contains(e.kind()) && !ProofSigner.same(mac(e, table, id, List.of()), e.mac())) return "기록의 값이 틀림";
            prev = e.mac();
        }
        return null;
    }

    private BusinessException blocked(String table, long id, String why) {
        log.warn("확인 값이 달라 지급을 막음 {} id={}: {}", table, id, why);
        actionLog.writeFailed(actor(null), "STATUS_CHANGE", "SCM_SUPPLIER_PAYMENT", JSON.writeValueAsString(JSON.createObjectNode().put("작업", "승인한 계좌와 달라 지급을 막음").put("까닭", why)), LocalDateTime.now(clock), table, id);
        return new BusinessException(ErrorCode.SUPPLIER_ACCOUNT_PROOF_MISMATCH, BLOCKED);
    }

    // ---------------------------------------------------------------- 도우미

    private List<Entry> entries(String table, long id) {
        List<Entry> out = new ArrayList<>();
        for (String s : mapper.findProofs(table, id)) {
            JsonNode n = JSON.readTree(s);
            JsonNode seq = n.get("seq");
            out.add(new Entry(text(n, "kind"), seq == null || !seq.isInt() ? null : seq.asInt(), text(n, "keyVer"), text(n, "prev"), text(n, "mac"), text(n, "at")));
        }
        return out;
    }

    private static String text(JsonNode n, String k) {
        JsonNode v = n.get(k);
        return v == null || !v.isString() ? null : v.asString();
    }

    private String mac(Entry e, String table, long id, List<?> fields) {
        List<Object> all = new ArrayList<>(java.util.Arrays.asList(e.kind(), e.seq(), e.keyVer(), e.prev(), table, id, e.at()));
        all.addAll(fields);
        return signer.sign(e.keyVer(), all);
    }

    private static List<?> accountFields(SupplierBankAccountRow a, String no) {
        return java.util.Arrays.asList(a.supplierVendorId, a.accountSn, a.accountVer, a.currencyCd, a.bankCd, a.bankIdentifierCd, no, a.accountHolderNm, a.verifiedByAdminUserId, a.approvedByAdminUserId, a.approvedAt);
    }

    /** 이체 참조 번호는 송금을 시작할 때 생긴다. 그 전의 기록에는 비어 있는 것으로 들어간다 */
    private static List<?> paymentFields(SupplierPaymentRow p, Account a, String kind) {
        boolean asked = "PAYMENT_REQUESTED".equals(kind);
        return java.util.Arrays.asList(p.supplierPaymentNo, p.supplierVendorId, "PAYMENT_STARTED".equals(kind) ? p.transferReferenceNo : null, plain(p.paymentForeignAmt), p.currencyCd, a.id(), a.ver(), a.mac(),
                p.requestedByAdminUserId, p.requestedAt, asked ? null : p.approvedByAdminUserId, asked ? null : p.approvedAt);
    }

    private static String plain(BigDecimal v) { return v == null ? null : v.stripTrailingZeros().toPlainString(); }

    /** 이 협력사, 이 계좌, 이 버전의 암호문이고 해시 칸, 가린 번호와도 맞을 때만 번호를 준다. 아니면 null */
    private String plainNumber(SupplierBankAccountRow a) {
        try {
            String plain = cipher.decryptToString(a.accountNumberEnc), p = SupplierBankAccountService.prefix(a);
            if (!plain.startsWith(p)) return null;
            String no = plain.substring(p.length());
            // 화면이 사람에게 보이는 번호는 가린 값뿐이다. 이것만 바뀌어도 은행에서 틀린 끝자리를 보게 되므로 함께 견준다 (23번)
            return MessageDigest.isEqual(hasher.hmac(a.hashKeyVer, no), a.accountNumberHash) && SupplierBankAccountService.mask(no).equals(a.maskedAccountNo) ? no : null;
        } catch (RuntimeException e) {   // 암호문이 고쳐졌으면 복호화가 실패한다
            return null;
        }
    }

    private static long actor(Long otherwise) {
        Actor a = ActorContext.current();
        if (a.type() == ActorType.ADMIN) return Long.parseLong(a.id());
        return otherwise == null ? 0 : otherwise;
    }
}
