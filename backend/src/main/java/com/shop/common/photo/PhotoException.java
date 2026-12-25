package com.shop.common.photo;

/** 받을 수 없는 사진. reason은 화면이 문구를 고르는 값이다 */
public class PhotoException extends Exception {

    public enum Reason { TYPE, TOO_LARGE, TOO_MANY_PIXELS, BROKEN, BUSY }

    public final Reason reason;

    public PhotoException(Reason reason) {
        super(reason.name());
        this.reason = reason;
    }
}
