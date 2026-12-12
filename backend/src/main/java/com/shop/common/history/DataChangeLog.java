package com.shop.common.history;

import com.shop.common.persistence.Audited;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 데이터 변경 로그 SYS_DATA_CHANGE_LOG (시스템 SY-5 A~SY-8 A, 구현 IM-239 A). 지정 항목을 바꾼 저장 1번마다 1행을 바뀐 행과 같은 트랜잭션에서 넣는다.
 * 지정 항목과 기록 방식은 공통코드 DATA_CHANGE_TARGET이다(SY-6 A). 공통코드 시드 전이라 지금 쓰는 항목만 상수로 둔다.
 * 기록 방식 값(VALUE)은 이전·이후 값을, 변경 사실(FACT)은 키만 두고 값은 null로 넣는다 (회원 26-1, C-16).
 * LOGGED_AT은 언제나 직접 넣는다 (MySQL 8.4.13 다값 인덱스 오류 3903, SY-36 A).
 */
@Component
public class DataChangeLog {

    static final JsonMapper JSON = JsonMapper.builder().build();

    /** DATA_CHANGE_TARGET 중 지금 쓰는 (테이블, 컬럼) → 기록 방식 (sys/data.py DCT_0001~, C-257 B) */
    static final Map<String, String> TARGETS = Map.of(
            "MBR_MEMBER_DETAIL.NICKNAME_NM", "VALUE",
            "MBR_MEMBER_DETAIL.EMAIL_ENC", "FACT",
            "MBR_LOGIN_ACCOUNT.PASSWORD_HASH", "FACT");

    public static final Set<String> CHANNELS = Set.of("SCREEN", "BATCH", "API");

    private final DataChangeLogMapper mapper;

    public DataChangeLog(DataChangeLogMapper mapper) {
        this.mapper = mapper;
    }

    /**
     * @param changes 컬럼 → {이전 값, 이후 값}. 변경 사실 항목은 값을 넘겨도 null로 바꿔 넣는다
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(String table, long targetId, Map<String, Object[]> changes, String channelCd, Long adminActionLogId,
                       String reasonDesc, LocalDateTime at) {
        if (!CHANNELS.contains(channelCd)) throw new IllegalArgumentException("변경 경로: " + channelCd);
        Map<String, Object> before = new LinkedHashMap<>();
        Map<String, Object> after = new LinkedHashMap<>();
        for (Map.Entry<String, Object[]> e : changes.entrySet()) {
            String mode = TARGETS.get(table + "." + e.getKey());
            if (mode == null) throw new IllegalArgumentException("데이터 변경 대상이 아닌 항목: " + table + "." + e.getKey());
            boolean value = "VALUE".equals(mode);
            before.put(e.getKey(), value ? e.getValue()[0] : null);
            after.put(e.getKey(), value ? e.getValue()[1] : null);
        }
        Row r = new Row();
        r.loggedAt = at;
        r.targetTableNm = table;
        r.targetId = targetId;
        r.changedColumnJson = JSON.writeValueAsString(List.copyOf(changes.keySet()));
        r.beforeValueJson = JSON.writeValueAsString(before);
        r.afterValueJson = JSON.writeValueAsString(after);
        r.changeChannelCd = channelCd;
        r.adminActionLogId = adminActionLogId;
        r.changeReasonDesc = reasonDesc;
        mapper.insert(r);
    }

    public static class Row extends Audited {
        public Long dataChangeLogId;
        public LocalDateTime loggedAt;
        public String targetTableNm;
        public long targetId;
        public String changedColumnJson;
        public String beforeValueJson;
        public String afterValueJson;
        public String changeChannelCd;
        public Long adminActionLogId;
        public String changeReasonDesc;
    }
}
