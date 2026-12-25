package com.shop.common.persistence;

import java.sql.SQLException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** DB 오류를 로그에 적는 방법. DB의 오류 문구에는 저장하려던 값이 들어 있을 수 있어 제약 이름과 오류 번호만 적는다 (구현 IM-1021) */
public final class DbErrors {
    private static final Pattern CONSTRAINT = Pattern.compile("(?:constraint '|CONSTRAINT `|for key '(?:\\w+\\.)?)(\\w+)");

    private DbErrors() {}

    /** 제약 이름과 SQL 오류 번호. 예: UK_MBR_MEMBER_NICKNAME (1062) */
    public static String brief(Throwable e) {
        SQLException s = sql(e);
        return constraintName(e) + " (" + (s == null ? "-" : s.getErrorCode()) + ")";
    }

    /** 제약 이름. 찾지 못하면 null */
    public static String constraintName(Throwable e) {
        for (Throwable t = e; t != null; t = next(t)) {
            Matcher m = CONSTRAINT.matcher(String.valueOf(t.getMessage()));
            if (m.find()) return m.group(1);
        }
        return null;
    }

    /** 로그에 넘길 예외. 원인에 DB 오류가 있으면 종류와 자리(스택)는 그대로 두고 문구만 바꾼 것을, 아니면 받은 것을 그대로 돌려준다 */
    public static Throwable forLog(Throwable e) { return sql(e) == null ? e : new Quiet(e, brief(e)); }

    private static SQLException sql(Throwable e) {
        for (Throwable t = e; t != null; t = next(t)) if (t instanceof SQLException s) return s;
        return null;
    }

    private static Throwable next(Throwable t) { return t.getCause() == t ? null : t.getCause(); }

    private static final class Quiet extends RuntimeException {
        private final String type;

        Quiet(Throwable e, String brief) {
            super(brief, next(e) == null ? null : new Quiet(next(e), brief), false, true);
            type = e.getClass().getName();
            setStackTrace(e.getStackTrace());
        }

        @Override public synchronized Throwable fillInStackTrace() { return this; }

        @Override public String toString() { return type + ": " + getMessage(); }
    }
}
