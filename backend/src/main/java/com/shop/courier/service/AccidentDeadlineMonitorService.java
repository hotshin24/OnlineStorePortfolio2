package com.shop.courier.service;

import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchRunner.BatchContext;
import com.shop.batch.BatchRunner.Outcome;
import com.shop.courier.domain.AccidentKind;
import com.shop.courier.mapper.AccidentMonitorMapper;
import com.shop.courier.mapper.AccidentMonitorMapper.Due;
import com.shop.delivery.DeliveryPolicy;
import com.shop.notification.domain.NotificationType;
import com.shop.notification.domain.Recipient;
import com.shop.notification.service.NotificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import java.util.TreeMap;
import java.util.function.Predicate;

/**
 * 배송 사고 기한 감시 DLV_ACCIDENT_DEADLINE_MONITOR (앱 배치 매일 09:00, 배송 DC-221 A, 배치 BT-51 A, 알림 NT-49 A). 출고와 회수의 사고를 함께 본다.
 * <ol>
 *   <li>도착한 연착의 빈 기한을 채운다. 연착은 등록할 때 도착일을 모를 수 있다 (확정설계_배송.md 2-9).</li>
 *   <li>챙길 사고를 관리자마다 모아 하루 한 통. 받는 사람은 담당 관리자, 담당이 없거나 사용 중이 아니면(구현 해석) 출고 쓰기 권한 관리자 모두.
 *       키 DLV_ACCIDENT_DEADLINE_ALERT:{기준 일자}:{관리자 ID}라서 다시 실행해도 한 통이다.</li>
 * </ol>
 * 사고가 끝나거나 기한을 챙길 때까지 날마다 다시 알린다. 알림에는 개인정보와 송장번호를 넣지 않는다.
 */
@Service
public class AccidentDeadlineMonitorService {

    public static final String JOB = "DLV_ACCIDENT_DEADLINE_MONITOR";
    private static final NotificationType ALERT = NotificationType.DLV_ACCIDENT_DEADLINE_ALERT;
    private static final Logger log = LoggerFactory.getLogger(AccidentDeadlineMonitorService.class);

    /** 챙길 까닭. 알림 글에 이 순서로 적는다 */
    enum Why {
        NOTICE("택배사 통지 기한", d -> d.notice), SUPPLEMENT("보완 제출 기한", d -> d.supplement), COMPENSATION("배상 기한 지남", d -> d.compensation),
        OBJECTION("이의 뒤 결정 없음", d -> d.objection),
        LIABILITY("책임 소멸 임박", d -> d.liability), FOLLOWUP("다음 확인", d -> d.followup);

        final String label;
        final Predicate<Due> test;

        Why(String label, Predicate<Due> test) {
            this.label = label;
            this.test = test;
        }
    }

    private record Target(AccidentKind kind, long id) {}

    private final BatchRunner runner;
    private final AccidentMonitorMapper mapper;
    private final AccidentService accidents;
    private final DeliveryPolicy policy;
    private final NotificationService notifications;
    private final TransactionTemplate tx;

    public AccidentDeadlineMonitorService(BatchRunner runner, AccidentMonitorMapper mapper, AccidentService accidents, DeliveryPolicy policy, NotificationService notifications,
                                          PlatformTransactionManager tm) {
        this.runner = runner;
        this.mapper = mapper;
        this.accidents = accidents;
        this.policy = policy;
        this.notifications = notifications;
        this.tx = new TransactionTemplate(tm);
    }

    @Scheduled(cron = "${shop.batch.schedule.dlv-accident-deadline-monitor:0 0 9 * * *}", zone = "Asia/Seoul")
    @BatchJob(JOB)
    public BatchRunRow monitor() {
        return runner.run(JOB, this::run);
    }

    private void run(BatchContext ctx) {
        LocalDate today = ctx.now().toLocalDate();
        List<Target> delays = new ArrayList<>();
        for (AccidentKind k : AccidentKind.values()) mapper.findDelaysToFill(k).forEach(id -> delays.add(new Target(k, id)));
        ctx.each(delays, t -> t.kind() + ":" + t.id(), t -> accidents.fillDelayDeadline(t.kind(), t.id()) ? Outcome.SUCCESS : Outcome.SKIPPED);

        List<Due> due = new ArrayList<>();
        for (AccidentKind k : AccidentKind.values())
            due.addAll(mapper.findDue(k, today, today.plusDays(policy.accidentNoticeAlertDays()), today.plusDays(policy.accidentSupplementAlertDays()),
                    today.plusDays(policy.accidentLiabilityAlertDays())));
        if (due.isEmpty()) return;

        Map<Long, List<Due>> byAdmin = new TreeMap<>();
        List<Due> nobody = due.stream().filter(d -> d.adminUserId == null).toList();
        due.stream().filter(d -> d.adminUserId != null).forEach(d -> byAdmin.computeIfAbsent(d.adminUserId, x -> new ArrayList<>()).add(d));
        List<Long> fallback = nobody.isEmpty() ? List.of() : notifications.activeAdminsWithPermission("DLV_SHIPMENT", "WRITE");
        for (long admin : fallback) byAdmin.computeIfAbsent(admin, x -> new ArrayList<>()).addAll(nobody);

        Map<String, Object> note = new LinkedHashMap<>();
        note.put("accidents", due.size());
        for (Why w : Why.values()) note.put(w.name().toLowerCase(), (int) due.stream().filter(w.test).count());
        note.put("without_admin", nobody.size());
        note.put("recipients", byAdmin.size());
        ctx.note("accident_deadline", note);
        if (!nobody.isEmpty() && fallback.isEmpty()) log.warn("배송 사고 기한 감시: 담당도 출고 쓰기 권한 관리자도 없는 사고 {}건", nobody.size());

        String day = today.format(DateTimeFormatter.BASIC_ISO_DATE);
        ctx.each(List.copyOf(byAdmin.keySet()), a -> "ADMIN:" + a, admin -> {
            tx.executeWithoutResult(s -> notifications.request(ALERT, Recipient.admin(admin), ALERT.name() + ":" + day + ":" + admin, null, null, vars(today, byAdmin.get(admin))));
            return Outcome.SUCCESS;
        });
    }

    /** 사고 하나가 두 까닭에 걸리면 까닭마다 센다. 사고 건수는 한 번만 */
    private static Map<String, String> vars(LocalDate today, List<Due> rows) {
        StringJoiner why = new StringJoiner(", ");
        for (Why w : Why.values()) {
            long n = rows.stream().filter(w.test).count();
            if (n > 0) why.add(w.label + " " + n + "건");
        }
        Map<String, String> m = new LinkedHashMap<>();
        m.put("기준일자", today.toString());
        m.put("사고건수", Integer.toString(rows.size()));
        m.put("사유요약", why.toString());
        return m;
    }
}
