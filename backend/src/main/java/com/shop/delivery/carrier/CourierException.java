package com.shop.delivery.carrier;

/** 택배사가 거절했거나 응답이 없음 */
public class CourierException extends RuntimeException {
    public CourierException(String message) {
        super(message);
    }
}
