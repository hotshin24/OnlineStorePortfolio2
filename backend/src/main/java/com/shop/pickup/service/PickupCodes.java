package com.shop.pickup.service;

import com.shop.pickup.rule.PickupItemTally;
import com.shop.pickup.rule.PickupStateRules.Booking;
import com.shop.pickup.rule.PickupStateRules.Request;
import com.shop.pickup.rule.PickupWaybillState;

import java.util.Arrays;

/** 규칙의 상태와 DB 코드 값의 대응 */
final class PickupCodes {

    private PickupCodes() {}

    static String code(PickupWaybillState s) {
        return switch (s) {
            case ISSUED -> "INVOICE_ISSUED";
            case FAILED -> "PICKUP_FAILED";
            case PICKED_UP -> "PICKED_UP";
            case IN_TRANSIT -> "IN_TRANSIT";
            case ARRIVED -> "DELIVERED";
            case LOST -> "LOST";
            case CANCELED -> "INVOICE_CANCELED";
        };
    }

    static PickupWaybillState waybill(String cd) {
        return Arrays.stream(PickupWaybillState.values()).filter(s -> code(s).equals(cd)).findFirst().orElseThrow();
    }

    static String code(Booking b) {
        return switch (b) {
            case REQUESTED -> "PICKUP_REQUESTED";
            case IN_TRANSIT -> "IN_TRANSIT";
            case FAILED -> "PICKUP_FAILED";
            case ARRIVED -> "DELIVERED";
            case LOST -> "LOST";
            case MIXED_CLOSED -> "CLOSED_MIXED";
            case CANCELED -> "CANCELED";
        };
    }

    static String code(Request r) {
        return switch (r) {
            case READY -> "PICKUP_READY";
            case BOOKED -> "PICKUP_BOOKED";
            case FAILED -> "PICKUP_FAILED";
            case ARRIVAL_CHECKING -> "ARRIVAL_CHECKING";
            case COMPLETED -> "PICKUP_COMPLETED";
            case CANCELED -> "CANCELED";
        };
    }

    static Request request(String cd) {
        return Arrays.stream(Request.values()).filter(s -> code(s).equals(cd)).findFirst().orElseThrow();
    }

    static String code(PickupItemTally.State s) {
        return switch (s) {
            case WAITING -> "WAITING";
            case COLLECTING -> "IN_PROGRESS";
            case EXCEPTION -> "EXCEPTION_CHECKING";
            case COMPLETED -> "COMPLETED";
            case CANCELED -> "CANCELED";
        };
    }
}
