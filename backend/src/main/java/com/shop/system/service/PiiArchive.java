package com.shop.system.service;

import com.shop.common.crypto.FieldCipher;
import com.shop.common.persistence.Audited;
import com.shop.system.mapper.PiiArchiveMapper;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 개인정보 분리 보관 SYS_PII_ARCHIVE (시스템 SY-12 A·SY-13 A, 구현 IM-859 A~IM-865 A). 원래 행 1개 = 보관 행 1개이고,
 * 옮긴 칸은 이름 → 값(암호문이던 칸은 복호화한 평문) JSON으로 묶어 통째로 암호화한다. 원래 행을 비우는 일은 호출자가 같은 트랜잭션에서 한다.
 * 파기 예정일이 지난 행은 SYS_RETENTION_PURGE가 지운다.
 */
@Component
public class PiiArchive {

    public static class Row extends Audited {
        public Long piiArchiveId;
        public Long memberId;
        public String archiveReasonCd;
        public String sourceTableNm;
        public long sourceRowId;
        public byte[] archivedPayloadEnc;
        public String encryptionKeyVer;
        public String payloadSchemaVer;
        public LocalDateTime archivedAt;
        public String piiRetentionReasonCd;
        public LocalDate piiRetentionBaseDt;
        public LocalDate piiRetentionEndDt;
    }

    /** 왜 옮겼고 언제까지 두는지 */
    public record Retention(String archiveReasonCd, String piiRetentionReasonCd, LocalDate baseDt, LocalDate endDt) {}

    /** 보관 JSON 구조 버전: 칸 구성이 바뀌면 올린다 (SY-12 A). 테이블 이름은 SOURCE_TABLE_NM에 있어 버전만 적는다(칸 길이 20자) */
    private static final String SCHEMA = "v1";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final PiiArchiveMapper mapper;
    private final FieldCipher cipher;

    public PiiArchive(PiiArchiveMapper mapper, FieldCipher cipher) {
        this.mapper = mapper;
        this.cipher = cipher;
    }

    /** 값이 하나도 없으면 행을 만들지 않고 false */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean store(Long memberId, String table, long rowId, Map<String, String> values, Retention r, LocalDateTime now) {
        Map<String, String> v = new LinkedHashMap<>(values);
        v.values().removeIf(x -> x == null);
        if (v.isEmpty()) return false;
        Row row = new Row();
        row.memberId = memberId;
        row.archiveReasonCd = r.archiveReasonCd();
        row.sourceTableNm = table;
        row.sourceRowId = rowId;
        row.archivedPayloadEnc = cipher.encrypt(JSON.writeValueAsString(v));
        row.encryptionKeyVer = String.valueOf(row.archivedPayloadEnc[0] & 0xff);   // 저장 형식의 첫 바이트 = 키 버전
        row.payloadSchemaVer = SCHEMA;
        row.archivedAt = now;
        row.piiRetentionReasonCd = r.piiRetentionReasonCd();
        row.piiRetentionBaseDt = r.baseDt();
        row.piiRetentionEndDt = r.endDt();
        mapper.insert(row);
        return true;
    }

    /** 보관 행 (없으면 null). 원문은 payload()로만 푼다 */
    public Row find(String table, long rowId) {
        return mapper.find(table, rowId);
    }

    public Map<String, String> payload(Row row) {
        return row == null ? Map.of() : JSON.readValue(cipher.decryptToString(row.archivedPayloadEnc), new TypeReference<LinkedHashMap<String, String>>() {});
    }
}
