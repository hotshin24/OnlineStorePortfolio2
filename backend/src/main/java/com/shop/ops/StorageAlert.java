package com.shop.ops;

import com.shop.notification.domain.NotificationType;
import com.shop.notification.domain.Recipient;
import com.shop.notification.service.NotificationService;
import com.shop.ops.StorageAlarm.Alarm;
import com.shop.ops.StorageAlarm.Kind;
import com.shop.ops.StorageAlarm.Level;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 저장 공간 경보를 최고 관리자에게 이메일로 (사용자 답 용량-3 A, 구현 IM-1058). 있는 배치 감시 알림(SYS_BATCH_MONITOR_ALERT)을 그대로 쓴다.
 * 같은 까닭과 같은 단계는 하루 한 번이다. 주의가 위험이 되면 같은 날에도 다시 보내고, 위험이 주의로 내려간 것은 그날 다시 알리지 않는다(화면만 바뀐다). 서버를 다시 켜거나 여러 대여도 발송 키가 두 번을 막는다.
 */
@Component
public class StorageAlert {

    private static final Logger log = LoggerFactory.getLogger(StorageAlert.class);
    private static final Map<String, String> DISK = Map.of("INTERNAL", "내장 디스크", "EXTERNAL", "외장 디스크");

    private final OpsMapper mapper;
    private final NotificationService notifications;
    private final TransactionTemplate tx;
    private final Clock clock;

    public StorageAlert(OpsMapper mapper, NotificationService notifications, PlatformTransactionManager tm, Clock clock) {
        this.mapper = mapper;
        this.notifications = notifications;
        this.tx = new TransactionTemplate(tm);
        this.clock = clock;
    }

    /** 보내지 못해도 읽는 스레드는 계속한다. 다음 시간에 다시 본다 @return 새로 요청한 수 */
    int send(List<Alarm> alarms) {
        if (alarms.isEmpty()) return 0;
        try {
            Integer n = tx.execute(s -> request(alarms));
            return n == null ? 0 : n;
        } catch (RuntimeException e) {
            log.warn("저장 공간 알림을 요청하지 못함: {}", e.getClass().getSimpleName());
            return 0;
        }
    }

    private int request(List<Alarm> alarms) {
        LocalDateTime now = LocalDateTime.now(clock);
        Long job = mapper.findBatchJobId(StorageRecordService.JOB);
        List<Long> to = mapper.findSuperAdmins(now);
        if (job == null || to.isEmpty()) {
            log.warn("저장 공간 알림을 받을 최고 관리자나 작업 행이 없음");
            return 0;
        }
        Map<Kind, List<Alarm>> by = new EnumMap<>(Kind.class);
        alarms.forEach(a -> by.computeIfAbsent(a.kind(), k -> new java.util.ArrayList<>()).add(a));
        int sent = 0;
        for (Map.Entry<Kind, List<Alarm>> e : by.entrySet()) {
            Level level = StorageAlarm.worst(e.getValue());
            String text = text(e.getKey(), level, e.getValue());
            for (long admin : to) {
                String key = key(job, e.getKey(), level, now, admin);
                if (notifications.requested(key) || level != Level.DANGER && notifications.requested(key(job, e.getKey(), Level.DANGER, now, admin))) continue;
                notifications.request(NotificationType.SYS_BATCH_MONITOR_ALERT, Recipient.admin(admin), key, "SYS_BATCH_JOB", job, Map.of("작업코드", "저장 공간", "사유", text, "실행번호", "-"));
                sent++;
            }
        }
        return sent;
    }

    private static String key(long job, Kind kind, Level level, LocalDateTime now, long admin) {
        return NotificationType.SYS_BATCH_MONITOR_ALERT.name() + ":" + job + ":STORAGE_" + kind + ":" + level + ":" + now.toLocalDate().toString().replace("-", "") + ":" + admin;
    }

    static String text(Kind kind, Level level, List<Alarm> l) {
        String who = l.stream().limit(5).map(a -> one(kind, a)).collect(Collectors.joining(", ")) + (l.size() > 5 ? " 외 " + (l.size() - 5) + "건" : "");
        return switch (level) { case DANGER -> "위험: "; case WARN -> "주의: "; case UNKNOWN -> "확인할 수 없음: "; } + who;
    }

    private static String one(Kind kind, Alarm a) {
        String t = a.target() == null ? "" : DISK.getOrDefault(a.target(), a.target()) + " ";
        return t + switch (kind) {
            case DISK_FREE -> "남은 공간 " + a.value() + "%";
            case DISK_FREE_BYTES -> String.format(Locale.ROOT, "남은 공간 %.1fGiB", a.value() / (1L << 30));
            case DISK_DAYS -> "지금처럼 늘면 " + a.value().longValue() + "일 뒤 가득 참";
            case DISK_UNREADABLE -> "디스크를 잴 수 없음";
            case COLLECT_STOPPED -> "바깥 수집이 멈춤 (디스크와 백업을 알 수 없음)";
            case BACKUP_NONE -> "백업이 없음";
            case BACKUP_OLD -> "마지막 백업 뒤 " + a.value().longValue() + "일";
            case BACKUP_UNFINISHED -> "끝나지 않은 백업 파일 " + a.value().longValue() + "개";
            case BACKUP_PLACE_UNREADABLE -> "백업 폴더를 볼 수 없음";
            case RESTORE_FAILED -> "복원 시험 실패";
            case RESTORE_NOT_VERIFIED -> "복원해 보지 않은 백업";
        };
    }
}
