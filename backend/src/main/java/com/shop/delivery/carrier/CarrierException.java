package com.shop.delivery.carrier;

/** 택배사가 거절했거나 응답이 없음 */
public class CarrierException extends RuntimeException {
    public CarrierException(String message) {
        super(message);
    }
}
