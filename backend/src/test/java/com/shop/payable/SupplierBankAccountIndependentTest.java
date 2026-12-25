package com.shop.payable;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.payable.service.SupplierBankAccountService.AccountForm;
import com.shop.payable.service.SupplierBankAccountService.VerifyForm;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.util.*;
import java.util.concurrent.Callable;

import static org.assertj.core.api.Assertions.assertThat;

/** 23번 독립 시험: 협력사 지급 계좌 (17번 문서). 번호는 정해 둔 합성 목록의 것만. 합치지 않는 가지 */
@ExtendWith(OutputCaptureExtension.class)
class SupplierBankAccountIndependentTest extends PayableTestSupport {

    static final List<String> NOS = List.of("00000000101234", "00000000202345", "00000000303456", "00000000404567", "00000000505678");

    static class Acc { long id; int sn, ver, wrong; String st, no; long by, checked; }
    static class Pay { String no, st = "SUPPLIER_CONFIRMED"; Acc acc; long by; }

    /** 한 일을 해 보고 오류 코드 이름을 돌려준다. 업무 거절이 아닌 예외는 그대로 던진다 */
    private static String tried(long who, Callable<?> c) {
        try { as(who, c); return "OK"; } catch (BusinessException e) { return e.code().name(); }
    }

    private String status(long id) { return jdbc.queryForObject("SELECT SUPPLIER_BANK_ACCOUNT_STATUS_CD FROM SCM_SUPPLIER_BANK_ACCOUNT WHERE SUPPLIER_BANK_ACCOUNT_ID = ?", String.class, id); }

    /** 시계가 멈춰 있어 승인하고 바로 끝내면 같은 시각이 된다. 시작을 사흘 앞으로 옮긴다 */
    private void older(long id) { jdbc.update("UPDATE SCM_SUPPLIER_BANK_ACCOUNT SET APPLY_START_AT = ? WHERE SUPPLIER_BANK_ACCOUNT_ID = ?", NOW.minusDays(3), id); }

    @ParameterizedTest(name = "[23] 무작위 계좌와 지급 {0}")
    @ValueSource(ints = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16})
    void walk(int seed) {
        Random r = new Random(seed * 104_729L);
        long sp = supplier("SME");
        List<Acc> all = new ArrayList<>();
        Acc a0 = new Acc(); a0.id = num(accounts.list(sp, "APPROVED").getFirst(), "supplierBankAccountId"); a0.sn = 1; a0.ver = 1; a0.st = "APPROVED"; a0.no = NOS.get(0);
        older(a0.id);
        all.add(a0);
        List<Pay> pays = new ArrayList<>();
        for (int i = 0; i < 2; i++) { Pay p = new Pay();
            String po = confirmed(sp), rc = receive(po, 100);
            inspect(rc, po, 100);
            List<Long> left = jdbc.queryForList("SELECT PURCHASE_LEDGER_ID FROM SCM_PURCHASE_LEDGER WHERE SUPPLIER_VENDOR_ID = ? AND SUPPLIER_PAYMENT_ID IS NULL", Long.class, sp);
            p.no = as(CLERK, () -> payments.create(form(sp, 3_800_000, left)));
            confirm(p.no, 3_800_000); pays.add(p); }
        long[] who = {CLERK, OTHER, BUYER, BOSS};
        Map<String, Integer> did = new TreeMap<>();
        for (int step = 0; step < 60; step++) {
            long me = who[r.nextInt(4)];
            int dice = r.nextInt(100);
            String want, got, what;
            if (dice < 15) {
                what = "등록";
                Integer sn = r.nextInt(3) == 0 ? null : 1 + r.nextInt(2);
                String no = NOS.get(r.nextInt(5));
                List<Acc> same = all.stream().filter(x -> sn != null && x.sn == sn).toList();
                want = sn != null && same.isEmpty() ? "SUPPLIER_BANK_ACCOUNT_NOT_FOUND" : same.stream().anyMatch(x -> Set.of("REGISTERED", "VERIFIED").contains(x.st)) ? "SUPPLIER_BANK_ACCOUNT_STATE_CONFLICT" : "OK";
                long[] id = new long[1];
                got = tried(me, () -> id[0] = accounts.register(me, accountForm(sp, sn, "KRW", no)));
                if ("OK".equals(got)) {
                    Acc a = new Acc(); a.id = id[0]; a.no = no; a.st = "REGISTERED"; a.by = me;
                    a.sn = sn != null ? sn : all.stream().mapToInt(x -> x.sn).max().orElse(0) + 1;
                    a.ver = same.stream().mapToInt(x -> x.ver).max().orElse(0) + 1;
                    all.add(a);
                }
            } else if (dice < 60) {
                Acc a = all.get(Math.max(0, all.size() - 1 - r.nextInt(Math.min(all.size(), 3))));
                long v = aver(a.id);
                if (dice < 32) {
                    boolean right = r.nextInt(3) > 0;
                    what = right ? "확인" : "틀린 확인";
                    want = !"REGISTERED".equals(a.st) ? "SUPPLIER_BANK_ACCOUNT_STATE_CONFLICT" : a.by == me ? "SUPPLIER_BANK_ACCOUNT_SELF_APPROVAL" : "OK";
                    boolean[] m = new boolean[1];
                    got = tried(me, () -> { m[0] = accounts.verify(me, a.id, v, heard(right ? a.no : NOS.get((NOS.indexOf(a.no) + 1) % 5)), null).matched(); return null; });
                    if ("OK".equals(got)) {
                        assertThat(m[0]).isEqualTo(right);
                        if (right) { a.st = "VERIFIED"; a.checked = me; } else if (++a.wrong == 5) a.st = "REJECTED";
                    }
                } else if (dice < 46) {
                    what = "승인";
                    want = !"VERIFIED".equals(a.st) ? "SUPPLIER_BANK_ACCOUNT_STATE_CONFLICT" : a.by == me || a.checked == me ? "SUPPLIER_BANK_ACCOUNT_SELF_APPROVAL" : "OK";
                    got = tried(me, () -> { accounts.approve(me, a.id, v); return null; });
                    if ("OK".equals(got)) { for (Acc o : all) if (o.sn == a.sn && Set.of("APPROVED", "SUSPENDED").contains(o.st)) o.st = "ENDED"; a.st = "APPROVED"; older(a.id); }
                } else if (dice < 50) {
                    what = "반려";
                    want = Set.of("REGISTERED", "VERIFIED").contains(a.st) ? "OK" : "SUPPLIER_BANK_ACCOUNT_STATE_CONFLICT";
                    got = tried(me, () -> { accounts.reject(a.id, v, "서류가 다름"); return null; });
                    if ("OK".equals(got)) a.st = "REJECTED";
                } else if (dice < 56) {
                    what = "중지";
                    want = "APPROVED".equals(a.st) ? "OK" : "SUPPLIER_BANK_ACCOUNT_STATE_CONFLICT";
                    got = tried(me, () -> { accounts.suspend(a.id, v, "의심"); return null; });
                    if ("OK".equals(got)) a.st = "SUSPENDED";
                } else {
                    what = "종료";
                    want = Set.of("APPROVED", "SUSPENDED").contains(a.st) ? "OK" : "SUPPLIER_BANK_ACCOUNT_STATE_CONFLICT";
                    got = tried(me, () -> { accounts.end(a.id, v, "거래 은행이 바뀜"); return null; });
                    if ("OK".equals(got)) a.st = "ENDED";
                }
            } else {
                Pay p = pays.get(r.nextInt(2));
                long v = ver(p.no);
                boolean usable = p.acc != null && "APPROVED".equals(p.acc.st);
                if (dice < 72) {
                    what = "지급 요청";
                    Acc a = all.get(r.nextInt(all.size()));
                    want = !"APPROVED".equals(a.st) ? "SUPPLIER_BANK_ACCOUNT_STATE_CONFLICT" : "SUPPLIER_CONFIRMED".equals(p.st) ? "OK" : "SUPPLIER_PAYMENT_STATE_CONFLICT";
                    got = tried(me, () -> { payments.request(me, p.no, v, a.id); return null; });
                    if ("OK".equals(got)) { p.st = "REQUESTED"; p.acc = a; p.by = me; }
                } else if (dice < 84) {
                    what = "지급 승인";
                    want = p.acc != null && !usable ? "SUPPLIER_BANK_ACCOUNT_STATE_CONFLICT" : !"REQUESTED".equals(p.st) ? "SUPPLIER_PAYMENT_STATE_CONFLICT" : p.by == me ? "SUPPLIER_PAYMENT_SELF_APPROVAL" : "OK";
                    got = tried(me, () -> { payments.approve(me, p.no, v); return null; });
                    if ("OK".equals(got)) p.st = "APPROVED";
                } else if (dice < 91) {
                    what = "송금 시작";
                    want = p.acc != null && !usable ? "SUPPLIER_BANK_ACCOUNT_STATE_CONFLICT" : !"APPROVED".equals(p.st) ? "SUPPLIER_PAYMENT_STATE_CONFLICT" : p.by == me ? "SUPPLIER_PAYMENT_SELF_APPROVAL" : "OK";
                    got = tried(me, () -> { payments.startTransfer(me, p.no, v); return null; });
                    if ("OK".equals(got)) p.st = "SENDING";
                } else {
                    what = "돌려보냄";
                    want = !Set.of("REQUESTED", "APPROVED").contains(p.st) ? "SUPPLIER_PAYMENT_STATE_CONFLICT" : p.by == me ? "SUPPLIER_PAYMENT_SELF_APPROVAL" : "OK";
                    got = tried(me, () -> { payments.sendBack(me, p.no, v, "계좌를 다시 봄"); return null; });
                    if ("OK".equals(got)) { p.st = "SUPPLIER_CONFIRMED"; p.acc = null; }
                }
            }
            did.merge(what + ("OK".equals(got) ? "" : " 거절"), 1, Integer::sum);
            String at = "seed " + seed + " 걸음 " + step + " " + what + " (" + me + ")";
            assertThat(got).as(at).isEqualTo(want);
            for (Acc a : all) assertThat(status(a.id)).as(at + " 계좌 " + a.sn + "-" + a.ver).isEqualTo(a.st);
            for (Pay p : pays) {
                assertThat(state(p.no)).as(at + " " + p.no).isEqualTo(p.st);
                assertThat(jdbc.queryForObject("SELECT SUPPLIER_BANK_ACCOUNT_ID FROM SCM_SUPPLIER_PAYMENT WHERE SUPPLIER_PAYMENT_NO = ?", Long.class, p.no)).as(at + " 지급에 적힌 계좌").isEqualTo(p.acc == null ? null : (Long) p.acc.id);
            }
        }
        System.out.println("[23] 계좌 seed " + seed + " " + did);
    }

    // ---------------------------------------------------------------- 겹침

    /** 이력의 순서로 어느 일이 먼저 커밋됐는지 본다 */
    private long hist(String table, Object id, String to) {
        return jdbc.queryForObject("SELECT MAX(STATUS_HIST_ID) FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = ? AND TARGET_ROW_ID = ? AND AFTER_STATUS_CD = ?", Long.class, table, id, to);
    }

    private long payId(String no) { return jdbc.queryForObject("SELECT SUPPLIER_PAYMENT_ID FROM SCM_SUPPLIER_PAYMENT WHERE SUPPLIER_PAYMENT_NO = ?", Long.class, no); }

    @Test
    @DisplayName("[23] 중지·새 버전 승인·종료가 지급 승인이나 송금 시작과 겹치면 교착 없이 하나씩이고, 끝난 계좌로는 나가지 않는다")
    void accountRaces() throws Exception {
        Map<String, Integer> seen = new TreeMap<>();
        for (int i = 0; i < 18; i++) {
            long sp = supplier("SME"), a = num(accounts.list(sp, "APPROVED").getFirst(), "supplierBankAccountId");
            older(a);
            boolean send = i % 2 == 0;
            String p = ready(sp);
            confirm(p, 3_800_000);
            as(CLERK, () -> { payments.request(CLERK, p, ver(p), a); return null; });
            if (send) as(BOSS, () -> { payments.approve(BOSS, p, ver(p)); return null; });
            long pv = ver(p), av = aver(a);
            Callable<?> pay = () -> { if (send) payments.startTransfer(BOSS, p, pv); else payments.approve(BOSS, p, pv); return "ok"; };
            Callable<?> acc;
            String to;
            if (i % 3 == 0) { acc = () -> { accounts.suspend(a, av, "의심"); return "ok"; }; to = "SUSPENDED"; }
            else if (i % 3 == 1) { acc = () -> { accounts.end(a, av, "끝"); return "ok"; }; to = "ENDED"; }
            else {
                long n = as(CLERK, () -> accounts.register(CLERK, accountForm(sp, 1, "KRW", NOS.get(1))));
                as(BUYER, () -> accounts.verify(BUYER, n, aver(n), heard(NOS.get(1)), null));
                long nv = aver(n);
                acc = () -> { accounts.approve(BOSS, n, nv); return "ok"; };
                to = "ENDED";
            }
            List<Object> r = both(BOSS, pay, BOSS, acc);
            assertThat(r.get(1)).as("계좌 쪽은 늘 된다").isEqualTo("ok");
            seen.merge((send ? "송금 " : "승인 ") + to + " " + r.get(0), 1, Integer::sum);
            if ("ok".equals(r.get(0))) assertThat(hist("SCM_SUPPLIER_PAYMENT", payId(p), send ? "SENDING" : "APPROVED")).as("지급이 먼저일 때만 됨").isLessThan(hist("SCM_SUPPLIER_BANK_ACCOUNT", a, to));
            else assertThat(r.get(0)).isEqualTo(ErrorCode.SUPPLIER_BANK_ACCOUNT_STATE_CONFLICT);
        }
        System.out.println("[23] 계좌 겹침 " + seen);
    }

    @Test
    @DisplayName("[23] 승인과 반려, 맞는 확인과 협력사 정보 변경이 겹쳐도 하나만 되고, 30일이 안 된 연락처로는 확인되지 않는다")
    void verifyRaces() throws Exception {
        for (int i = 0; i < 12; i++) {
            long sp = supplier("SME");
            long a = as(CLERK, () -> accounts.register(CLERK, accountForm(sp, null, "KRW", NOS.get(2))));
            if (i % 2 == 0) {
                as(BUYER, () -> accounts.verify(BUYER, a, aver(a), heard(NOS.get(2)), null));
                long v = aver(a);
                List<Object> r = both(BOSS, () -> { accounts.approve(BOSS, a, v); return "ok"; }, OTHER, () -> { accounts.reject(a, v, "이상함"); return "ok"; });
                assertThat(r).containsExactlyInAnyOrder("ok", ErrorCode.ROW_VERSION_CONFLICT);
            } else {
                jdbc.update("UPDATE SCM_SUPPLIER SET CREATED_AT = ?, UPDATED_AT = ? WHERE EXTERNAL_VENDOR_ID = ?", NOW.minusDays(90), NOW.minusDays(80), sp);
                long v = aver(a), sv = sver(sp);
                List<Object> r = both(BUYER, () -> accounts.verify(BUYER, a, v, new VerifyForm(NOS.get(2), "PHONE", "SUPPLIER_CONTACT", 0, null, null, "통화함"), null),
                        OTHER, () -> { suppliers.changeTradeStatus(sp, sv, "NEW_ORDER_HOLD", "정보가 바뀜", null); return "ok"; });
                assertThat(r.get(1)).isEqualTo("ok");
                if (r.get(0) instanceof ErrorCode c) { assertThat(c).isEqualTo(ErrorCode.SUPPLIER_BANK_ACCOUNT_STATE_CONFLICT); assertThat(status(a)).isEqualTo("REGISTERED"); }
                else assertThat(jdbc.queryForObject("SELECT VERIFICATION_CONTACT_CONFIRMED_AT FROM SCM_SUPPLIER_BANK_ACCOUNT WHERE SUPPLIER_BANK_ACCOUNT_ID = ?", java.time.LocalDateTime.class, a)).isEqualTo(NOW.minusDays(80));
            }
        }
    }

    // ---------------------------------------------------------------- 남는 것

    /** 이 값이 든 (표.칸) 전부. 글자 칸과 이진 칸을 모두 본다 */
    private Set<String> where(String needle) {
        Set<String> out = new TreeSet<>();
        for (Map<String, Object> c : jdbc.queryForList("SELECT c.TABLE_NAME t, c.COLUMN_NAME c FROM information_schema.COLUMNS c JOIN information_schema.TABLES x ON x.TABLE_SCHEMA = c.TABLE_SCHEMA AND x.TABLE_NAME = c.TABLE_NAME"
                + " WHERE c.TABLE_SCHEMA = DATABASE() AND x.TABLE_TYPE = 'BASE TABLE' AND c.DATA_TYPE IN ('char', 'varchar', 'text', 'mediumtext', 'longtext', 'json', 'binary', 'varbinary', 'blob', 'longblob')"))
            if (jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM `" + c.get("t") + "` WHERE LOCATE(CAST(? AS BINARY), CAST(`" + c.get("c") + "` AS BINARY)) > 0)", Integer.class, needle) == 1) out.add(c.get("t") + "." + c.get("c"));
        return out;
    }

    @Test
    @DisplayName("[23] 전체 번호는 DB와 기록 어디에도 없다. 파기한 뒤에는 예금주와 통화한 사람의 이름도 남지 않는다")
    void nothingLeft(CapturedOutput out) {
        long sp = supplier("SME");
        String no = NOS.get(3);
        long a = as(CLERK, () -> accounts.register(CLERK, new AccountForm(sp, null, "KRW", "002", null, no, "예금주둘리", "대표 고길동 개인 이름의 계좌", NOW.minusDays(1), "마이콜 과장이 메일로 알려 옴")));
        code(BUYER, () -> { var x = accounts.verify(BUYER, a, aver(a), heard("00000000404568"), null); if (!x.matched()) throw new BusinessException(ErrorCode.SUPPLIER_BANK_ACCOUNT_NUMBER_MISMATCH, "다름"); return null; }, ErrorCode.SUPPLIER_BANK_ACCOUNT_NUMBER_MISMATCH);
        as(BUYER, () -> accounts.verify(BUYER, a, aver(a), new VerifyForm(no, "PHONE", "CONTRACT", null, "02-1234-5678", NOW.minusDays(60), "도우너 팀장이 번호를 불러 줌"), null));
        as(BOSS, () -> { accounts.approve(BOSS, a, aver(a)); return null; });
        assertThat(where(no)).as("맞는 번호").isEmpty();
        assertThat(where("00000000404568")).as("틀리게 넣은 번호").isEmpty();
        assertThat(out.getAll()).doesNotContain(no).doesNotContain("00000000404568");
        older(a);
        as(BOSS, () -> { accounts.end(a, aver(a), "거래를 마침. 또치 부장과 통화"); return null; });
        jdbc.update("UPDATE SCM_SUPPLIER_BANK_ACCOUNT SET PII_RETENTION_END_DT = ? WHERE SUPPLIER_BANK_ACCOUNT_ID = ?", NOW.toLocalDate(), a);
        assertThat(as(BOSS, () -> accounts.purge(a))).isTrue();
        Map<String, Set<String>> left = new TreeMap<>();
        for (String who : List.of("예금주둘리", "고길동", "마이콜", "도우너", "또치")) if (!where(who).isEmpty()) left.put(who, where(who));
        assertThat(left).as("파기한 뒤 남은 이름").isEmpty();
    }

    @Test
    @DisplayName("[23] 사유에 계좌번호나 전화번호를 줄표로 끊어 적어도 받지 않는다")
    void numbersInText() {
        long sp = supplier("SME");
        List<String> passed = new ArrayList<>();
        for (String t : List.of("새 번호 0000-0000-2023-45", "전화 010-1234-5678로 확인", "번호는 00000 00020 2345", "새 번호 ００００００００２０２３４５"))
            if ("OK".equals(tried(CLERK, () -> accounts.register(CLERK, new AccountForm(sp, null, "KRW", "002", null, NOS.get(1), "시험 예금주", "까닭", NOW.minusDays(1), t))))) passed.add(t);
        assertThat(passed).isEmpty();
        // 날짜와 짧은 숫자는 적을 수 있어야 한다
        for (String t : List.of("2026-12-01에 메일로 받음", "3층 재무팀, 12월 5일 14시 30분 통화")) assertThat(tried(CLERK, () -> accounts.register(CLERK, new AccountForm(sp, null, "KRW", "002", null, NOS.get(1), "시험 예금주", "까닭", NOW.minusDays(1), t)))).as(t).isEqualTo("OK");
    }
}
