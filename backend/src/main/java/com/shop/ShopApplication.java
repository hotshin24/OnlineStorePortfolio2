package com.shop;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import java.util.TimeZone;

/** 자체 브랜드 패션 온라인몰 백엔드. 패키지는 도메인 → 계층 순서다(구현 결정 IM-17 A): com.shop.{common, member, product, …}.{api, service, mapper, domain}. */
@SpringBootApplication
public class ShopApplication {

    public static void main(String[] args) {
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Seoul")); // DB time_zone +09:00과 맞춘다(DB 전환 MY-4 A)
        SpringApplication.run(ShopApplication.class, args);
    }
}
