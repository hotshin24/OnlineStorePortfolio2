package com.shop.batch;

import com.shop.notification.domain.NotificationType;
import com.shop.notification.domain.Recipient;
import com.shop.notification.service.NotificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 배치 감시·매일 검증 알림 (BT-16 A, 알림 종류 SYS_BATCH_MONITOR_ALERT NT-17 A, 구현 IM-252 A·IM-254 A).
 * 받는 사람: 작업의 담당 관리자, 비어 있으면 권한 (SYS_BATCH, READ)을 가진 사용 중 관리자 전원.
 * 발송 키: SYS_BATCH_MONITOR_ALERT:{작업 ID}:{사유}:{구분}:{관리자 ID} (구분은 감시면 알림 시각 yyyyMMddHHmm, 매일 검증이면 실행 ID).
 */
@Service
public class BatchAlerts {

    /** 매일 검증 위반 사유 (구현 상수, 작업 행 마지막 알림 칸 CHECK 값 목록에는 없음, 구현 IM-252 A) */
    public static final String CHECK_VIOLATION = "CHECK_VIOLATION";
    /** 멈춘 지 24시간이 지난 작업 (구현 상수, 구현 IM-655 A) */
    public static final String STOPPED_TOO_LONG = "STOPPED_TOO_LONG";
    /** 승인 뒤에 할인율 문구가 거짓이 된 기획전 (구현 상수) */
    public static final String OPENING_REFUSED = "OPENING_REFUSED";
    /** 사진 사용 기한이 지나 내린 콘텐츠 (구현 상수, PM-72 A) */
    public static final String USAGE_EXPIRED = "USAGE_EXPIRED";
    /** 곧 끝나는 사진 사용 권리와, 내려야 하는 외부 게시물 (구현 상수, PC-405 A) */
    public static final String USAGE_EXPIRING = "USAGE_EXPIRING", TAKEDOWN_NEEDED = "TAKEDOWN_NEEDED";
    /** 기능성 표시의 시험성적서 (구현 상수, PC-401 A) */
    public static final String REPORT_EXPIRED = "REPORT_EXPIRED", REPORT_EXPIRING = "REPORT_EXPIRING";
    public static final String MENU = "SYS_BATCH";

    static final Map<String, String> LABEL = Map.ofEntries(
            Map.entry("STALLED_RUN", "멈춘 실행"),
            Map.entry("MISSED_RUN", "빠진 실행"),
            Map.entry("CONSECUTIVE_FAILURE", "연속 실패"),
            Map.entry(STOPPED_TOO_LONG, "멈춘 채 24시간 지남"),
            Map.entry(CHECK_VIOLATION, "매일 검증 위반"),
            Map.entry(OPENING_REFUSED, "예약한 것을 공개하지 않음"),
            Map.entry(USAGE_EXPIRED, "사진 사용 기한이 지나 내림"),
            Map.entry(USAGE_EXPIRING, "사진 사용 권리가 곧 끝남"),
            Map.entry(TAKEDOWN_NEEDED, "쇼핑몰 밖의 게시물을 내려야 함"),
            Map.entry(REPORT_EXPIRED, "성적서 기한이 지나 기능성 표시를 내림"),
            Map.entry(REPORT_EXPIRING, "성적서 기한이 곧 끝남"));

    private static final Logger log = LoggerFactory.getLogger(BatchAlerts.class);

    private final BatchMapper mapper;
    private final NotificationService notifications;

    public BatchAlerts(BatchMapper mapper, NotificationService notifications) {
        this.mapper = mapper;
        this.notifications = notifications;
    }

    /** 받는 사람 목록 */
    public List<Long> recipients(long jobId) {
        Long owner = mapper.findResponsibleAdmin(jobId);
        return owner != null ? List.of(owner) : notifications.activeAdminsWithPermission(MENU, "READ");
    }

    /**
     * 알림 요청 (호출자 트랜잭션 필수). 받는 사람이 없으면 경고 로그만.
     *
     * @return 새로 요청한 건수 (같은 발송 키가 이미 있으면 세지 않음)
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int send(long jobId, String jobCd, String reason, String part, Long runId, String detail) {
        List<Long> to = recipients(jobId);
        if (to.isEmpty()) {
            log.warn("배치 알림 받는 사람 없음: {} {} {}", jobCd, reason, detail);
            return 0;
        }
        Map<String, String> vars = new LinkedHashMap<>();
        vars.put("작업코드", jobCd);
        vars.put("사유", LABEL.getOrDefault(reason, reason) + (detail == null ? "" : " (" + detail + ")"));
        vars.put("실행번호", runId == null ? "-" : runId.toString());
        int sent = 0;
        for (long admin : to) {
            String key = NotificationType.SYS_BATCH_MONITOR_ALERT.name() + ":" + jobId + ":" + reason + ":" + part + ":" + admin;
            if (notifications.requested(key)) continue;
            sent++;
            notifications.request(NotificationType.SYS_BATCH_MONITOR_ALERT, Recipient.admin(admin), key, "SYS_BATCH_JOB", jobId, vars);
        }
        return sent;
    }
}
