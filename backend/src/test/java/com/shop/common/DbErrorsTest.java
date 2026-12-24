package com.shop.common;

import com.shop.common.persistence.DbErrors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.PrintWriter;
import java.io.StringWriter;

import static org.assertj.core.api.Assertions.assertThat;

/** DB 오류의 로그 (구현 IM-1021) */
class DbErrorsTest {

    @Test
    @DisplayName("원인에 DB 오류가 있으면 모든 단계의 문구를 바꾸고 종류와 스택은 남긴다")
    void quiet() {
        Throwable e = new IllegalStateException("저장 실패 하늘고래77", ErrorResponseTest.duplicated());
        StringWriter w = new StringWriter();
        DbErrors.forLog(e).printStackTrace(new PrintWriter(w));
        assertThat(w.toString()).doesNotContain("하늘고래77").contains("java.lang.IllegalStateException: UK_MBR_MEMBER_NICKNAME (1062)")
                .contains("Caused by: org.springframework.dao.DuplicateKeyException").contains("SQLIntegrityConstraintViolationException").contains("ErrorResponseTest.java");
    }

    @Test
    @DisplayName("DB 오류가 아니면 그대로")
    void untouched() {
        Exception e = new IllegalStateException("그대로");
        assertThat(DbErrors.forLog(e)).isSameAs(e);
        assertThat(DbErrors.constraintName(e)).isNull();
    }
}
