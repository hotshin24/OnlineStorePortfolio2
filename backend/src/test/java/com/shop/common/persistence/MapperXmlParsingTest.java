package com.shop.common.persistence;

import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.datasource.AbstractDataSource;
import java.sql.Connection;
import java.sql.SQLException;
import static org.assertj.core.api.Assertions.assertThat;

/** 서버나 DB 없이 모든 매퍼와 다른 이름 공간의 중첩 SQL 참조를 검증한다. */
class MapperXmlParsingTest {
    @Test void allMapperXmlsBuildWithoutDatabase() throws Exception {
        var resources = new PathMatchingResourcePatternResolver().getResources("classpath*:mapper/**/*.xml");
        assertThat(resources).isNotEmpty();
        var factory = new SqlSessionFactoryBean();
        factory.setDataSource(new AbstractDataSource() {
            @Override public Connection getConnection() throws SQLException {
                throw new SQLException("매퍼 파싱 시험은 DB에 연결하지 않습니다.");
            }
            @Override public Connection getConnection(String username, String password) throws SQLException {
                return getConnection();
            }
        });
        factory.setMapperLocations(resources);
        factory.setFailFast(true);
        SqlSessionFactory sessions = factory.getObject();
        // getMappedStatementNames가 늦게 해결되는 include와 resultMap까지 강제로 해석한다.
        assertThat(sessions).isNotNull();
        assertThat(sessions.getConfiguration().getMappedStatementNames()).isNotEmpty();
    }
}
