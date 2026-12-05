package com.shop.member.service;

import java.util.Locale;

/** 검색용 해시 전 정규화 (공통 결정 5번 "HMAC-SHA256 + 정규화"). 같은 값이 같은 해시가 되도록 한 곳에서만 한다. */
public final class Normalize {

    private Normalize() {}

    public static String email(String email) {
        return email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }

    public static String phone(String phone) {
        return phone == null ? null : phone.replaceAll("[^0-9]", "");
    }

    public static String name(String name) {
        return name == null ? null : name.strip().replaceAll("\\s+", " ");
    }
}
