package com.shop.settlement;

import com.shop.common.excel.ExcelForm;
import com.shop.common.excel.ExcelForm.Line;
import com.shop.common.excel.ExcelForm.RowError;
import com.shop.common.persistence.NamedLock;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.product.media.MediaStorage;
import com.shop.settlement.PgSettlementMapper.*;
import com.shop.settlement.ReconciliationRuns.Found;
import com.shop.settlement.ReconciliationRuns.Report;
import com.shop.settlement.ReconciliationRuns.Target;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;

/**
 * PG 정산 자료를 올려 건별 내역과 지급 합계를 만들고, 우리 결제·취소와 맞춘다 (WC-24 A, WC-25 C, WC-35 A).
 * <ul>
 *   <li>같은 파일은 한 번만 받는다. 고친 파일은 같은 기간으로 올리면 앞 파일을 대신한다. 앞 파일의 줄은 남지만 세지 않는다.</li>
 *   <li>틀린 줄이 하나라도 있으면 아무것도 저장하지 않는다.</li>
 *   <li>이미 통장 입금과 맞춘 지급일의 금액은 바꾸지 못한다.</li>
 *   <li>결제와 환불은 읽기만 한다. PG 파일에 있다고 우리 결제를 성공으로 바꾸지 않는다.</li>
 * </ul>
 */
@Service
public class PgSettlementService {

    private static final Logger log = LoggerFactory.getLogger(PgSettlementService.class);

    /** 우리가 정한 양식. 실제 PG 파일의 모양은 [확인 필요: PG 계약] */
    public static final List<String> HEADERS = List.of("거래 구분", "거래번호", "취소 거래번호", "상점 아이디", "거래 일시", "거래 금액", "수수료", "수수료 부가세", "지급 예정일", "결제 수단", "카드사", "간편결제사", "할부 개월",
            "무이자 분담금");
    static final String KIND = "PG_FEE";
    private static final int MAX_ROWS = 20_000, MAX_DAYS = 31;
    private static final Set<String> METHODS = Set.of("CARD", "ONE_CLICK", "EASY_PAY", "VIRTUAL_ACCOUNT", "ACCOUNT_TRANSFER", "MOBILE_PHONE", "GIFT_CERTIFICATE");
    private static final Set<String> CARDS = Set.of("SHINHAN", "SAMSUNG", "KB_KOOKMIN", "HYUNDAI", "LOTTE", "HANA", "WOORI", "BC", "NH_NONGHYUP", "OTHER");
    private static final Set<String> EASY = Set.of("NAVER_PAY", "KAKAO_PAY", "TOSS_PAY", "PAYCO", "SAMSUNG_PAY", "APPLE_PAY");
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final DateTimeFormatter AT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final PgSettlementMapper mapper;
    private final ReconciliationRuns runs;
    private final SettlementRules rules;
    private final SettlementSource source;
    private final NamedLock names;
    private final MediaStorage storage;
    private final Clock clock;
    private final TransactionTemplate tx;

    public PgSettlementService(PgSettlementMapper mapper, ReconciliationRuns runs, SettlementRules rules, SettlementSource source, NamedLock names, MediaStorage storage, Clock clock, PlatformTransactionManager tm) {
        this.mapper = mapper;
        this.runs = runs;
        this.rules = rules;
        this.source = source;
        this.names = names;
        this.storage = storage;
        this.clock = clock;
        this.tx = new TransactionTemplate(tm);
    }

    public byte[] template() { return ExcelForm.template("PG 정산", HEADERS); }

    @Transactional(readOnly = true)
    public ExternalFile file(long id) {
        ExternalFile f = mapper.findFile(id);
        if (f == null) throw new BusinessException(ErrorCode.SETTLEMENT_NOT_FOUND, "없는 PG 정산 파일입니다.");
        return f;
    }

    public record Page<T>(String dataSourceCd, String fakeVendorYn, int page, int size, long totalCnt, List<T> items) {}

    @Transactional(readOnly = true)
    public Page<ExternalFile> files(Long vendorId, int page, int size) {
        int s = Math.clamp(size, 1, 100), p = Math.max(page, 1);
        return new Page<>(SettlementViews.DB, source.fakeVendorYn(KIND), p, s, mapper.countFiles(vendorId), mapper.findFiles(vendorId, s, Math.multiplyExact(p - 1, s)));
    }

    @Transactional(readOnly = true)
    public Page<Payout> payoutList(Long vendorId, String status, int page, int size) {
        if (status != null && !Set.of("EXPECTED", "MATCHED", "MISMATCHED", "CARRIED_OVER").contains(status)) throw invalid("지급 상태가 맞지 않습니다.");
        int s = Math.clamp(size, 1, 100), p = Math.max(page, 1);
        return new Page<>(SettlementViews.DB, source.fakeVendorYn("PG_DEPOSIT"), p, s, mapper.countPayouts(vendorId, status), mapper.findPayouts(vendorId, status, s, Math.multiplyExact(p - 1, s)));
    }

    // ---------------------------------------------------------------- 수수료 계약

    /** @param interestFreeShare 할부 개월 → 가맹점 분담률(퍼센트). 없으면 비움 */
    public record ContractInput(long externalVendorId, String paymentMethodCd, String cardCompanyCd, String easyPayProviderCd, LocalDate applyStartDt, LocalDate applyEndDt, BigDecimal feeRt, long fixedFeeAmt,
                                Map<Integer, BigDecimal> interestFreeShare, String contractMemoCn) {}

    @Transactional(readOnly = true)
    public List<FeeContract> contracts(long vendorId) { return mapper.findContracts(vendorId); }

    /** 같은 업체·수단·카드사·제공사의 기간은 겹치지 않는다. 계약을 넣어도 앞서 올린 파일의 기대 수수료는 바뀌지 않는다. 그 파일은 같은 기간으로 다시 올린다 */
    @Transactional
    public long addContract(ContractInput in) {
        if (mapper.findPgVendorCd(in.externalVendorId()) == null) throw invalid("사용 중인 PG 업체가 아닙니다.");
        if (!METHODS.contains(String.valueOf(in.paymentMethodCd())) || (in.cardCompanyCd() != null && !CARDS.contains(in.cardCompanyCd())) || (in.easyPayProviderCd() != null && !EASY.contains(in.easyPayProviderCd()))
                || "EASY_PAY".equals(in.paymentMethodCd()) != (in.easyPayProviderCd() != null)) throw invalid("결제 수단, 카드사, 간편결제사를 확인하세요.");
        if (in.applyStartDt() == null || (in.applyEndDt() != null && in.applyEndDt().isBefore(in.applyStartDt()))) throw invalid("적용 기간을 확인하세요.");
        if (!rate(in.feeRt()) || in.fixedFeeAmt() < 0 || in.fixedFeeAmt() > 1_000_000) throw invalid("수수료율은 0~100, 소수 셋째 자리까지입니다.");
        Map<String, BigDecimal> share = new TreeMap<>();
        if (in.interestFreeShare() != null) in.interestFreeShare().forEach((m, r) -> {
            if (m == null || m < 2 || m > 60 || !rate(r)) throw invalid("무이자 개월은 2~60, 분담률은 0~100입니다.");
            share.put(String.valueOf(m), r);
        });
        if (in.contractMemoCn() != null && in.contractMemoCn().length() > 334) throw invalid("메모는 334자까지입니다.");
        names.lock(List.of("SETTLEMENT_PG_FILE:" + in.externalVendorId()));
        for (FeeContract c : mapper.findContracts(in.externalVendorId())) {
            boolean same = c.paymentMethodCd.equals(in.paymentMethodCd()) && java.util.Objects.equals(c.cardCompanyCd, in.cardCompanyCd()) && java.util.Objects.equals(c.easyPayProviderCd, in.easyPayProviderCd());
            if (same && (in.applyEndDt() == null || !c.applyStartDt.isAfter(in.applyEndDt())) && (c.applyEndDt == null || !c.applyEndDt.isBefore(in.applyStartDt())))
                throw state("적용 기간이 겹치는 계약이 있습니다: " + c.applyStartDt + " ~ " + (c.applyEndDt == null ? "" : c.applyEndDt) + ". 앞 계약을 먼저 끝내세요.");
        }
        FeeContract c = new FeeContract();
        c.externalVendorId = in.externalVendorId();
        c.paymentMethodCd = in.paymentMethodCd();
        c.cardCompanyCd = in.cardCompanyCd();
        c.easyPayProviderCd = in.easyPayProviderCd();
        c.applyStartDt = in.applyStartDt();
        c.applyEndDt = in.applyEndDt();
        c.feeRt = in.feeRt();
        c.fixedFeeAmt = in.fixedFeeAmt();
        c.interestFreeShareJson = share.isEmpty() ? null : JSON.writeValueAsString(share);
        c.contractMemoCn = in.contractMemoCn();
        mapper.insertContract(c);
        return c.pgFeeContractId;
    }

    /** 계약을 끝낸다. 율은 고치지 않고 새 계약을 만든다 */
    @Transactional
    public void endContract(long id, LocalDate end, long rowVer) {
        if (end == null) throw invalid("끝나는 날을 적으세요.");
        FeeContract c = new FeeContract();
        c.pgFeeContractId = id;
        c.applyEndDt = end;
        c.rowVer = rowVer;
        if (mapper.endContract(c) != 1) throw state("계약이 없거나, 이미 끝났거나, 화면을 연 뒤 바뀌었거나, 끝나는 날이 시작보다 앞입니다.");
    }

    private static boolean rate(BigDecimal r) { return r != null && r.signum() >= 0 && r.compareTo(BigDecimal.valueOf(100)) <= 0 && r.stripTrailingZeros().scale() <= 3; }

    /** 올린 그대로의 파일 */
    public byte[] original(long id) { return storage.read(file(id).fileUrl); }

    // ---------------------------------------------------------------- 올리기

    /** 저장한 뒤 바로 대사한다. 대사가 실패해도 올린 자료는 남고 다시 돌릴 수 있다. @return 파일 번호 */
    @Transactional(propagation = Propagation.NEVER)
    public long upload(long adminId, long vendorId, LocalDate start, LocalDate end, String fileName, byte[] body) {
        if (start == null || end == null || end.isBefore(start) || start.plusDays(MAX_DAYS).isBefore(end)) throw invalid("기간은 " + MAX_DAYS + "일 안으로 적으세요.");
        if (end.isAfter(LocalDate.now(clock))) throw invalid("아직 오지 않은 날의 자료는 올릴 수 없습니다.");
        List<PgTransaction> rows = parse(body, start, end);
        byte[] hash = sha256(body);
        long id = tx.execute(s -> save(adminId, vendorId, start, end, fileName(fileName), body, hash, rows));
        try {
            reconcile(id, adminId);
        } catch (RuntimeException e) {
            log.warn("PG 파일 {}은 저장됐지만 대사는 하지 못함. 화면에서 다시 돌린다", id, e);
        }
        return id;
    }

    private long save(long adminId, long vendorId, LocalDate start, LocalDate end, String fileName, byte[] body, byte[] hash, List<PgTransaction> rows) {
        if (mapper.findPgVendorCd(vendorId) == null) throw invalid("사용 중인 PG 업체가 아닙니다.");
        names.lock(List.of("SETTLEMENT_PG_FILE:" + vendorId));
        ExternalFile before = mapper.findFileByHash(hash);
        if (before != null) throw state("이미 올린 파일입니다: " + before.fileNm + " (" + before.periodStartDt + " " + before.fileSn + "차)");
        List<ExternalFile> overlap = mapper.lockOverlappingFiles(vendorId, start, end);
        for (ExternalFile o : overlap) {
            if (!o.periodStartDt.equals(start) || !o.periodEndDt.equals(end)) throw state("기간이 겹치는 파일이 있습니다: " + o.periodStartDt + " ~ " + o.periodEndDt + ". 고친 파일은 같은 기간으로 올리세요.");
        }
        LocalDateTime now = LocalDateTime.now(clock);
        Map<String, Set<LocalDate>> days = new TreeMap<>();
        for (ExternalFile o : overlap) {
            mapper.findPayoutDays(o.externalFileId).forEach(d -> days.computeIfAbsent(d.pgMidVal, k -> new TreeSet<>()).add(d.payoutDt));
            o.externalFileStatusCd = "SUPERSEDED";
            mapper.updateFileStatus(o);
            PgTransaction old = new PgTransaction();
            old.externalFileId = o.externalFileId;
            mapper.detachFromPayout(old);
        }

        ExternalFile f = new ExternalFile();
        f.externalFileTypeCd = "PG_SETTLEMENT";
        f.externalVendorId = vendorId;
        f.periodStartDt = start;
        f.periodEndDt = end;
        f.fileSn = mapper.nextFileSn(vendorId, start);
        f.externalFileStatusCd = "LOADED";
        f.fileNm = fileName;
        f.fileHash = hash;
        f.fileUrl = "settlement-files/pg/" + start.getYear() + "/" + UUID.randomUUID() + ".xlsx";
        f.lineCnt = rows.size();
        f.totalAmt = rows.stream().mapToLong(r -> r.payoutAmt).sum();
        f.collectionRouteCd = "ADMIN_UPLOAD";
        f.uploadedByAdminUserId = adminId;
        f.receivedAt = f.loadedAt = now;
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) { if (status != STATUS_COMMITTED) storage.delete(f.fileUrl); }
        });
        storage.put(f.fileUrl, body);
        mapper.insertFile(f);

        List<FeeContract> contracts = mapper.findContracts(vendorId);
        for (PgTransaction t : rows) {
            t.externalVendorId = vendorId;
            t.externalFileId = f.externalFileId;
            applyContract(t, contracts);
            PgTransaction same = mapper.lockTransaction(vendorId, t.pgTransactionNo, t.pgTransactionTypeCd, t.pgCancelTransactionNo);
            if (same == null) mapper.insertTransaction(t);
            else if ("LOADED".equals(same.externalFileStatusCd)) throw state("다른 기간의 파일에 이미 있는 거래입니다: " + t.pgTransactionNo);
            else {
                t.pgTransactionId = same.pgTransactionId;
                mapper.updateTransaction(t);
            }
            if (t.payoutDueDt != null) days.computeIfAbsent(t.pgMidVal, k -> new TreeSet<>()).add(t.payoutDueDt);
        }
        days.forEach((mid, dates) -> payouts(vendorId, mid, dates));
        return f.externalFileId;
    }

    /** 카드사를 정한 계약이 먼저고, 없으면 카드사 구분 없는 계약. 거래한 날에 유효한 것만 */
    private void applyContract(PgTransaction t, List<FeeContract> contracts) {
        LocalDate d = t.transactedAt.toLocalDate();
        FeeContract best = null;
        for (FeeContract c : contracts) {
            if (!c.paymentMethodCd.equals(t.paymentMethodCd) || !java.util.Objects.equals(c.easyPayProviderCd, t.easyPayProviderCd)) continue;
            if (c.applyStartDt.isAfter(d) || (c.applyEndDt != null && c.applyEndDt.isBefore(d)) || (c.cardCompanyCd != null && !c.cardCompanyCd.equals(t.cardCompanyCd))) continue;
            if (best == null || (best.cardCompanyCd == null && c.cardCompanyCd != null)) best = c;
        }
        if (best == null) return;
        BigDecimal share = null;
        if (t.interestFreeShareAmt != null && t.interestFreeShareAmt != 0 && best.interestFreeShareJson != null) {
            var n = JSON.readTree(best.interestFreeShareJson).get(String.valueOf(t.installmentMonthCnt));
            if (n != null && n.isNumber()) share = n.decimalValue();
        }
        t.pgFeeContractId = best.pgFeeContractId;
        t.appliedFeeRt = best.feeRt;
        t.appliedInterestFreeRt = share;
        t.expectedFeeAmt = rules.pgFee(t.transactionAmt, share == null ? best.feeRt : best.feeRt.add(share), best.fixedFeeAmt);
    }

    /**
     * 이 상점의 지급일 합계를 다시 만든다. 하루가 바뀌면 넘어온 금액과 보류 잔액이 이어지는 뒤의 날도 함께 다시 계산한다.
     * 처음 모자란 날의 처리 방식은 "정하지 않음"이고, 사람이 계약을 보고 정하기 전에는 다음 지급에서 빼지 않는다
     */
    private void payouts(long vendorId, String mid, Set<LocalDate> dates) {
        LocalDate from = dates.stream().min(LocalDate::compareTo).orElseThrow();
        TreeMap<LocalDate, Payout> rows = new TreeMap<>();
        mapper.lockPayouts(vendorId, mid, from).forEach(p -> rows.put(p.payoutDt, p));
        TreeSet<LocalDate> all = new TreeSet<>(dates);
        all.addAll(rows.tailMap(from, true).keySet());
        Map.Entry<LocalDate, Payout> head = rows.lowerEntry(from);
        Payout prev = head == null ? null : head.getValue();
        for (LocalDate d : all) {
            Payout p = rows.getOrDefault(d, new Payout()), sum = mapper.sumPayout(vendorId, mid, d);
            p.externalVendorId = vendorId;
            p.pgMidVal = mid;
            p.payoutDt = d;
            long expected = p.expectedPayoutAmt, shortfall = p.shortfallAmt;
            p.approvedAmt = sum.approvedAmt;
            p.canceledAmt = sum.canceledAmt;
            p.feeTotalAmt = sum.feeTotalAmt;
            p.feeVatTotalAmt = sum.feeVatTotalAmt;
            p.transactionCnt = sum.transactionCnt;
            p.carriedInAmt = prev != null && "CARRY_OVER".equals(prev.negativeSettlementMethodCd) ? prev.shortfallAmt : 0;
            p.heldBalanceAmt = (prev == null ? 0 : prev.heldBalanceAmt) + p.heldChangeAmt;
            long net = p.approvedAmt - p.canceledAmt - p.feeTotalAmt + p.carriedInAmt - p.heldChangeAmt;
            p.expectedPayoutAmt = Math.max(net, 0);
            p.shortfallAmt = Math.min(net, 0);
            if (p.pgPayoutId != 0 && (p.expectedPayoutAmt != expected || p.shortfallAmt != shortfall) && p.depositedAmt != null)
                throw state(d + " 지급은 이미 통장 입금과 맞춰 금액을 바꿀 수 없습니다. 지금 " + won(expected) + ", 새 파일은 " + won(p.expectedPayoutAmt) + "입니다.");
            if (p.shortfallAmt == 0) p.negativeSettlementMethodCd = p.negativeSettlementBasisJson = null;
            else if (p.negativeSettlementMethodCd == null) p.negativeSettlementMethodCd = "UNDECIDED";
            if (p.pgPayoutId == 0) {
                p.pgPayoutStatusCd = "EXPECTED";
                mapper.insertPayout(p);
            } else {
                if ("CARRIED_OVER".equals(p.pgPayoutStatusCd) && p.expectedPayoutAmt > 0) p.pgPayoutStatusCd = "EXPECTED";
                mapper.updatePayout(p);
            }
            mapper.attachToPayout(p);
            prev = p;
        }
    }

    // ---------------------------------------------------------------- 대사

    /** 올린 파일을 우리 결제·취소와 다시 맞춘다. 같은 차이는 같은 행에 횟수만 는다. @return 대사 실행 번호 */
    @Transactional(propagation = Propagation.NEVER)
    public long reconcile(long fileId, long adminId) {
        ExternalFile f = mapper.findFile(fileId);
        if (f == null) throw new BusinessException(ErrorCode.SETTLEMENT_NOT_FOUND, "없는 PG 정산 파일입니다.");
        return runs.run(new Target(KIND, f.externalVendorId, f.periodStartDt, f.periodEndDt, fileId, adminId, null), r -> compare(f, r));
    }

    private void compare(ExternalFile f, Report report) {
        names.lock(List.of("SETTLEMENT_PG_FILE:" + f.externalVendorId));   // 비교하는 동안 새 파일이 이 파일을 대신하지 않게
        if (!"LOADED".equals(mapper.findFile(f.externalFileId).externalFileStatusCd)) throw state("새 파일로 바뀐 자료라 대사할 수 없습니다.");
        String pgCd = mapper.findPgVendorCd(f.externalVendorId);
        if (pgCd == null) throw state("사용 중인 PG 업체가 아닙니다.");
        PgTransaction file = new PgTransaction();
        file.externalFileId = f.externalFileId;
        file.pgCd = pgCd;
        mapper.matchApprovals(file);
        mapper.matchCancels(file);

        int ourCnt = 0, theirCnt = 0;
        long ourAmt = 0, theirAmt = 0, after = 0;
        for (List<Compared> page; !(page = mapper.findCompared(f.externalFileId, after, 1000)).isEmpty(); after = page.getLast().pgTransactionId) {
            for (Compared c : page) {
                theirCnt++;
                theirAmt += c.transactionAmt;
                boolean cancel = "CANCEL".equals(c.pgTransactionTypeCd), found = c.ourAmt != null;
                String table = !found ? "SCM_SETTLEMENT_PG_TRANSACTION" : cancel ? "PAY_PAYMENT_REFUND" : "PAY_PAYMENT", subject = found ? null : theirs(c);
                Long row = !found ? Long.valueOf(c.pgTransactionId) : cancel ? c.paymentCancelId : c.paymentId;
                if (found) {
                    ourCnt++;
                    ourAmt += c.ourAmt;
                }
                if (!found) report.accept(new Found("ONLY_COUNTERPART", subject, table, row, null, c.transactionAmt, null, null));
                else if (c.ourAmt != c.transactionAmt) report.accept(new Found("AMOUNT_MISMATCH", null, table, row, c.ourAmt, c.transactionAmt, null, null));
                if (c.pgFeeContractId == null) report.accept(new Found("FEE_CONTRACT_MISSING", subject, table, row, null, c.feeAmt, null, null));
                else if (c.expectedFeeAmt != c.feeAmt) report.accept(new Found("FEE_MISMATCH", subject, table, row, c.expectedFeeAmt, c.feeAmt, "수수료 계약 " + c.pgFeeContractId, null));
            }
        }
        for (OnlyOurs o : mapper.findOnlyOurs(f.externalVendorId, pgCd, f.periodStartDt, f.periodEndDt.plusDays(1))) {
            ourCnt++;
            ourAmt += o.amt;
            report.accept(new Found("ONLY_OURS", null, o.tableNm, o.rowId, o.amt, null, null, null));
        }
        report.totals(ourCnt, ourAmt, theirCnt, theirAmt);
    }

    /** 우리 행이 없는 거래는 PG의 거래번호로 부른다. 파일을 다시 받아도 같은 차이로 이어진다 */
    private static String theirs(Compared c) {
        String no = c.pgCancelTransactionNo == null ? c.pgTransactionNo : c.pgTransactionNo + "/" + c.pgCancelTransactionNo;
        return no.length() <= 180 ? no : HexFormat.of().formatHex(sha256(no.getBytes(StandardCharsets.UTF_8)));
    }

    // ---------------------------------------------------------------- 파일 읽기

    static List<PgTransaction> parse(byte[] body, LocalDate start, LocalDate end) {
        List<RowError> errors = new ArrayList<>();
        List<PgTransaction> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Line l : ExcelForm.read(body, HEADERS, MAX_ROWS)) {
            try {
                PgTransaction t = row(l, start, end);
                if (!seen.add(t.pgTransactionNo + "|" + t.pgTransactionTypeCd + "|" + t.pgCancelTransactionNo)) throw new IllegalArgumentException("같은 거래가 두 번 있습니다.");
                out.add(t);
            } catch (IllegalArgumentException e) {
                errors.add(new RowError(l.rowNo(), e.getMessage()));
            }
        }
        ExcelForm.rejectIfAny(errors);
        return out;
    }

    private static PgTransaction row(Line l, LocalDate start, LocalDate end) {
        PgTransaction t = new PgTransaction();
        t.pgTransactionTypeCd = Map.of("승인", "APPROVAL", "취소", "CANCEL").get(need(l, 0));
        if (t.pgTransactionTypeCd == null) throw new IllegalArgumentException("거래 구분은 승인이나 취소입니다.");
        boolean cancel = "CANCEL".equals(t.pgTransactionTypeCd);
        t.pgTransactionNo = shorter(need(l, 1), 200, 1);
        t.pgCancelTransactionNo = l.get(2) == null ? null : shorter(l.get(2), 100, 2);
        if (cancel != (t.pgCancelTransactionNo != null)) throw new IllegalArgumentException("취소 거래번호는 취소에만, 취소에는 꼭 적습니다.");
        t.pgMidVal = shorter(need(l, 3), 50, 3);
        try {
            String at = need(l, 4);
            t.transactedAt = at.length() == 10 ? LocalDate.parse(at).atStartOfDay() : LocalDateTime.parse(at, AT);
            t.payoutDueDt = l.get(8) == null ? null : LocalDate.parse(l.get(8).length() > 10 ? l.get(8).substring(0, 10) : l.get(8));
        } catch (DateTimeException e) {
            throw new IllegalArgumentException("날짜는 2026-12-01 10:00:00이나 2026-12-01처럼 적습니다.");
        }
        LocalDate d = t.transactedAt.toLocalDate();
        if (d.isBefore(start) || d.isAfter(end)) throw new IllegalArgumentException("거래 일시가 파일의 기간 밖입니다.");
        if (t.payoutDueDt != null && t.payoutDueDt.isBefore(d)) throw new IllegalArgumentException("지급 예정일이 거래한 날보다 앞입니다.");
        t.transactionAmt = amount(need(l, 5), 5);
        if (cancel ? t.transactionAmt > 0 : t.transactionAmt < 0) throw new IllegalArgumentException("거래 금액은 승인이면 0 이상, 취소면 0 이하입니다.");
        t.feeAmt = amount(need(l, 6), 6);
        t.feeVatAmt = amount(need(l, 7), 7);
        t.payoutAmt = t.transactionAmt - t.feeAmt - t.feeVatAmt;
        t.paymentMethodCd = code(need(l, 9), METHODS, 9);
        t.cardCompanyCd = l.get(10) == null ? null : code(l.get(10), CARDS, 10);
        t.easyPayProviderCd = l.get(11) == null ? null : code(l.get(11), EASY, 11);
        if ("EASY_PAY".equals(t.paymentMethodCd) != (t.easyPayProviderCd != null)) throw new IllegalArgumentException("간편결제사는 간편결제에만, 간편결제에는 꼭 적습니다.");
        long months = l.get(12) == null ? 0 : amount(l.get(12), 12);
        if (months < 0 || months > 60) throw new IllegalArgumentException("할부 개월은 0~60입니다.");
        t.installmentMonthCnt = (int) months;
        t.interestFreeShareAmt = l.get(13) == null ? null : amount(l.get(13), 13);
        return t;
    }

    private static String need(Line l, int i) {
        if (l.get(i) == null) throw new IllegalArgumentException(HEADERS.get(i) + "이(가) 비어 있습니다.");
        return l.get(i);
    }

    private static String shorter(String s, int max, int i) {
        if (s.length() > max) throw new IllegalArgumentException(HEADERS.get(i) + "은(는) " + max + "자까지입니다.");
        return s;
    }

    private static String code(String s, Set<String> known, int i) {
        if (!known.contains(s)) throw new IllegalArgumentException("모르는 " + HEADERS.get(i) + "입니다: " + s);
        return s;
    }

    private static long amount(String s, int i) {
        String n = s.replace(",", "");
        if (!n.matches("-?[0-9]{1,12}")) throw new IllegalArgumentException(HEADERS.get(i) + "은(는) 원 단위 정수입니다: " + s);
        return Long.parseLong(n);
    }

    static String fileName(String n) {
        String s = n == null || n.isBlank() ? "pg.xlsx" : n.strip().replaceAll("[\\p{Cntrl}/\\\\]", "_");
        return s.length() <= 255 ? s : s.substring(s.length() - 255);
    }

    static byte[] sha256(byte[] b) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(b);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String won(long amt) { return String.format("%,d원", amt); }

    private static BusinessException invalid(String m) { return new BusinessException(ErrorCode.SETTLEMENT_INVALID, m); }

    private static BusinessException state(String m) { return new BusinessException(ErrorCode.SETTLEMENT_STATE, m); }
}
