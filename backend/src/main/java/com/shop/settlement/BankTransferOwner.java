package com.shop.settlement;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 우리가 보낸 이체를 가진 업무. 협력사 지급, 계좌 송금 환불, 예치금 출금처럼 이체 참조 번호로 통장의 출금과 맞춘다 (WC-37 B, WC-52 A).
 * 통장 대사가 번호, 금액, 출금 방향을 모두 확인한 뒤에만 {@link #reconciled}를 부른다. 이 업무들은 다른 길로 "은행과 맞음"을 만들지 않는다.
 * 통장 대사의 트랜잭션 안에서 불리고, 잠그는 순서는 통장 거래 → 이 업무의 행이다.
 */
public interface BankTransferOwner {

    /**
     * 이 번호로 보낸 이체.
     *
     * @param amt       통장에서 나갈 원화. 외화 지급처럼 아직 모르면 null이고, 그때는 blockedCn이 있어야 한다
     * @param blockedCn 저절로 완료로 넘기면 안 되는 까닭(승인 전, 취소됨, 담당자가 완료로 적기 전, 승인한 때와 다름). 차이 건에 그대로 보인다. 없으면 null
     * @param confirmedByAdminId 완료로 적은 관리자. 배치가 맞춘 뒤 남은 차이를 닫을 때 책임자로 적는다. 없으면 null
     */
    record Transfer(long rowId, Long amt, String blockedCn, Long confirmedByAdminId) {
        public Transfer { if (amt == null && blockedCn == null) throw new IllegalArgumentException("금액을 모르는 이체에는 까닭이 있어야 함"); }
    }

    /** BANK_MATCH_TARGET 값. 예: SUPPLIER_PAYMENT */
    String targetCd();

    /** 값으로 적을 표의 물리명 */
    String tableNm();

    /** 이 번호의 이체를 잠근다. 다시 보내 번호가 바뀐 앞 시도는 돌려주지 않는다. 없으면 null */
    Transfer lock(String transferReferenceNo);

    /** 통장에서 나간 것을 확인했다. 같은 일을 두 번 불러도 한 번만 */
    void reconciled(long rowId, long bankTransactionId, LocalDateTime transactedAt);

    /** 나갔던 돈이 되돌아왔다. 완료를 풀고 다시 보낼 수 있게 한다. 다시 보낼 때는 새 번호를 쓴다 (WC-432 A) */
    void returned(long rowId, long bankTransactionId, LocalDateTime returnedAt);

    /** 이때보다 먼저 완료로 적혔는데 아직 통장과 맞지 않은 이체 */
    List<Transfer> findUnseen(LocalDateTime paidBefore);
}
