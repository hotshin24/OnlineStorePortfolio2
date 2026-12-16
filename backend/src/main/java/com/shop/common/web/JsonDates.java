package com.shop.common.web;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.JacksonModule;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueSerializer;
import tools.jackson.databind.module.SimpleModule;

/**
 * DB DATE 값(java.sql.Date)을 "2026-12-21" 글자로 쓴다 (구현 IM-554 A).
 * 관리자 조회처럼 MyBatis가 Map으로 돌려주는 행은 DATE 칸이 java.sql.Date라, 기본 직렬화는 UTC 시각("2026-12-20T15:00:00.000Z")이 되어 KST 날짜보다 하루 앞당겨 보였다.
 * DATETIME은 LocalDateTime으로 와서 그대로 둔다.
 */
@Configuration
public class JsonDates {

    @Bean
    JacksonModule sqlDateAsLocalDate() {
        return new SimpleModule("sqlDateAsLocalDate").addSerializer(java.sql.Date.class, new ValueSerializer<java.sql.Date>() {
            @Override
            public void serialize(java.sql.Date value, JsonGenerator gen, SerializationContext ctxt) {
                gen.writeString(value.toLocalDate().toString());
            }
        });
    }
}
