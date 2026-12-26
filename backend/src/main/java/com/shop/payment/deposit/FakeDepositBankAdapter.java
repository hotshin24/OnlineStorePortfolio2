package com.shop.payment.deposit;

import org.springframework.stereotype.Component;
import java.util.concurrent.ConcurrentHashMap;

/** 네트워크 호출이 없는 가짜 은행. 재시작으로 사라진 번호는 없음으로 단정하지 않는다. */
@Component
public class FakeDepositBankAdapter implements DepositBankAdapter {
    private final ConcurrentHashMap<String, Long> sent = new ConcurrentHashMap<>();
    @Override public Result send(String reference, long amount) {
        Long previous = sent.putIfAbsent(reference, amount);
        return previous == null || previous == amount ? Result.SUCCESS : Result.UNKNOWN;
    }
    @Override public Result inquire(String reference) {
        return sent.containsKey(reference) ? Result.SUCCESS : Result.UNKNOWN;
    }
}
