package com.shop.common;

import com.shop.TestcontainersConfiguration;
import com.shop.common.persistence.RowVersionConflictException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.sql.SQLIntegrityConstraintViolationException;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 오류 응답 형식 (Problem Details + code). */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, ErrorResponseTest.Endpoints.class})
class ErrorResponseTest {

    @Autowired MockMvc mvc;

    @TestConfiguration
    @RestController
    static class Endpoints {
        @GetMapping("/test/conflict")
        void conflict() { throw new RowVersionConflictException("SYS_CODE_GROUP", 1L); }

        @GetMapping("/test/deadlock")
        void deadlock() { throw new org.springframework.dao.DeadlockLoserDataAccessException("Deadlock found", null); }

        @GetMapping("/test/lock-wait")
        void lockWait() { throw new org.springframework.dao.CannotAcquireLockException("Lock wait timeout exceeded"); }

        @GetMapping("/test/duplicate")
        void duplicate() { throw duplicated(); }

        @GetMapping("/test/check")
        void check() {
            throw new DataIntegrityViolationException("x",
                    new SQLIntegrityConstraintViolationException("Check constraint 'CK_ORD_ORDER_PAYMENT_AMT' is violated."));
        }
    }

    static org.springframework.dao.DuplicateKeyException duplicated() {
        return new org.springframework.dao.DuplicateKeyException("PreparedStatement; Duplicate entry '하늘고래77'",
                new SQLIntegrityConstraintViolationException("Duplicate entry '하늘고래77' for key 'MBR_MEMBER.UK_MBR_MEMBER_NICKNAME'", "23000", 1062));
    }

    @Test
    @DisplayName("겹친 값은 응답에도 로그에도 남지 않고 제약 이름과 오류 번호만 남는다 (구현 IM-1021)")
    @org.junit.jupiter.api.extension.ExtendWith(org.springframework.boot.test.system.OutputCaptureExtension.class)
    void duplicateValueIsNotLogged(org.springframework.boot.test.system.CapturedOutput out) throws Exception {
        String body = mvc.perform(get("/test/duplicate")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.constraint").value("UK_MBR_MEMBER_NICKNAME")).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        org.assertj.core.api.Assertions.assertThat(body + out.getAll()).doesNotContain("하늘고래77").contains("UK_MBR_MEMBER_NICKNAME (1062)");
    }

    @Test
    @DisplayName("행 버전 충돌은 409")
    void rowVersionConflictIs409() throws Exception {
        mvc.perform(get("/test/conflict"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROW_VERSION_CONFLICT"));
    }

    @Test
    @DisplayName("교착·잠금 대기 초과는 409 LOCK_CONFLICT_RETRY (구현 IM-974 A)")
    void lockConflictIs409Retry() throws Exception {
        for (String path : java.util.List.of("/test/deadlock", "/test/lock-wait"))
            mvc.perform(get(path))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("LOCK_CONFLICT_RETRY"));
    }

    @Test
    @DisplayName("DB 제약 위반은 422와 제약 이름")
    void constraintViolationIs422WithName() throws Exception {
        mvc.perform(get("/test/check"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("CONSTRAINT_VIOLATION"))
                .andExpect(jsonPath("$.constraint").value("CK_ORD_ORDER_PAYMENT_AMT"));
    }

    @Test
    @DisplayName("있는 주소에 받지 않는 메서드는 405와 Allow 머리글 (STB-41)")
    void unsupportedMethodIs405() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/test/conflict"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("Allow", org.hamcrest.Matchers.containsString("GET")))
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
    }

    @Test
    @DisplayName("없는 주소는 404")
    void unknownPathIs404() throws Exception {
        mvc.perform(get("/no-such-path"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }
}
