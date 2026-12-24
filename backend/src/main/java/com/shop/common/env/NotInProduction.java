package com.shop.common.env;

import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.type.AnnotatedTypeMetadata;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** 데모·시험 전용 주소에 붙인다. 운영이면 업체 설정이 무엇이든 만들어지지 않아 404다 (STB-48) */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Conditional(NotInProduction.Check.class)
public @interface NotInProduction {

    class Check implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            return ShopEnvironment.of(context.getEnvironment()) != ShopEnvironment.PRODUCTION;
        }
    }
}
