package com.shop.common.persistence;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.sql.DataSource;
import java.util.ArrayDeque;
import java.util.Deque;

/**
 * 커밋한 뒤 DB 연결까지 돌려준 다음에 할 일 (안정화 과제 STB-113). 결제사나 문자 업체를 부르고 새 트랜잭션을 여는 일은 이것으로 미룬다.
 * <p>스프링의 afterCommit 안에서는 앞 트랜잭션의 연결을 아직 쥐고 있다. 거기서 새 트랜잭션을 열면 요청 하나가 연결 두 개를 쓴다.
 * <ul>
 * <li>같은 스레드에서 이어서 돈다. 부르는 쪽은 전처럼 일이 끝난 다음에 답을 받는다.</li>
 * <li>되돌려진 트랜잭션의 일은 버린다. 트랜잭션이 겹쳐 있으면 가장 바깥 것이 연결을 돌려준 다음에 돈다.</li>
 * <li>저장점(NESTED)까지만 되돌린 안에서 맡긴 일은 버려지지 않는다. 바깥이 커밋되면 돈다. 지금 그렇게 쓰는 곳은 없다.</li>
 * <li>일이 실패해도 이미 커밋된 것을 바꾸지 않으므로 던지지 않고 로그만 남긴다. 다시 할 길(배치)은 부르는 쪽이 갖춘다. 앱이 그 사이 꺼진 때도 같다.</li>
 * </ul>
 */
public final class AfterRelease {

    private static final Logger log = LoggerFactory.getLogger(AfterRelease.class);

    private static final class State {
        int open;
        final Deque<Runnable> tasks = new ArrayDeque<>();
    }

    private static final ThreadLocal<State> STATE = new ThreadLocal<>();

    private AfterRelease() {}

    /** 트랜잭션이 없으면 바로 한다 */
    public static void run(Runnable task) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            task.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) return;
                State s = STATE.get();
                if (s == null) safely(task);   // 이 관리자가 연 트랜잭션이 아님
                else s.tasks.add(task);
            }
        });
    }

    private static void safely(Runnable task) {
        try {
            task.run();
        } catch (RuntimeException e) {
            log.warn("커밋 뒤에 할 일이 실패함 (저장된 것은 그대로)", DbErrors.forLog(e));
        }
    }

    /** 연결을 돌려준 바로 다음에 미룬 일을 돌리는 트랜잭션 관리자 */
    static final class Manager extends JdbcTransactionManager {

        Manager(DataSource dataSource) { super(dataSource); }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
            super.doBegin(transaction, definition);
            State s = STATE.get();
            if (s == null) STATE.set(s = new State());
            s.open++;
        }

        @Override
        protected void doCleanupAfterCompletion(Object transaction) {
            try {
                super.doCleanupAfterCompletion(transaction);
            } finally {
                State s = STATE.get();
                if (s != null && --s.open <= 0) {
                    STATE.remove();   // 미룬 일이 여는 트랜잭션은 자기 것을 새로 센다
                    s.tasks.forEach(AfterRelease::safely);
                }
            }
        }
    }
}
