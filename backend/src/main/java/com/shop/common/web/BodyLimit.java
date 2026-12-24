package com.shop.common.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** 이 API가 받는 본문(@RequestBody)의 최대 바이트. 없으면 {@link BodyLimitAdvice#DEFAULT_BYTES} */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface BodyLimit {
    int value();
}
