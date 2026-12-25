package com.shop.pickup.courier;

import com.shop.delivery.carrier.CourierException;

/** 시간 초과나 끊김: 택배사가 처리했는지 알 수 없다. 거절과 달리 새로 접수하면 안 된다 (20-2) */
public class CourierUnknownException extends CourierException {
    public CourierUnknownException(String message) {
        super(message);
    }
}
