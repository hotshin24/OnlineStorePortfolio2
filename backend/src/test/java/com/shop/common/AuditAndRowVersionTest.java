package com.shop.common;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.actor.ActorType;
import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.persistence.RowVersions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 행위자 컬럼 자동 채우기(공통 결정 8번)와 행 버전 조건부 UPDATE. 테스트마다 트랜잭션을 되돌린다. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class AuditAndRowVersionTest {

    @Autowired CodeGroupTestMapper mapper;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;

    private static CodeGroupRow newGroup(String cd) {
        CodeGroupRow r = new CodeGroupRow();
        r.setCodeGroupCd(cd);
        r.setCodeGroupNm("테스트 그룹");
        r.setCodeGroupEnglishNm("Test Group");
        r.setOwnerDomainCd("CMM");
        return r;
    }

    @Test
    @DisplayName("INSERT는 지금 행위자로 생성 컬럼을 채운다")
    void insertFillsCreatedColumnsWithCurrentActor() {
        CodeGroupRow r = newGroup("TEST_AUDIT_INSERT");
        ActorContext.runAs(Actor.admin(21), () -> mapper.insert(r));

        CodeGroupRow saved = mapper.find(r.getCodeGroupId());
        assertThat(saved.getCreatedByTypeCd()).isEqualTo(ActorType.ADMIN);
        assertThat(saved.getCreatedBy()).isEqualTo("21");
        assertThat(saved.getCreatedAt()).isNotNull();
        assertThat(saved.getUpdatedByTypeCd()).isNull();
        assertThat(saved.getRowVer()).isZero();
    }

    @Test
    @DisplayName("행위자를 정하지 않으면 SYSTEM")
    void defaultActorIsSystem() {
        CodeGroupRow r = newGroup("TEST_AUDIT_SYSTEM");
        mapper.insert(r);
        assertThat(mapper.find(r.getCodeGroupId()).getCreatedByTypeCd()).isEqualTo(ActorType.SYSTEM);
    }

    @Test
    @DisplayName("UPDATE는 수정 컬럼을 채우고 행 버전을 올린다")
    void updateFillsUpdatedColumnsAndBumpsRowVersion() {
        CodeGroupRow r = newGroup("TEST_AUDIT_UPDATE");
        ActorContext.runAs(Actor.admin(21), () -> mapper.insert(r));

        CodeGroupRow edit = mapper.find(r.getCodeGroupId());
        edit.setCodeGroupNm("바뀐 이름");
        int n = ActorContext.callAs(Actor.batch("CMM_TEST"), () -> mapper.updateName(edit));
        RowVersions.requireUpdated(n, "CMM_CODE_GROUP", edit.getCodeGroupId());

        CodeGroupRow saved = mapper.find(r.getCodeGroupId());
        assertThat(saved.getCodeGroupNm()).isEqualTo("바뀐 이름");
        assertThat(saved.getRowVer()).isEqualTo(1);
        assertThat(saved.getCreatedByTypeCd()).isEqualTo(ActorType.ADMIN);
        assertThat(saved.getUpdatedByTypeCd()).isEqualTo(ActorType.BATCH);
        assertThat(saved.getUpdatedBy()).isEqualTo("CMM_TEST");
        assertThat(saved.getUpdatedAt()).isNotNull();
    }

    @Test
    @DisplayName("옛 행 버전으로 고치면 충돌")
    void staleRowVersionConflicts() {
        CodeGroupRow r = newGroup("TEST_ROW_VER");
        mapper.insert(r);
        CodeGroupRow first = mapper.find(r.getCodeGroupId());
        CodeGroupRow second = mapper.find(r.getCodeGroupId());

        first.setCodeGroupNm("먼저 고침");
        RowVersions.requireUpdated(mapper.updateName(first), "CMM_CODE_GROUP", first.getCodeGroupId());

        second.setCodeGroupNm("나중에 고침");
        int n = mapper.updateName(second);
        assertThatThrownBy(() -> RowVersions.requireUpdated(n, "CMM_CODE_GROUP", second.getCodeGroupId()))
                .isInstanceOf(RowVersionConflictException.class);
        assertThat(mapper.find(r.getCodeGroupId()).getCodeGroupNm()).isEqualTo("먼저 고침");
    }

    @Test
    @DisplayName("DB 제약 위반은 스프링 예외로 바뀐다")
    void constraintViolationsBecomeSpringExceptions() {
        // 중복: PK 중복으로 시험한다(그룹 코드 UK는 공통코드 DDL 대응이 보류 중이라 2026-12-06 V1에 아직 없음)
        CodeGroupRow r = newGroup("TEST_DUP");
        mapper.insert(r);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO CMM_CODE_GROUP (CODE_GROUP_ID, CODE_GROUP_CD, CODE_GROUP_NM, CODE_GROUP_ENGLISH_NM, "
                + "OWNER_DOMAIN_CD, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, 'TEST_DUP2', 'x', 'x', 'CMM', 'SYSTEM', 'test')", r.getCodeGroupId()))
                .isInstanceOf(DuplicateKeyException.class);

        CodeGroupRow bad = newGroup("TEST_BAD_OWNER");
        bad.setOwnerDomainCd("XXX");
        assertThatThrownBy(() -> mapper.insert(bad)).isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("CK_CMM_CODE_GROUP_OWNER_DOMAIN_CD");

        // NOT NULL 위반(1048)도 제약 위반으로 (sql-error-codes.xml)
        assertThatThrownBy(() -> jdbc.update("INSERT INTO CMM_CODE_GROUP (CODE_GROUP_CD, CODE_GROUP_NM, CODE_GROUP_ENGLISH_NM, OWNER_DOMAIN_CD, "
                + "CREATED_BY_TYPE_CD, CREATED_BY) VALUES ('TEST_NULL', NULL, 'x', 'CMM', 'SYSTEM', 'test')"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
