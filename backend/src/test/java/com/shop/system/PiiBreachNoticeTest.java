package com.shop.system;

import com.shop.TestcontainersConfiguration;
import com.shop.common.web.BusinessException;
import com.shop.system.service.PiiBreachService;
import com.shop.system.service.PiiBreachService.Content;
import com.shop.system.service.PiiBreachService.Incident;
import com.shop.system.service.PiiBreachService.NoticeRequest;
import com.shop.system.service.PiiBreachService.Requested;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.ByteArrayOutputStream;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 유출 의심·확정·추가·유출 아님 통지 (1차 안정화 STB-99, 개인정보 보호법 34조, 시행령 39조~39조의3).
 * 합성 회원(테스트 데이터 1·2·3)과 대기 행까지만 본다. 실제 개인정보도 실제 발송도 쓰지 않는다. 관리자 1 최고 관리자(보냄), 3·7은 올리는 사람.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class PiiBreachNoticeTest {

    static final String M1 = "M4821097365", M2 = "M1093847562", M3 = "M7730291845";
    static final String IP = "127.0.0.1";
    static final Content FULL = new Content("이름, 휴대폰 번호", "12월 25일 10시경", "내려받은 명단 파일을 잘못 보냄", "사칭 문자의 링크를 누르지 않기",
            "받은 사람에게 삭제 요청", "고객센터로 피해 신고 접수", "손해배상 청구와 분쟁조정 신청", "개인정보 보호 담당 02-0000-0000");
    static final Content NO_RIGHTS = new Content("이름, 휴대폰 번호", "12월 25일 10시경", "관리자 화면에 낯선 접속", "비밀번호 바꾸기",
            "접속 차단", "고객센터로 피해 신고 접수", null, "개인정보 보호 담당 02-0000-0000");

    @Autowired PiiBreachService breaches;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired Clock clock;

    @Test
    @DisplayName("의심 → 확정: 의심은 6호 없이 보내고, 확정은 6호를 채워야 보낸다. 확정 뒤 의심은 못 보내고, 확정된 사람 밖의 의심 통지 대상에게만 유출 아님, 추가 통지는 두 번 모두 나간다")
    void suspectedThenConfirmed() {
        String no = register("SUSPECTED", NO_RIGHTS, now().minusHours(1));
        assertThat(breaches.detail(no).allowedKinds()).containsExactly("SUSPECTED");
        conflict(() -> request(no, "CONFIRMED", null, M1), "보낼 수 없습니다");
        Requested r = request(no, "SUSPECTED", null, M1, M2);
        send(no, r);
        assertThat(sentTo("SYS_PII_BREACH_SUSPECTED:" + no + ":")).containsExactly(1L, 2L);
        assertThat(jdbc.queryForObject("SELECT t.BODY_CN FROM SYS_NOTIFICATION_SEND s JOIN SYS_NOTIFICATION_TEMPLATE t ON t.NOTIFICATION_TEMPLATE_ID = s.NOTIFICATION_TEMPLATE_ID"
                + " WHERE s.SEND_KEY_VAL = ?", String.class, "SYS_PII_BREACH_SUSPECTED:" + no + ":1")).contains("확정되면 다시 알려");
        // 같은 사람을 다시 올리면 새 사람만 남고, 모두 받은 사람이면 거절
        invalid(() -> request(no, "SUSPECTED", null, M1), "이미 보냈습니다");
        Requested again = request(no, "SUSPECTED", null, M1, M3);
        assertThat(again.targetCnt()).isEqualTo(1);
        assertThat(again.alreadyNotifiedCnt()).isEqualTo(1);

        breaches.changeStatus(3, no, "CONFIRMED", now(), "접속 기록에서 내려받은 것을 확인", IP);
        assertThat(breaches.detail(no).pending().usable()).isFalse();   // 상태가 바뀌면 올려 둔 의심 대상은 쓸 수 없다
        conflict(() -> send(no, again), "다시 올려");
        conflict(() -> request(no, "SUSPECTED", null, M3), "보낼 수 없습니다");
        conflict(() -> request(no, "CONFIRMED", null, M1), "손해배상·분쟁조정");
        conflict(() -> request(no, "NOT_LEAKED", "유출 없음"), "보낼 수 없습니다");   // 확정 통지가 먼저
        breaches.updateContent(3, no, new Content(null, null, null, null, null, null, "손해배상 청구와 분쟁조정 신청", null), IP);
        send(no, request(no, "CONFIRMED", null, M1));
        assertThat(sentTo("SYS_PII_BREACH_NOTICE:" + no + ":")).containsExactly(1L);
        assertThat(breaches.detail(no).awaitingResultCnt()).isEqualTo(1);   // 의심만 받고 남은 2번

        send(no, request(no, "NOT_LEAKED", "접속 기록 대조 결과 내려받은 자료에 없음"));
        assertThat(sentTo("SYS_PII_BREACH_NOT_LEAKED:" + no + ":")).containsExactly(2L);
        assertThat(breaches.detail(no).awaitingResultCnt()).isZero();
        conflict(() -> request(no, "NOT_LEAKED", "다시"), "보낼 수 없습니다");

        invalid(() -> request(no, "ADDITIONAL", " "), "추가로 확인된 내용");
        send(no, request(no, "ADDITIONAL", "주소도 함께 유출된 것을 확인"));
        send(no, request(no, "ADDITIONAL", "받은 파일의 삭제를 확인"));
        assertThat(sentTo("SYS_PII_BREACH_ADDITIONAL:" + no + ":")).containsExactly(1L, 1L);
        assertThat(breaches.detail(no).notices()).extracting(PiiBreachService.Notice::kind)
                .containsExactly("SUSPECTED", "CONFIRMED", "NOT_LEAKED", "ADDITIONAL", "ADDITIONAL");
        assertThat(breaches.detail(no).notices()).allSatisfy(n -> assertThat(n.waitingCnt()).isEqualTo(n.requestedCnt()));
    }

    @Test
    @DisplayName("확정 통지에 의심 통지를 받은 사람 모두 넣기, 의심 → 유출 아님은 의심 통지를 받은 사람에게만 가고 확정·추가는 못 보낸다")
    void includeSuspectedAndNotLeaked() {
        String a = register("SUSPECTED", FULL, now().minusHours(1));
        send(a, request(a, "SUSPECTED", null, M1, M2));
        breaches.changeStatus(3, a, "CONFIRMED", now(), "확인", IP);
        send(a, breaches.request(3, a, new NoticeRequest("CONFIRMED", excel(M3), null, true, null, null, false), IP));
        assertThat(sentTo("SYS_PII_BREACH_NOTICE:" + a + ":")).containsExactly(1L, 2L, 3L);

        String b = register("SUSPECTED", NO_RIGHTS, now().minusHours(1));
        send(b, request(b, "SUSPECTED", null, M2));
        breaches.changeStatus(3, b, "NOT_LEAKED", now(), "시험 접속으로 확인", IP);
        conflict(() -> breaches.changeStatus(3, b, "CONFIRMED", now(), "다시", IP), "유출 의심인 사고만");
        conflict(() -> request(b, "CONFIRMED", null, M1), "보낼 수 없습니다");
        send(b, request(b, "NOT_LEAKED", "시험 접속으로 확인"));
        assertThat(sentTo("SYS_PII_BREACH_NOT_LEAKED:" + b + ":")).containsExactly(2L);
        step(b, "CLOSED", "끝");
        conflict(() -> request(b, "NOT_LEAKED", "또"), "종결");
    }

    @Test
    @DisplayName("STB-99 전에 등록된 사고(새 두 항목이 빔)는 채우기 전에 대상도 못 올리고 이미 올린 대상도 못 보낸다. 예전에 보낸 사람은 다시 받지 않는다")
    void oldIncident() {
        String no = "PIB20261101-01";
        String at = "2026-11-01 10:00:00";
        try {
            old(no, 3, at, "{\"incidentNo\":\"" + no + "\",\"step\":\"DETECTED\",\"detectedDt\":\"2026-11-01\",\"title\":\"예전 사고\",\"leakedItems\":\"이름\",\"leakedAtDesc\":\"10시\","
                    + "\"causeDesc\":\"잘못 보냄\",\"measuresDesc\":\"삭제 요청\",\"remedyDesc\":\"신고 접수\",\"contactDesc\":\"02-0000-0000\"}");
            old(no, 3, "2026-11-01 11:00:00", "{\"incidentNo\":\"" + no + "\",\"step\":\"NOTICE_REQUESTED\",\"downloadAccessLogIds\":[],\"unknownMemberNos\":[],\"targetMemberIds\":[1]}");
            PiiBreachService.Detail d = breaches.detail(no);
            assertThat(d.leakStatus()).isEqualTo("CONFIRMED");
            assertThat(d.confirmedAt()).isNull();   // 남기지 않은 시각을 처음 안 때로 채우지 않는다
            assertThat(d.missingItems().get("CONFIRMED")).containsExactly("고객이 피해를 줄이는 방법", "손해배상·분쟁조정 등 권리와 행사 방법");
            conflict(() -> breaches.send(1, no, d.pending().noticeRequestLogId(), 1, IP), "고객이 피해를 줄이는 방법");
            conflict(() -> request(no, "CONFIRMED", null, M2), "권리와 행사 방법");
            old(no, 1, "2026-11-01 12:00:00", "{\"incidentNo\":\"" + no + "\",\"step\":\"NOTICE_SENT\",\"requestedCnt\":1,\"noticeRequestLogTargetCnt\":1}");
            breaches.updateContent(3, no, new Content(null, null, null, "비밀번호 바꾸기", null, null, "분쟁조정 신청", null), IP);
            Requested r = request(no, "CONFIRMED", null, M1, M2);
            assertThat(r.targetCnt()).isEqualTo(1);   // 예전에 받은 1번은 빠진다
            send(no, r);
            assertThat(sentTo("SYS_PII_BREACH_NOTICE:" + no + ":")).containsExactly(2L);
        } finally {
            jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL LIKE ?", "SYS_PII_BREACH_NOTICE:" + no + ":%");
            jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE ACTION_TYPE_CD = 'PII_BREACH_RESPONSE' AND JSON_UNQUOTE(JSON_EXTRACT(REFERENCE_JSON, '$.incidentNo')) = ?", no);
        }
    }

    @Test
    @DisplayName("72시간: 1분 전이면 늦지 않고 1분 지나면 늦다. 늦어도 통지는 막지 않고 까닭이 빠졌다고 남길 때까지 알린다. 의심 통지를 보냈든 안 보냈든 확정해도 처음 안 때부터 센다")
    void deadline() {
        String in = register("CONFIRMED", FULL, now().minusHours(72).plusMinutes(1));
        assertThat(due(in, "CONFIRMED").overdue()).isFalse();
        send(in, request(in, "CONFIRMED", null, M1));

        String late = register("CONFIRMED", FULL, now().minusHours(72).minusMinutes(1));
        assertThat(due(late, "CONFIRMED").overdue()).isTrue();
        Requested r = request(late, "CONFIRMED", null, M1);
        send(late, r);   // 까닭이 없어도 통지는 나간다 (유출기한-1, 사용자 12:08)
        assertThat(sentTo("SYS_PII_BREACH_NOTICE:" + late + ":")).containsExactly(1L);
        assertThat(breaches.detail(late).delayReasonMissing()).containsExactly("CONFIRMED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_ADMIN_ACTION_LOG WHERE JSON_UNQUOTE(JSON_EXTRACT(REFERENCE_JSON, '$.incidentNo')) = ? AND JSON_EXTRACT(REFERENCE_JSON, '$.late') = TRUE", Integer.class, late)).isEqualTo(1);
        invalid(() -> delay(late, "CONFIRMED", null), "늦은 까닭이 아닙니다");
        delay(late, "CONFIRMED", "URGENT_ACTION");
        assertThat(breaches.detail(late).delayReasonMissing()).isEmpty();
        assertThat(breaches.detail(late).delayReasons()).containsEntry("CONFIRMED", "URGENT_ACTION");
        assertThat(breaches.detail(in).delayReasonMissing()).isEmpty();

        String twice = register("SUSPECTED", FULL, now().minusHours(80));
        invalid(() -> delay(twice, "SUSPECTED", "URGENT_ACTION"), "부득이한 사유");   // 긴급한 조치는 확정 통지에만 있는 까닭이다
        delay(twice, "SUSPECTED", "NOT_LEGAL");
        assertThat(breaches.detail(twice).delayReasonMissing()).isEmpty();
        breaches.changeStatus(3, twice, "CONFIRMED", now(), "확인", IP);
        Requested tr = request(twice, "CONFIRMED", null, M1);
        assertThat(breaches.detail(twice).delayReasonMissing()).as("의심 때 적은 까닭은 확정 통지에 쓰이지 않는다").containsExactly("CONFIRMED");
        send(twice, tr);
        step(twice, "REPORTED", "신고 접수");
        assertThat(breaches.detail(twice).delayReasonMissing()).containsExactly("CONFIRMED", "REPORT");
        invalid(() -> delay(twice, "REPORT", "URGENT_ACTION"), "부득이한 사유");
        delay(twice, "REPORT", "UNAVOIDABLE");
        assertThat(breaches.detail(twice).delayReasonMissing()).containsExactly("CONFIRMED");

        LocalDateTime known = now().minusHours(50);
        String s = register("SUSPECTED", FULL, known);
        breaches.changeStatus(3, s, "CONFIRMED", now(), "확인", IP);
        assertThat(due(s, "CONFIRMED").dueAt()).isEqualTo(known.withNano(0).plusHours(72));
        // 의심 통지를 보낸 뒤에 확정해도 다시 세지 않는다 (사용자 지시 12-25 11:54)
        String t = register("SUSPECTED", FULL, known);
        send(t, request(t, "SUSPECTED", null, M1));
        breaches.changeStatus(3, t, "CONFIRMED", now(), "확인", IP);
        assertThat(due(t, "CONFIRMED").dueAt()).isEqualTo(known.withNano(0).plusHours(72));
        assertThat(breaches.detail(t).reportDueAt()).isEqualTo(known.withNano(0).plusHours(72));
        assertThat(breaches.list()).filteredOn(x -> t.equals(x.get("incidentNo"))).singleElement()
                .satisfies(x -> assertThat(x.get("nextDueAt")).isEqualTo(due(t, "CONFIRMED").dueAt()));
    }

    @Test
    @DisplayName("시각 넷을 따로 남긴다: 처음 안 때, 의심한 때, 확정한 때, 추가로 확인한 때. 순서가 틀리거나 앞날이거나 비면 거절하고, 의심 없이 확정하면 의심한 때는 비운다")
    void fourTimes() {
        LocalDateTime known = now().minusHours(10).withNano(0), sus = known.plusHours(2), conf = known.plusHours(5), found = known.plusHours(8);
        invalid(() -> breaches.register(3, new Incident(known, "SUSPECTED", null, "시험", null, FULL), IP), "의심한 때");
        invalid(() -> breaches.register(3, new Incident(known, "SUSPECTED", known.minusMinutes(1), "시험", null, FULL), IP), "의심한 때");
        String no = breaches.register(3, new Incident(known, "SUSPECTED", sus, "시험", null, FULL), IP).incidentNo();
        invalid(() -> breaches.changeStatus(3, no, "CONFIRMED", sus.minusMinutes(1), "확인", IP), "확정한 때");
        invalid(() -> breaches.changeStatus(3, no, "CONFIRMED", now().plusMinutes(5), "확인", IP), "확정한 때");
        breaches.changeStatus(3, no, "CONFIRMED", conf, "확인", IP);
        send(no, request(no, "CONFIRMED", null, M1));
        invalid(() -> breaches.request(3, no, new NoticeRequest("ADDITIONAL", null, null, false, "더 확인함", null, false), IP), "추가로 확인한 때");
        breaches.request(3, no, new NoticeRequest("ADDITIONAL", null, null, false, "더 확인함", found, false), IP);
        PiiBreachService.Detail d = breaches.detail(no);
        assertThat(List.of(d.detectedAt(), d.suspectedAt(), d.confirmedAt(), d.lastFoundAt())).containsExactly(known, sus, conf, found);
        assertThat(d.dues()).filteredOn(x -> !"ADDITIONAL".equals(x.kind())).isNotEmpty().allSatisfy(x -> assertThat(x.dueAt()).isEqualTo(known.plusHours(72)));
        assertThat(breaches.detail(register("CONFIRMED", FULL, known)).suspectedAt()).isNull();
    }

    @Test
    @DisplayName("추가로 확인한 것은 추가 통지를 보낼 때까지 지금 보낼 일로 남는다. 대상을 올린 뒤 또 확인하면 다시 올려야 하고, 확정 통지 전에는 통지 내용에 담게 한다")
    void additionalFound() {
        LocalDateTime known = now().minusHours(20).withNano(0);
        String no = register("CONFIRMED", FULL, known);
        conflict(() -> found(no, known.plusHours(1), "주소도 유출"), "확정 통지에 함께");
        send(no, request(no, "CONFIRMED", null, M1));
        assertThat(breaches.detail(no).dues()).extracting(PiiBreachService.Due::kind).containsExactly("CONFIRMED");
        found(no, known.plusHours(5), "주소도 유출");
        assertThat(due(no, "ADDITIONAL").sentAt()).isNull();
        assertThat(due(no, "ADDITIONAL").overdue()).isTrue();
        assertThat(breaches.list()).filteredOn(x -> no.equals(x.get("incidentNo"))).singleElement().satisfies(x -> assertThat(x.get("nextDueKind")).isEqualTo("ADDITIONAL"));
        Requested r = request(no, "ADDITIONAL", "주소도 유출된 것을 확인");
        found(no, known.plusHours(6), "생년월일도 유출");
        conflict(() -> send(no, r), "다시 올려");   // 새로 확인한 것이 빠진 글이 나가고 경보가 꺼지지 않게
        assertThat(due(no, "ADDITIONAL").dueAt()).as("먼저 확인한 때").isEqualTo(known.plusHours(5));
        send(no, request(no, "ADDITIONAL", "주소와 생년월일도 유출된 것을 확인"));
        assertThat(breaches.detail(no).dues()).extracting(PiiBreachService.Due::kind).containsExactly("CONFIRMED");
        invalid(() -> found(no, now().plusHours(1), "앞날"), "추가로 확인한 때");
    }

    @Test
    @DisplayName("등록: 확정에 6호가 비거나 개인정보로 보이는 값이 있으면 거절, 1·2호는 확인 중으로도 등록. 완성된 글이 채널 한도를 넘거나 쓰는 문구에 법정 항목이 빠지면 한 건도 안 보낸다")
    void refusals() {
        invalid(() -> register("CONFIRMED", NO_RIGHTS, now()), "권리와 행사 방법");
        invalid(() -> register("CONFIRMED", with("이름(홍길동 010-1234-5678)", "사칭 주의"), now()), "개인정보로 보이는 값");
        invalid(() -> register("CONFIRMED", with("이름, qa@example.com", "사칭 주의"), now()), "개인정보로 보이는 값");
        invalid(() -> register("NOT_LEAKED", FULL, now()), "상태");
        invalid(() -> register("CONFIRMED", FULL, now().plusMinutes(5)), "안 시각");
        register("CONFIRMED", with("확인 중", "사칭 주의"), now());

        String longOne = register("CONFIRMED", with("이름", "가".repeat(950)), now());
        conflict(() -> request(longOne, "CONFIRMED", null, M1), "한도 1,000자");

        String no = register("CONFIRMED", FULL, now());
        Requested r = request(no, "CONFIRMED", null, M1);
        tx.executeWithoutResult(t -> {
            jdbc.update("UPDATE SYS_NOTIFICATION_TEMPLATE SET BODY_CN = REPLACE(BODY_CN, '#{권리행사방법}', '') WHERE NOTIFICATION_TYPE_CD = 'SYS_PII_BREACH_NOTICE'"
                    + " AND NOTIFICATION_CHANNEL_CD = 'EMAIL' AND USE_END_AT IS NULL");
            conflict(() -> send(no, r), "EMAIL 문구에 빠진 항목: 권리행사방법");
            t.setRollbackOnly();
        });
        assertThat(sentTo("SYS_PII_BREACH_NOTICE:" + no + ":")).isEmpty();
    }

    @Test
    @DisplayName("단계 기록은 저장과 함께 커밋되고 함께 취소된다: 등록, 내용, 상태, 담당자, 대상, 발송을 하고 되돌리면 하나도 남지 않는다")
    void stepsRollBackTogether() {
        long before = maxLog();
        tx.executeWithoutResult(t -> {
            String no = register("SUSPECTED", NO_RIGHTS, now());
            breaches.updateContent(3, no, with("이름, 주소", "비밀번호 바꾸기"), IP);
            breaches.assign(3, no, 1, IP);
            breaches.changeStatus(3, no, "CONFIRMED", now(), "확인", IP);
            send(no, request(no, "CONFIRMED", null, M1));
            assertThat(maxLogCount(before)).isEqualTo(6);
            assertThat(sentTo("SYS_PII_BREACH_NOTICE:" + no + ":")).hasSize(1);
            t.setRollbackOnly();
        });
        assertThat(maxLogCount(before)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND s WHERE s.NOTIFICATION_TYPE_CD LIKE 'SYS\\_PII\\_BREACH%'"
                + " AND NOT EXISTS (SELECT 1 FROM SYS_ADMIN_ACTION_LOG l WHERE l.ACTION_TYPE_CD = 'PII_BREACH_RESPONSE'"
                + " AND JSON_UNQUOTE(JSON_EXTRACT(l.REFERENCE_JSON, '$.incidentNo')) = SUBSTRING_INDEX(SUBSTRING_INDEX(s.SEND_KEY_VAL, ':', 2), ':', -1))", Integer.class)).isZero();
    }

    @Test
    @DisplayName("동시성: 보내는 동안 올린 새 대상은 다음 통지로 남아 빠지지 않고, 올리는 동안 보내려 하면 화면에서 본 대상과 달라 거절된다")
    void requestWhileSending() throws Exception {
        String no = register("CONFIRMED", FULL, now());
        Requested first = request(no, "CONFIRMED", null, M1);
        CountDownLatch sent = new CountDownLatch(1), go = new CountDownLatch(1);
        CompletableFuture<Void> sending = CompletableFuture.runAsync(() -> tx.executeWithoutResult(t -> {
            send(no, first);
            sent.countDown();
            await(go);
        }));
        await(sent);
        CompletableFuture<Requested> uploading = CompletableFuture.supplyAsync(() -> request(no, "CONFIRMED", null, M1, M2));
        Thread.sleep(500);
        assertThat(uploading.isDone()).isFalse();   // 발송이 커밋될 때까지 기다린다
        go.countDown();
        sending.get(20, TimeUnit.SECONDS);
        Requested second = uploading.get(20, TimeUnit.SECONDS);
        assertThat(second.targetCnt()).isEqualTo(1);
        assertThat(breaches.detail(no).pending().usable()).isTrue();

        CountDownLatch up = new CountDownLatch(1), go2 = new CountDownLatch(1);
        CompletableFuture<Requested> replacing = CompletableFuture.supplyAsync(() -> tx.execute(t -> {
            Requested r = request(no, "CONFIRMED", null, M2, M3);
            up.countDown();
            await(go2);
            return r;
        }));
        await(up);
        CompletableFuture<Void> stale = CompletableFuture.runAsync(() -> conflict(() -> send(no, second), "다시 올렸습니다"));
        Thread.sleep(500);
        assertThat(stale.isDone()).isFalse();
        go2.countDown();
        Requested third = replacing.get(20, TimeUnit.SECONDS);
        stale.get(20, TimeUnit.SECONDS);
        send(no, third);
        assertThat(sentTo("SYS_PII_BREACH_NOTICE:" + no + ":")).containsExactly(1L, 2L, 3L);
        conflict(() -> send(no, third), "먼저 올려야");
    }

    @Test
    @DisplayName("올린 사람은 네 종류 모두 보낼 수 없고, 담당자는 권한 있는 관리자만, 탈퇴한 회원은 연락할 수 없는 사람으로 센다")
    void rules() {
        String no = register("CONFIRMED", FULL, now());
        Requested mine = breaches.request(1, no, new NoticeRequest("CONFIRMED", excel(M1), null, false, null, null, false), IP);
        assertThatThrownBy(() -> breaches.send(1, no, mine.adminActionLogId(), 1, IP)).hasMessageContaining("올린 관리자는 보낼 수 없습니다");
        send(no, request(no, "CONFIRMED", null, M1));
        Requested add = breaches.request(1, no, new NoticeRequest("ADDITIONAL", null, null, false, "더 확인함", now(), false), IP);
        assertThatThrownBy(() -> breaches.send(1, no, add.adminActionLogId(), 1, IP)).hasMessageContaining("올린 관리자는 보낼 수 없습니다");
        invalid(() -> breaches.assign(3, no, 9, IP), "권한이 있는");
        breaches.assign(3, no, 1, IP);
        assertThat(breaches.detail(no).responsibleAdminUserId()).isEqualTo(1L);
        String gone = jdbc.queryForObject("SELECT MEMBER_NO FROM MBR_MEMBER WHERE MEMBER_STATUS_CD = 'WITHDRAWN' ORDER BY MEMBER_ID LIMIT 1", String.class);
        Requested r = request(no, "CONFIRMED", null, M2, gone);
        assertThat(r.targetCnt()).isEqualTo(2);
        assertThat(r.unreachableCnt()).isEqualTo(1);
    }

    @Test
    @DisplayName("확정 통지를 두 번에 나눠 보내는 사이에는 유출 아님을 올릴 수 없다: 모두 보냈다고 밝혀야 하고 그 말이 기록에 남는다")
    void notLeakedNeedsAllConfirmedSent() {
        String no = register("SUSPECTED", FULL, now().minusHours(1));
        send(no, request(no, "SUSPECTED", null, M1, M2, M3));
        breaches.changeStatus(3, no, "CONFIRMED", now(), "확인", IP);
        send(no, request(no, "CONFIRMED", null, M1));
        NoticeRequest silent = new NoticeRequest("NOT_LEAKED", null, null, false, "자료에 없음", null, false);
        conflict(() -> breaches.request(3, no, silent, IP), "받지 않은 2명");
        request(no, "CONFIRMED", null, M2);   // 올렸으나 아직 보내지 않음
        Requested early = request(no, "NOT_LEAKED", "자료에 없음");   // 모두 보냈다고 잘못 밝혀도 올라간 2번은 서버가 뺀다
        assertThat(jdbc.queryForObject("SELECT CAST(JSON_EXTRACT(REFERENCE_JSON, '$.targetMemberIds') AS CHAR) FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID = ?", String.class, early.adminActionLogId())).isEqualTo("[3]");
        send(no, request(no, "CONFIRMED", null, M2));   // 나눠 보낸 두 번째
        conflict(() -> breaches.request(3, no, silent, IP), "받지 않은 1명");
        Requested r = request(no, "NOT_LEAKED", "자료에 없음");
        assertThat(jdbc.queryForObject("SELECT JSON_EXTRACT(REFERENCE_JSON, '$.allConfirmedSent') FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID = ?", String.class, r.adminActionLogId())).isEqualTo("true");
        send(no, r);
        assertThat(sentTo("SYS_PII_BREACH_NOT_LEAKED:" + no + ":")).containsExactly(3L);

        String all = register("SUSPECTED", FULL, now().minusHours(1));
        send(all, request(all, "SUSPECTED", null, M1, M2));
        breaches.changeStatus(3, all, "CONFIRMED", now(), "확인", IP);
        send(all, request(all, "CONFIRMED", null, M1));
        request(all, "CONFIRMED", null, M2);
        conflict(() -> request(all, "NOT_LEAKED", "자료에 없음"), "확정 통지를 먼저");
    }

    @Test
    @DisplayName("회원번호 칸에 이메일이나 전화번호를 붙인 엑셀은 줄 번호만 알리고 거절하며, 오류 글과 작업 로그에 그 값이 없다")
    void wrongExcelLeavesNoPersonalInfo() {
        String no = register("CONFIRMED", FULL, now());
        long before = maxLog();
        assertThatThrownBy(() -> request(no, "CONFIRMED", null, M1, "leaked.person@example.com", "010-0000-1234"))
                .isInstanceOfSatisfying(BusinessException.class, e -> {
                    assertThat(e.code().name()).isEqualTo("EXCEL_ROWS_INVALID");
                    assertThat(e.getMessage() + e.properties()).containsPattern("3|4").doesNotContain("leaked.person").doesNotContain("0000-1234");
                });
        assertThat(maxLogCount(before)).isZero();
    }

    @Test
    @DisplayName("발송 결과: 이메일은 접수가 마지막 결과라 결과 확인 일시가 있으면 도달로 세고, 아직 확인하지 않은 접수는 기다림, 실패는 마지막 시도로 센다")
    void results() {
        String no = register("CONFIRMED", FULL, now());
        send(no, request(no, "CONFIRMED", null, M1, M2, M3));
        String key = "SYS_PII_BREACH_NOTICE:" + no + ":";
        tx.executeWithoutResult(t -> {
            String accepted = "UPDATE SYS_NOTIFICATION_SEND SET NOTIFICATION_SEND_STATUS_CD = 'ACCEPTED', VENDOR_ACCEPTED_AT = NOW(6), EXTERNAL_VENDOR_ID = 5,"
                    + " VENDOR_REQUEST_NO = CONCAT('T-', NOTIFICATION_SEND_ID), CONTENT_HASH = UNHEX(SHA2('x', 256))";
            jdbc.update(accepted + ", NOTIFICATION_CHANNEL_CD = 'EMAIL', NOTIFICATION_TEMPLATE_ID = (SELECT NOTIFICATION_TEMPLATE_ID FROM SYS_NOTIFICATION_TEMPLATE"
                    + " WHERE NOTIFICATION_TYPE_CD = 'SYS_PII_BREACH_NOTICE' AND NOTIFICATION_CHANNEL_CD = 'EMAIL' AND USE_END_AT IS NULL),"
                    + " RESULT_CONFIRMED_AT = NOW(6), RETAIN_UNTIL_AT = NOW(6) + INTERVAL 60 MONTH WHERE SEND_KEY_VAL = ?", key + 1);
            jdbc.update(accepted + " WHERE SEND_KEY_VAL = ?", key + 2);
            PiiBreachService.Notice n = breaches.detail(no).notices().get(0);
            assertThat(List.of(n.deliveredCnt(), n.waitingCnt(), n.failedCnt())).containsExactly(1L, 2L, 0L);
            t.setRollbackOnly();
        });
    }

    // ----------------------------------------------------------------

    private String register(String status, Content c, LocalDateTime detectedAt) {
        return breaches.register(3, new Incident(detectedAt, status, detectedAt, "시험 사고", null, c), IP).incidentNo();
    }

    private Requested request(String no, String kind, String desc, String... memberNos) {
        return breaches.request(3, no, new NoticeRequest(kind, memberNos.length == 0 ? null : excel(memberNos), null, false, desc, "ADDITIONAL".equals(kind) ? now() : null, true), IP);
    }

    private void step(String no, String step, String memo) {
        breaches.step(3, no, new PiiBreachService.StepInput(step, memo, null, null, null), IP);
    }

    private void delay(String no, String delayFor, String cd) {
        breaches.step(3, no, new PiiBreachService.StepInput("DELAY_REASON", "늦은 까닭 설명", delayFor, cd, null), IP);
    }

    private void found(String no, LocalDateTime at, String memo) {
        breaches.step(3, no, new PiiBreachService.StepInput("ADDITIONAL_FOUND", memo, null, null, at), IP);
    }

    private void send(String no, Requested r) {
        assertThat(breaches.send(1, no, r.adminActionLogId(), r.targetCnt(), IP).requestedCnt()).isEqualTo(r.targetCnt());
    }

    private PiiBreachService.Due due(String no, String kind) {
        return breaches.detail(no).dues().stream().filter(d -> d.kind().equals(kind)).findFirst().orElseThrow();
    }

    private List<Long> sentTo(String prefix) {
        return jdbc.queryForList("SELECT MEMBER_ID FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL LIKE ? AND SEND_ATTEMPT_SN = 1 ORDER BY MEMBER_ID", Long.class, prefix + "%");
    }

    private void old(String no, long adminUserId, String at, String json) {
        jdbc.update("INSERT INTO SYS_ADMIN_ACTION_LOG (LOGGED_AT, ADMIN_USER_ID, ACTION_TYPE_CD, SCREEN_FUNCTION_CD, REQUEST_IP, RESULT_CD, REFERENCE_JSON, ACTION_REASON_CN, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (?, ?, 'PII_BREACH_RESPONSE', 'SYS_PII_BREACH', '127.0.0.1', 'SUCCESS', ?, ?, 'SYSTEM', 'TEST')", at, adminUserId, json, "예전 기록 " + no);
    }

    private long maxLog() {
        return jdbc.queryForObject("SELECT COALESCE(MAX(ADMIN_ACTION_LOG_ID), 0) FROM SYS_ADMIN_ACTION_LOG", Long.class);
    }

    private int maxLogCount(long after) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ? AND ACTION_TYPE_CD = 'PII_BREACH_RESPONSE'", Integer.class, after);
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    private static Content with(String items, String selfProtection) {
        return new Content(items, FULL.leakedAtDesc(), FULL.causeDesc(), selfProtection, FULL.measuresDesc(), FULL.remedyDesc(), FULL.rightsDesc(), FULL.contactDesc());
    }

    private static void conflict(Runnable r, String part) {
        assertThatThrownBy(r::run).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code().name()).isEqualTo("PII_BREACH_STATE_CONFLICT")).hasMessageContaining(part);
    }

    private static void invalid(Runnable r, String part) {
        assertThatThrownBy(r::run).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code().name()).isEqualTo("AUDIT_INPUT_INVALID")).hasMessageContaining(part);
    }

    private static void await(CountDownLatch l) {
        try {
            assertThat(l.await(20, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] excel(String... memberNos) {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            XSSFSheet s = wb.createSheet("통지 대상");
            s.createRow(0).createCell(0).setCellValue("회원번호");
            for (int i = 0; i < memberNos.length; i++) s.createRow(i + 1).createCell(0).setCellValue(memberNos[i]);
            wb.write(out);
            return out.toByteArray();
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
