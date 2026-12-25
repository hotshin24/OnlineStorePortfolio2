package com.shop.member.service;

import com.shop.common.persistence.Audited;
import com.shop.member.domain.ConsentItems;
import com.shop.member.domain.ConsentRow;
import com.shop.member.mapper.ConsentMapper;
import com.shop.notification.domain.NotificationSendRow;
import com.shop.notification.domain.NotificationType;
import com.shop.notification.domain.Recipient;
import com.shop.notification.service.NotificationBusinessApplier;
import com.shop.notification.service.NotificationService;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 광고 수신 동의·거부·철회 처리 결과 통지 MBR_AD_CONSENT_RESULT (정보통신망법 50조 7항, 시행령 62조의2, 구현 IM-534 A).
 * <ul>
 *   <li>저장 한 번에 통지 1건, 그 저장에서 바뀐 광고 행만(가입은 4개 모두), 담은 행의 의사 표시 일시는 모두 같다 (회원 C-301 A)</li>
 *   <li>발송 키·업무 참조는 대표 동의 행(담은 행 중 가장 작은 ID), 변수에 동의행ID 목록과 의사표시일시 (알림 NT-62 A)</li>
 *   <li>본문 변수는 처리일자·처리내용. 처리내용은 동의·거부·철회로 묶음: 동의 = Y로 저장, 철회 = 동의하던 항목을 끔, 거부 = 가입 때 고르지 않음 (NT-63 A)</li>
 *   <li>결과 반영: 도달(이메일은 접수) 시각을 목록의 모든 행 RESULT_NOTICE_SENT_AT에 (NT-19 A, C-265 A). 실패로 끝나면 비워 두고 14일 감시가 찾는다 (BT-69 A)</li>
 * </ul>
 */
@Component
public class AdConsentNotices implements NotificationBusinessApplier {

    static final String IDS = "동의행ID";
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter AT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** 바뀐 광고 행 하나: 새 현재 행과 바뀌기 전 동의 여부(가입이면 null) */
    public record Changed(ConsentRow row, String previousAgreedYn) {}

    private final NotificationService notifications;
    private final ConsentMapper consents;

    public AdConsentNotices(NotificationService notifications, ConsentMapper consents) {
        this.notifications = notifications;
        this.consents = consents;
    }

    /** 동의 행을 바꾼 트랜잭션에서 (C-267 A, C-301 A). 바뀐 광고 행이 없으면 아무것도 하지 않음 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void request(long memberId, List<Changed> changed) {
        List<Changed> ads = changed.stream().filter(c -> ConsentItems.ADS.contains(c.row().getConsentItemCd()))
                .sorted(Comparator.comparingInt(c -> ConsentItems.ADS.indexOf(c.row().getConsentItemCd()))).toList();
        if (ads.isEmpty()) return;
        LocalDateTime at = ads.get(0).row().getConsentChangedAt();
        List<Long> ids = ads.stream().map(c -> c.row().getConsentId()).sorted().toList();
        Map<String, Object> vars = new LinkedHashMap<>();
        vars.put("처리일자", at.format(DAY));
        vars.put("처리내용", content(ads));
        vars.put(IDS, ids);
        vars.put("의사표시일시", at.format(AT));
        long lead = ids.get(0);
        notifications.request(NotificationType.MBR_AD_CONSENT_RESULT, Recipient.member(memberId),
                NotificationType.MBR_AD_CONSENT_RESULT.name() + ":" + lead, "MBR_CONSENT", lead, vars);
    }

    /** "동의: 이메일 / 철회: 문자" (NT-63 A 예시 순서: 동의, 거부, 철회) */
    static String content(List<Changed> ads) {
        Map<String, List<String>> g = new LinkedHashMap<>();
        g.put("동의", new ArrayList<>());
        g.put("거부", new ArrayList<>());
        g.put("철회", new ArrayList<>());
        for (Changed c : ads) {
            String label = ConsentItems.AD_LABEL.get(c.row().getConsentItemCd());
            if ("Y".equals(c.row().getAgreedYn())) g.get("동의").add(label);
            else g.get("Y".equals(c.previousAgreedYn()) ? "철회" : "거부").add(label);
        }
        StringJoiner out = new StringJoiner(" / ");
        g.forEach((k, v) -> { if (!v.isEmpty()) out.add(k + ": " + String.join(", ", v)); });
        return out.toString();
    }

    // ------------------------------------------------------------------ 업무 반영 (NT-19 A, NT-62 A)

    @Override
    public boolean supports(String notificationTypeCd) {
        return NotificationType.MBR_AD_CONSENT_RESULT.name().equals(notificationTypeCd);
    }

    @Override
    public boolean locksMemberFirst() {
        return true;
    }

    @Override
    public void apply(NotificationSendRow row, LocalDateTime at) {
        Map<String, Object> vars = NotificationService.JSON.readValue(row.templateVariableJson == null ? "{}" : row.templateVariableJson,
                new TypeReference<LinkedHashMap<String, Object>>() {});
        List<Long> ids = new ArrayList<>();
        if (vars.get(IDS) instanceof List<?> l) for (Object o : l) ids.add(((Number) o).longValue());
        if (ids.isEmpty() && row.businessRefId != null) ids.add(row.businessRefId);   // 목록이 없는 옛 행은 대표 행만
        if (!ids.isEmpty()) consents.markResultNotified(ids, at, new Audited() {});
    }
}
