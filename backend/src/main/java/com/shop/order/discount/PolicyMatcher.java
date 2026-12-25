package com.shop.order.discount;

import java.util.List;
import java.util.Set;

/** 할인 정책의 대상에 상품과 회원 등급이 드는지 (PM-16 A, PM-19 A). 대상은 적용 기간이 지금인 행만 넘긴다 */
public final class PolicyMatcher {

    public enum TargetType { STYLE, STYLE_COLOR, CATEGORY, BRAND, SEASON, MEMBER_GRADE }

    /** @param key 상품 대상이면 번호, 회원 등급이면 등급 코드 */
    public record Target(TargetType type, boolean include, Object key) {}

    /** @param categoryIds 이 상품의 소·중·대분류 번호 @param brandIds 브랜드(라인)와 그 상위 브랜드 번호 */
    public record Product(long styleId, long styleColorId, Set<Long> categoryIds, Set<Long> brandIds, long seasonId) {}

    private PolicyMatcher() {}

    /** 제외가 포함보다 먼저다. 포함하는 상품 행이 하나도 없으면 전 상품이다(제외 행만 있으면 그것만 뺀 전 상품) */
    public static boolean matches(List<Target> targets, Product p) {
        boolean any = false, in = false;
        for (Target t : targets) {
            if (t.type() == TargetType.MEMBER_GRADE) continue;
            boolean hit = hit(t, p);
            if (!t.include()) {
                if (hit) return false;
                continue;
            }
            any = true;
            in |= hit;
        }
        return !any || in;
    }

    /** 등급 행도 같은 규칙이다. 등급 기준의 버전이 바뀌어도 등급 코드가 같으면 대상이다 */
    public static boolean matchesGrade(List<Target> targets, String gradeCd) {
        boolean any = false, in = false;
        for (Target t : targets) {
            if (t.type() != TargetType.MEMBER_GRADE) continue;
            boolean hit = t.key().equals(gradeCd);
            if (!t.include()) {
                if (hit) return false;
                continue;
            }
            any = true;
            in |= hit;
        }
        return !any || in;
    }

    private static boolean hit(Target t, Product p) {
        long id = ((Number) t.key()).longValue();
        return switch (t.type()) {
            case STYLE -> id == p.styleId();
            case STYLE_COLOR -> id == p.styleColorId();
            case CATEGORY -> p.categoryIds().contains(id);
            case BRAND -> p.brandIds().contains(id);
            case SEASON -> id == p.seasonId();
            case MEMBER_GRADE -> false;
        };
    }
}
