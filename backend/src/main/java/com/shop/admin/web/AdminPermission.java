package com.shop.admin.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** 관리자 API가 요구하는 권한 (메뉴, 동작) (AD-8 A, IM-119 A). AdminPermissionInterceptor가 확인한다 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface AdminPermission {
    String menu();
    String action();
}
