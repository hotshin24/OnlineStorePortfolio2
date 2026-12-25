package com.shop.sourcing.service;

import java.util.List;

/** 생산·소싱 매일 검증(SCM_SOURCING_DAILY_CHECK)에 다른 모듈이 더하는 규칙. 규칙 이름은 모듈의 앞글자로 시작해 겹치지 않게 한다 (매입·지급은 PAYABLE_) */
public interface SourcingCheckRules {

    List<String> rules();

    long count(String rule);

    List<String> sample(String rule, int limit);
}
