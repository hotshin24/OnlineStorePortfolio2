package com.shop.batch;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 앱 배치 본문 메서드 표시 (구현 IM-431 A). 인자 없이 BatchRunRow를 돌려주는 공개 메서드에 붙인다.
 * {@link BatchJobs}가 시작할 때 모아 정기 실행(@Scheduled)과 관리자 수동 실행·재실행이 같은 메서드를 부른다.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface BatchJob {
    /** 작업 코드 (SYS_BATCH_JOB.JOB_CD) */
    String value();
}
