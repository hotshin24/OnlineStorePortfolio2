package com.shop.settlement;

import com.shop.common.code.PolicyKey;
import com.shop.common.code.PolicyValues;
import com.shop.common.excel.ExcelForm;
import com.shop.common.excel.ExcelForm.Line;
import com.shop.common.excel.ExcelForm.RowError;
import com.shop.common.persistence.NamedLock;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.product.media.MediaStorage;
import com.shop.settlement.BankMapper.BankTx;
import com.shop.settlement.BankTransferOwner.Transfer;
import com.shop.settlement.PgSettlementMapper.ExternalFile;
import com.shop.settlement.PgSettlementMapper.Payout;
import com.shop.settlement.PgSettlementService.Page;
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

import java.time.Clock;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * 회사 통장의 거래를 받아 우리가 받을 돈, 보낸 돈과 맞춘다 (WC-36 A, WC-37 B, IM-1604 A).
 * <ul>
 *   <li>나간 돈은 이체 번호, 금액, 출금 방향이 모두 같을 때만 맞는다. 하나라도 다르면 지급은 완료가 아니고 차이 건이 된다.</li>
 *   <li>PG 입금에는 우리 번호가 없다. 지급 예정일부터 기다리는 일수 안에 금액이 같은 짝이 서로 하나뿐일 때만 저절로 맞추고, 아니면 사람이 고른다.</li>
 *   <li>같은 거래를 다시 올리면 건너뛴다. 같은 번호인데 내용이 다르면 파일 전체를 거절한다. 넣은 거래의 금액은 고치지 않는다.</li>
 *   <li>상대 계좌번호는 받을 때 가린다. 올린 파일도 가린 사본만 남긴다 (WC-57 A).</li>
 * </ul>
 */
@Service
public class BankService {

    private static final Logger log = LoggerFactory.getLogger(BankService.class);

    /** 우리가 정한 양식. 실제 은행 파일의 모양과 이체 번호가 그대로 오는지는 [확인 필요: 은행 계약] */
    public static final List<String> HEADERS = List.of("회사 계좌", "은행 거래번호", "거래 일시", "입출금", "거래 금액", "거래 후 잔액", "적요", "상대 계좌", "이체 참조 번호");
    static final String IN = "PG_DEPOSIT", OUT = "BANK_WITHDRAWAL", TABLE = "SCM_SETTLEMENT_BANK_TRANSACTION", PAYOUT = "SCM_SETTLEMENT_PG_PAYOUT";
    /** 우리 표에 짝이 없어 사람이 까닭만 정하는 거래 */
    private static final Set<String> BY_HAND = Set.of("VENDOR_BILL", "COMPANY_TRANSFER", "OTHER");
    private static final DateTimeFormatter AT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final BankMapper mapper;
    private final PgSettlementMapper files;
    private final ReconciliationRuns runs;
    private final List<BankTransferOwner> owners;
    private final PolicyValues policy;
    private final SettlementSource source;
    private final NamedLock names;
    private final MediaStorage storage;
    private final Clock clock;
    private final TransactionTemplate tx;

    public BankService(BankMapper mapper, PgSettlementMapper files, ReconciliationRuns runs, List<BankTransferOwner> owners, PolicyValues policy, SettlementSource source, NamedLock names, MediaStorage storage,
                       Clock clock, PlatformTransactionManager tm) {
        this.mapper = mapper;
        this.files = files;
        this.runs = runs;
        this.owners = owners;
        this.policy = policy;
        this.source = source;
        this.names = names;
        this.storage = storage;
        this.clock = clock;
        this.tx = new TransactionTemplate(tm);
    }

    public byte[] template() { return ExcelForm.template("은행 거래", HEADERS); }

    @Transactional(readOnly = true)
    public Page<BankTx> list(String account, String status, String direction, LocalDate from, LocalDate to, int page, int size) {
        int s = Math.clamp(size, 1, 100), p = Math.max(page, 1);
        LocalDate next = to == null ? null : to.plusDays(1);
        return new Page<>(SettlementViews.DB, source.fakeVendorYn(OUT), p, s, mapper.count(account, status, direction, from, next), mapper.find(account, status, direction, from, next, s, Math.multiplyExact(p - 1, s)));
    }

    // ---------------------------------------------------------------- 올리기

    /** @param addedCnt 새로 넣은 거래, @param skippedCnt 이미 있던 같은 거래 */
    public record Uploaded(long externalFileId, int addedCnt, int skippedCnt) {}

    @Transactional(propagation = Propagation.NEVER)
    public Uploaded upload(long adminId, LocalDate start, LocalDate end, String fileName, byte[] body) {
        if (start == null || end == null || end.isBefore(start) || start.plusDays(31).isBefore(end)) throw invalid("기간은 31일 안으로 적으세요.");
        if (end.isAfter(LocalDate.now(clock))) throw invalid("아직 오지 않은 날의 자료는 올릴 수 없습니다.");
        List<BankTx> rows = parse(body, start, end, Set.copyOf(mapper.findAccounts()));
        byte[] hash = PgSettlementService.sha256(body);
        Uploaded u = tx.execute(s -> save(adminId, start, end, PgSettlementService.fileName(fileName), hash, rows));
        try {
            reconcile(start, end, adminId, null);
        } catch (RuntimeException e) {
            log.warn("은행 파일 {}은 저장됐지만 대사는 끝내지 못함. 화면에서 다시 돌린다", u.externalFileId, e);
        }
        return u;
    }

    private Uploaded save(long adminId, LocalDate start, LocalDate end, String fileName, byte[] hash, List<BankTx> rows) {
        names.lock(List.of("SETTLEMENT_BANK"));
        ExternalFile before = mapper.findFileByHash(hash);
        if (before != null) throw state("이미 올린 파일입니다: " + before.fileNm + " (" + before.periodStartDt + ")");
        LocalDateTime now = LocalDateTime.now(clock);
        ExternalFile f = new ExternalFile();
        f.externalFileTypeCd = "BANK_STATEMENT";
        f.periodStartDt = start;
        f.periodEndDt = end;
        f.fileSn = mapper.nextFileSn(start);
        f.externalFileStatusCd = "LOADED";
        f.fileNm = fileName;
        f.fileHash = hash;
        f.fileUrl = "settlement-files/bank/" + start.getYear() + "/" + UUID.randomUUID() + ".xlsx";
        f.lineCnt = rows.size();
        f.totalAmt = rows.stream().mapToLong(r -> "DEPOSIT".equals(r.bankDirectionCd) ? r.transactionAmt : -r.transactionAmt).sum();
        f.collectionRouteCd = "ADMIN_UPLOAD";
        f.uploadedByAdminUserId = adminId;
        f.receivedAt = f.loadedAt = now;
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) { if (status != STATUS_COMMITTED) storage.delete(f.fileUrl); }
        });
        storage.put(f.fileUrl, maskedCopy(rows));
        files.insertFile(f);
        int added = 0;
        for (BankTx t : rows) {
            BankTx same = mapper.findSame(t.companyAccountCd, t.bankTransactionNo);
            if (same != null) {
                if (same.transactionAmt != t.transactionAmt || !same.bankDirectionCd.equals(t.bankDirectionCd) || !same.transactedAt.equals(t.transactedAt) || !Objects.equals(same.transferReferenceNo, t.transferReferenceNo))
                    throw state("앞서 받은 거래와 내용이 다릅니다: " + t.companyAccountCd + " " + t.bankTransactionNo + ". 은행에 확인하세요.");
                continue;
            }
            t.externalFileId = f.externalFileId;
            mapper.insert(t);
            added++;
        }
        return new Uploaded(f.externalFileId, added, rows.size() - added);
    }

    private static byte[] maskedCopy(List<BankTx> rows) {
        return ExcelForm.write("은행 거래", HEADERS, rows.stream().map(t -> java.util.Arrays.asList(t.companyAccountCd, t.bankTransactionNo, AT.format(t.transactedAt), "DEPOSIT".equals(t.bankDirectionCd) ? "입금" : "출금",
                String.valueOf(t.transactionAmt), t.balanceAfterAmt == null ? null : String.valueOf(t.balanceAfterAmt), t.bankSummaryCn, t.counterpartAccountMaskedVal, t.transferReferenceNo)).toList());
    }

    // ---------------------------------------------------------------- 대사

    /** 맞추지 않은 거래를 모두 다시 본다. 입금과 출금은 따로 돌아 한쪽의 실패가 다른 쪽을 막지 않는다 */
    @Transactional(propagation = Propagation.NEVER)
    public void reconcile(LocalDate start, LocalDate end, Long adminId, Long batchRunId) {
        RuntimeException failed = null;
        for (String kind : List.of(IN, OUT)) {
            try {
                runs.run(new Target(kind, null, start, end, null, adminId, batchRunId), r -> {
                    names.lock(List.of("SETTLEMENT_BANK"));
                    if (kind.equals(IN)) deposits(r);
                    else withdrawals(r);
                });
            } catch (RuntimeException e) {
                failed = e;
            }
        }
        if (failed != null) throw failed;
    }

    private void deposits(Report report) {
        LocalDateTime now = LocalDateTime.now(clock);
        int wait = policy.number(PolicyKey.SETTLEMENT_BANK_MATCH_WAIT_DAYS), ourCnt = 0, theirCnt = 0;
        long ourAmt = 0, theirAmt = 0;
        List<BankTx> in = new ArrayList<>(mapper.findUnmatched("DEPOSIT"));
        List<Payout> due = mapper.lockExpectedPayouts(now.toLocalDate());
        List<BankTx> done = new ArrayList<>();
        for (Payout p : due) {
            ourCnt++;
            ourAmt += p.expectedPayoutAmt;
            List<BankTx> fit = in.stream().filter(t -> fits(t, p, wait)).toList();
            if (fit.size() != 1 || due.stream().filter(o -> fits(fit.getFirst(), o, wait)).count() != 1) continue;
            matchPayout(fit.getFirst().bankTransactionId, p, now);
            done.add(fit.getFirst());
        }
        for (BankTx t : in) {
            theirCnt++;
            theirAmt += t.transactionAmt;
            if (!done.contains(t) && t.transactedAt.isBefore(now.minusDays(wait))) report.accept(new Found("ONLY_COUNTERPART", t.companyAccountCd + "/" + t.bankTransactionNo, TABLE, t.bankTransactionId, null, t.transactionAmt, null, null));
        }
        for (Payout p : due)
            if ("EXPECTED".equals(p.pgPayoutStatusCd) && p.payoutDt.plusDays(wait).isBefore(now.toLocalDate())) report.accept(new Found("ONLY_OURS", null, PAYOUT, p.pgPayoutId, p.expectedPayoutAmt, null, null, null));
        report.totals(ourCnt, ourAmt, theirCnt, theirAmt);
    }

    private static boolean fits(BankTx t, Payout p, int wait) {
        LocalDate d = t.transactedAt.toLocalDate();
        return t.transactionAmt == p.expectedPayoutAmt && t.transferReferenceNo == null && !d.isBefore(p.payoutDt) && !d.isAfter(p.payoutDt.plusDays(wait));
    }

    private void withdrawals(Report report) {
        LocalDateTime now = LocalDateTime.now(clock);
        int ourCnt = 0, theirCnt = 0;
        long ourAmt = 0, theirAmt = 0;
        for (BankTx seen : mapper.findUnmatched("WITHDRAWAL")) {
            BankTx t = mapper.lock(seen.bankTransactionId);
            if (!Set.of("UNMATCHED", "DIFFERENT").contains(t.matchStatusCd)) continue;
            theirCnt++;
            theirAmt += t.transactionAmt;
            String subject = t.companyAccountCd + "/" + t.bankTransactionNo;
            BankTransferOwner owner = null;
            Transfer our = null;
            if (t.transferReferenceNo != null) for (BankTransferOwner o : owners) {
                Transfer x = o.lock(t.transferReferenceNo);
                if (x == null) continue;
                if (our != null) throw new IllegalStateException("이체 번호 하나가 두 업무에 있음: " + t.transferReferenceNo);
                owner = o;
                our = x;
            }
            if (our == null || mapper.existsWithdrawal(owner.tableNm(), our.rowId())) {   // 한 지급에 맞는 출금은 하나뿐이다. 둘째는 주인 없는 출금이다
                report.accept(new Found("UNIDENTIFIED_WITHDRAWAL", subject, TABLE, t.bankTransactionId, null, t.transactionAmt, null, null));
                continue;
            }
            ourCnt++;
            ourAmt += our.amt() == null ? 0 : our.amt();
            if (our.blockedCn() != null || our.amt() != t.transactionAmt) {
                if (!"DIFFERENT".equals(t.matchStatusCd)) change(t, "DIFFERENT", null, null, null, null);
                report.accept(new Found("AMOUNT_MISMATCH", null, owner.tableNm(), our.rowId(), our.amt(), t.transactionAmt, our.blockedCn(), null));
                continue;
            }
            change(t, "MATCHED", owner.targetCd(), owner.tableNm(), our.rowId(), now);
            owner.reconciled(our.rowId(), t.bankTransactionId, t.transactedAt);
            report.settled(owner.tableNm(), our.rowId(), our.confirmedByAdminId(), "통장 거래 " + subject + "와 번호, 금액, 방향이 맞아 닫음");
        }
        for (BankTransferOwner o : owners)
            for (Transfer x : o.findUnseen(now.minusDays(policy.number(PolicyKey.SETTLEMENT_BANK_MATCH_WAIT_DAYS)))) {
                ourCnt++;
                ourAmt += x.amt() == null ? 0 : x.amt();
                report.accept(new Found("ONLY_OURS", null, o.tableNm(), x.rowId(), x.amt(), null, null, null));
            }
        report.totals(ourCnt, ourAmt, theirCnt, theirAmt);
    }

    /**
     * 이 이체 번호로 통장에서 이미 나갔고 아직 되돌아오지 않았나. 지급을 실패로 적고 다시 보내기 전에 부른다.
     * 통장 거래를 잠그지 않으므로 지급을 잠근 채 불러도 된다. 같은 때에 올라오는 자료는 놓칠 수 있고, 그것은 다음 대사가 차이로 남긴다.
     */
    public boolean isOut(String transferReferenceNo) { return mapper.existsOut(transferReferenceNo); }

    private void matchPayout(long bankId, Payout p, LocalDateTime now) {
        BankTx t = mapper.lock(bankId);
        change(t, "MATCHED", "PG_PAYOUT", PAYOUT, p.pgPayoutId, now);
        p.pgPayoutStatusCd = p.expectedPayoutAmt == t.transactionAmt ? "MATCHED" : "MISMATCHED";
        p.depositedAmt = t.transactionAmt;
        p.matchedAt = now;
        if (mapper.depositPayout(p) != 1) throw state("이미 입금과 맞춘 지급입니다.");
    }

    private void change(BankTx t, String status, String target, String table, Long row, LocalDateTime at) {
        t.beforeStatusCd = t.matchStatusCd;
        t.matchStatusCd = status;
        t.bankMatchTargetCd = target;
        t.matchedTableNm = table;
        t.matchedRowId = row;
        t.matchedAt = at;
        if (mapper.updateMatch(t) != 1) throw state("다른 처리가 먼저 끝난 거래입니다.");
    }

    // ---------------------------------------------------------------- 사람이 맞추기

    /** PG 입금을 사람이 고른다. 금액이 다르면 지급은 "금액 다름"으로 남고 차이 건이 생긴다 */
    @Transactional(propagation = Propagation.NEVER)
    public void matchPgDeposit(long bankId, long payoutId, long adminId) {
        LocalDate day = LocalDate.now(clock);
        runs.run(new Target(IN, null, day, day, null, adminId, null), r -> {
            names.lock(List.of("SETTLEMENT_BANK"));
            BankTx t = open(bankId, "DEPOSIT");
            Payout p = mapper.lockPayout(payoutId);
            if (p == null || !"EXPECTED".equals(p.pgPayoutStatusCd) || p.expectedPayoutAmt <= 0) throw state("입금을 기다리는 지급이 아닙니다.");
            if (t.transactedAt.toLocalDate().isBefore(p.payoutDt)) throw state("지급 예정일보다 먼저 들어온 돈입니다.");
            long expected = p.expectedPayoutAmt;
            matchPayout(bankId, p, LocalDateTime.now(clock));
            if (expected != t.transactionAmt) r.accept(new Found("AMOUNT_MISMATCH", null, PAYOUT, payoutId, expected, t.transactionAmt, null, null));
            r.totals(1, expected, 1, t.transactionAmt);
        });
    }

    /** 우리 표에 짝이 없는 거래의 까닭을 정한다. 업체 대금, 회사 계좌끼리 옮김, 기타 */
    @Transactional
    public void classify(long bankId, String targetCd) {
        if (!BY_HAND.contains(String.valueOf(targetCd))) throw invalid("업체 대금, 회사 계좌 간 이체, 기타만 고를 수 있습니다.");
        names.lock(List.of("SETTLEMENT_BANK"));
        BankTx t = open(bankId, null);
        if ("VENDOR_BILL".equals(targetCd) && !"WITHDRAWAL".equals(t.bankDirectionCd)) throw state("업체 대금은 출금입니다.");
        if (t.transferReferenceNo != null) for (BankTransferOwner o : owners) if (o.lock(t.transferReferenceNo) != null) throw state("우리가 보낸 이체의 번호가 있는 거래입니다. 차이 건에서 처리하세요.");
        change(t, "MATCHED", targetCd, null, null, LocalDateTime.now(clock));
    }

    /**
     * 나갔던 돈이 되돌아온 것을 사람이 묶는다. 같은 계좌, 같은 금액이고 입금이 나중이어야 한다.
     * 이미 지급 완료로 넘긴 출금이면 그 업무에 되돌아왔다고 알린다. 어느 업무의 돈인지 모르는 출금은 묶기만 한다.
     */
    @Transactional
    public void pairReturned(long withdrawalId, long depositId) {
        names.lock(List.of("SETTLEMENT_BANK"));
        BankTx first = mapper.lock(Math.min(withdrawalId, depositId)), second = mapper.lock(Math.max(withdrawalId, depositId));
        BankTx out = withdrawalId < depositId ? first : second, in = withdrawalId < depositId ? second : first;
        if (out == null || in == null) throw new BusinessException(ErrorCode.SETTLEMENT_NOT_FOUND, "없는 통장 거래입니다.");
        if (!"WITHDRAWAL".equals(out.bankDirectionCd) || !"DEPOSIT".equals(in.bankDirectionCd)) throw state("나간 거래와 들어온 거래를 하나씩 고르세요.");
        if (!Set.of("UNMATCHED", "DIFFERENT", "MATCHED").contains(out.matchStatusCd) || !Set.of("UNMATCHED", "DIFFERENT").contains(in.matchStatusCd)) throw state("이미 다른 것과 묶은 거래입니다.");
        if (!out.companyAccountCd.equals(in.companyAccountCd) || out.transactionAmt != in.transactionAmt) throw state("계좌와 금액이 같아야 합니다.");
        if (in.transactedAt.isBefore(out.transactedAt)) throw state("나가기 전에 들어온 돈입니다.");
        BankTransferOwner owner = null;
        if ("MATCHED".equals(out.matchStatusCd) && out.matchedTableNm != null)
            owner = owners.stream().filter(o -> o.tableNm().equals(out.matchedTableNm)).findFirst().orElseThrow(() -> state("이 지급은 되돌릴 수 없습니다: " + out.matchedTableNm));
        pair(out, in);
        pair(in, out);
        if (owner != null) owner.returned(out.matchedRowId, in.bankTransactionId, in.transactedAt);
    }

    private void pair(BankTx t, BankTx with) {
        t.beforeStatusCd = t.matchStatusCd;
        t.pairedBankTransactionId = with.bankTransactionId;
        t.matchedAt = LocalDateTime.now(clock);
        if (mapper.pairReturned(t) != 1) throw state("다른 처리가 먼저 끝난 거래입니다.");
    }

    /**
     * 손실 회수, 택배사 배상처럼 다른 업무가 입금 하나를 제 것으로 잡는다. 그 업무의 트랜잭션에서 부르고, 통장 거래를 그 업무의 행보다 먼저 잠근다.
     *
     * @return 잠근 거래. 금액과 일시는 여기 것을 쓴다
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public BankTx claimDeposit(long bankId, String targetCd, String table, long rowId) {
        BankTx t = open(bankId, "DEPOSIT");
        change(t, "MATCHED", targetCd, table, rowId, LocalDateTime.now(clock));
        return t;
    }

    private BankTx open(long id, String direction) {
        BankTx t = mapper.lock(id);
        if (t == null) throw new BusinessException(ErrorCode.SETTLEMENT_NOT_FOUND, "없는 통장 거래입니다.");
        if (!Set.of("UNMATCHED", "DIFFERENT").contains(t.matchStatusCd)) throw state("이미 맞춘 거래입니다.");
        if (direction != null && !direction.equals(t.bankDirectionCd)) throw state("DEPOSIT".equals(direction) ? "입금이 아닌 거래입니다." : "출금이 아닌 거래입니다.");
        return t;
    }

    // ---------------------------------------------------------------- 파일 읽기

    static List<BankTx> parse(byte[] body, LocalDate start, LocalDate end, Set<String> accounts) {
        List<RowError> errors = new ArrayList<>();
        List<BankTx> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Line l : ExcelForm.read(body, HEADERS, 20_000)) {
            try {
                BankTx t = new BankTx();
                t.companyAccountCd = need(l, 0);
                if (!accounts.contains(t.companyAccountCd)) throw new IllegalArgumentException("등록하지 않은 회사 계좌입니다: " + t.companyAccountCd);
                t.bankTransactionNo = shorter(need(l, 1), 100, 1);
                if (!seen.add(t.companyAccountCd + "|" + t.bankTransactionNo)) throw new IllegalArgumentException("같은 거래번호가 두 번 있습니다.");
                try {
                    t.transactedAt = LocalDateTime.parse(need(l, 2), AT);
                } catch (DateTimeException e) {
                    throw new IllegalArgumentException("거래 일시는 2026-12-01 10:00:00처럼 적습니다.");
                }
                LocalDate d = t.transactedAt.toLocalDate();
                if (d.isBefore(start) || d.isAfter(end)) throw new IllegalArgumentException("거래 일시가 파일의 기간 밖입니다.");
                t.bankDirectionCd = switch (need(l, 3)) {
                    case "입금" -> "DEPOSIT";
                    case "출금" -> "WITHDRAWAL";
                    default -> throw new IllegalArgumentException("입출금은 입금이나 출금입니다.");
                };
                t.transactionAmt = won(need(l, 4), 4);
                if (t.transactionAmt < 1) throw new IllegalArgumentException("거래 금액은 입금과 출금 모두 1원 이상으로 적습니다.");
                t.balanceAfterAmt = l.get(5) == null ? null : won(l.get(5), 5);
                t.bankSummaryCn = l.get(6) == null ? null : shorter(l.get(6), 100, 6);
                t.counterpartAccountMaskedVal = l.get(7) == null ? null : mask(l.get(7));
                t.transferReferenceNo = l.get(8) == null ? null : shorter(l.get(8), 50, 8);
                out.add(t);
            } catch (IllegalArgumentException e) {
                errors.add(new RowError(l.rowNo(), e.getMessage()));
            }
        }
        ExcelForm.rejectIfAny(errors);
        return out;
    }

    /** 숫자는 마지막 세 자리만 남긴다. 은행 이름과 줄표는 그대로 */
    static String mask(String account) {
        long digits = account.chars().filter(Character::isDigit).count();
        StringBuilder b = new StringBuilder();
        long i = 0;
        for (char c : account.toCharArray()) b.append(Character.isDigit(c) && ++i <= digits - 3 ? '*' : c);
        return b.length() <= 50 ? b.toString() : b.substring(b.length() - 50);
    }

    private static String need(Line l, int i) {
        if (l.get(i) == null) throw new IllegalArgumentException(HEADERS.get(i) + "이(가) 비어 있습니다.");
        return l.get(i);
    }

    private static String shorter(String s, int max, int i) {
        if (s.length() > max) throw new IllegalArgumentException(HEADERS.get(i) + "은(는) " + max + "자까지입니다.");
        return s;
    }

    private static long won(String s, int i) {
        String n = s.replace(",", "");
        if (!n.matches("-?[0-9]{1,14}")) throw new IllegalArgumentException(HEADERS.get(i) + "은(는) 원 단위 정수입니다: " + s);
        return Long.parseLong(n);
    }

    private static BusinessException invalid(String m) { return new BusinessException(ErrorCode.SETTLEMENT_INVALID, m); }

    private static BusinessException state(String m) { return new BusinessException(ErrorCode.SETTLEMENT_STATE, m); }
}
