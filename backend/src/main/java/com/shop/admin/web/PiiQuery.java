package com.shop.admin.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 개인정보가 든 관리자 조회 API (구현 IM-313 A~IM-320 A). AdminPermissionInterceptor가 권한보다 먼저 조회 사유 머리글을 읽고(IM-315 A),
 * 권한이 없으면 접속 기록에 실패 행(NO_PERMISSION)을 남긴다(IM-320 A). 성공 행은 컨트롤러가 응답을 만든 뒤 남긴다.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface PiiQuery {
    /** 접속 기록 업무 유형: VIEW, BULK_VIEW, UNMASK, DOWNLOAD(IM-690 A) */
    String type();

    /**
     * 조회 사유를 머리글로 받지 않고 이 값으로 고정한다 (빈 값이면 머리글 필수, IM-315 A).
     * 관리자 계정 목록·상세는 SYSTEM_OPERATION (구현 IM-444 A, 접속 기록 CHECK가 사유를 필수로 요구해 고정값을 씀)
     */
    String fixedReason() default "";
}
