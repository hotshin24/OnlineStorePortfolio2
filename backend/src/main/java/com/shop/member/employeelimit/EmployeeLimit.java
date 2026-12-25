package com.shop.member.employeelimit;

/**
 * 임직원 한 명의 한 해 할인 한도와 금액이 바뀌는 사건 (회원 C-312 A·C-313 A, 확정설계_회원.md 1-11, 1-15~1-18).
 * 사건을 한 번만 처리하는 것은 주문 상태와 환불 요청 키가 맡는다. 한도 행을 잠근 뒤 다시 읽은 값으로 부른다.
 *
 * @param limit      적용 한도
 * @param reserved   결제 대기 주문이 잡은 금액
 * @param used       결제가 끝난 금액
 * @param mergedUsed 병합으로 넘어온 금액. 한도를 넘을 수 있다
 * @param restored   취소·반품으로 돌려준 누계
 */
public record EmployeeLimit(State state, long limit, long reserved, long used, long mergedUsed, long restored) {

    public enum State { AVAILABLE, ELIGIBILITY_ENDED, MERGED, CLOSED }

    /** 병합된 행의 주문을 처리한 결과. survivor는 병합 사슬의 끝에 있는 행이다 */
    public record Pair(EmployeeLimit old, EmployeeLimit survivor) {}

    public EmployeeLimit {
        if (limit < 0 || reserved < 0 || used < 0 || mergedUsed < 0 || restored < 0) throw new IllegalArgumentException("금액은 0 이상이다");
        if (Math.addExact(reserved, used) > limit) throw new IllegalArgumentException("예약과 사용의 합이 한도를 넘는다");
    }

    /** 남은 한도. 넘어온 금액이 커서 0보다 작아지면 0으로 본다 */
    public long remaining() {
        return Math.max(0, limit - reserved - used - mergedUsed);
    }

    public boolean canReserve(long amt) {
        return state == State.AVAILABLE && amt > 0 && remaining() >= amt;
    }

    /** 이보다 낮은 한도로는 바꿀 수 없다: 쓴 금액 + 결제 대기 주문이 잡은 금액 + 병합으로 넘어온 금액 (C-312 A, C-324 A) */
    public long minimumLimit() {
        return Math.addExact(Math.addExact(reserved, used), mergedUsed);
    }

    /** 관리자가 한도를 바꿈. 넘어온 금액 때문에 이미 한도를 넘은 회원은 낮출 수 없고, 올리는 것은 된다 */
    public boolean canChangeLimit(long newLimit) {
        return state == State.AVAILABLE && newLimit >= 0 && (newLimit > limit || newLimit >= minimumLimit());
    }

    /** 주문 생성 */
    public EmployeeLimit reserve(long amt) {
        if (!canReserve(amt)) throw new IllegalStateException("임직원 할인 한도가 모자라거나 쓸 수 없는 상태다");
        return with(state, reserved + amt, used, mergedUsed, restored);
    }

    /** 결제 승인. 자격이 끝났거나 해가 바뀌었거나 병합됐어도 이미 예약한 주문은 받는다 */
    public EmployeeLimit settle(long amt) {
        need(amt, reserved);
        return with(state, reserved - amt, used + amt, mergedUsed, restored);
    }

    /** 결제 만료, 결제 전 취소 */
    public EmployeeLimit release(long amt) {
        need(amt, reserved);
        return with(state, reserved - amt, used, mergedUsed, restored);
    }

    /** 결제 뒤 취소, 반품. 언제나 주문한 해의 행에 부른다 */
    public EmployeeLimit restore(long amt) {
        need(amt, used);
        return with(state, reserved, used - amt, mergedUsed, restored + amt);
    }

    /** 이 행을 survivor에 합친다. 옛 행의 금액은 그대로 둔다 */
    public Pair mergeInto(EmployeeLimit survivor) {
        if (state == State.MERGED || survivor.state == State.MERGED) throw new IllegalStateException("이미 병합된 행이다");
        return new Pair(with(State.MERGED, reserved, used, mergedUsed, restored), survivor.withMerged(reserved + used + mergedUsed));
    }

    /** 병합된 행의 주문이 만료됨: 두 행에서 함께 준다. 결제 승인은 옛 행에서 {@link #settle}만 부른다 */
    public Pair releaseMerged(long amt, EmployeeLimit survivor) {
        needMerged();
        return new Pair(release(amt), survivor.withMerged(-amt));
    }

    /** 병합된 행의 주문을 환불함: 두 행에서 함께 준다 */
    public Pair restoreMerged(long amt, EmployeeLimit survivor) {
        needMerged();
        return new Pair(restore(amt), survivor.withMerged(-amt));
    }

    private void needMerged() {
        if (state != State.MERGED) throw new IllegalStateException("병합된 행이 아니다. 잠근 뒤 다시 읽어야 한다");
    }

    private static void need(long amt, long have) {
        if (amt < 1 || amt > have) throw new IllegalStateException("되돌리거나 확정할 금액이 남은 금액보다 많다");
    }

    private EmployeeLimit withMerged(long delta) {
        return with(state, reserved, used, mergedUsed + delta, restored);
    }

    private EmployeeLimit with(State s, long r, long u, long m, long b) {
        return new EmployeeLimit(s, limit, r, u, m, b);
    }
}
