# STB-90 배치 잠금을 얼마나 늘릴까: 정의서와 코드의 차이 (2번, 2026-12-25)

**상태:** 28일 뒤로 미룸(1번). 코드만 읽고 견줬다. 돌려 보지 않았다.
**결론:** 코드를 정의서에 맞춘다. 정의서와 정책값은 바꾸지 않으므로 사용자에게 물을 것이 없다.

## 1. 무엇이 다른가

앱 배치는 도는 동안 작업 행의 잠금 만료 일시를 늘려, 같은 작업이 겹쳐 돌지 않게 한다.

| | 진행을 적을 때 잠금 만료 일시 |
|---|---|
| 정의서 (`SYS_BATCH_JOB.LOCK_EXPIRES_AT`, BT-3 A, BT-8 A) | 지금 + 진행 정체 제한 시간 |
| 코드 (`BatchRunner.BatchContext.progress`, STB-83) | 지금 + 실행 제한 시간 (더 김) |

겹쳐 도는 문제는 없다. 서버가 죽었을 때 다음 실행이 늦게 시작될 수 있다.

## 2. 앱 작업 31개

값은 2026-12-25 시연 DB의 작업 행이다. 관리자가 화면에서 바꿀 수 있다.

| 실행 한도 (분) | 정체 한도 (분) | 작업 |
|---|---|---|
| 3 | 2 | `SYS_NOTIFICATION_SEND` |
| 3 | 3 | `BATCH_MONITOR`, `PAY_MONITOR` |
| 5 | 3 | `PAY_APPROVAL_INQUIRY`, `PAY_WEBHOOK_PROCESS`, `PAY_REFUND_PROCESS`, `PAY_CANCEL_INQUIRY`, `PRD_PRICE_APPLY`, `PRD_PRICE_APPROVAL_EXPIRY`, `PRD_DISPLAY_START`, `SYS_NOTIFICATION_APPLY_RETRY`, `SYS_NOTIFICATION_RESULT_INQUIRY` |
| 10 | 5 | `ORD_PAYMENT_EXPIRY`, `ORD_WRITTEN_NOTICE_RESEND`, `ORD_RESALE_HOLD_MONITOR`, `MBR_MANUAL_GRADE_EXPIRY`, `MBR_SOCIAL_TOKEN_REVOKE`, `SYS_NOTIFICATION_DEADLINE_MONITOR`, `SYS_ADMIN_INACTIVE_LOCK`, `INV_GRADE_STANDARD_APPLY` |
| 30 | 10 | `SYS_CODE_DAILY_CHECK`, `PRD_RETENTION_PURGE`, `ORD_SUPPLY_DEADLINE_MONITOR` |
| 60 | 10 | `INV_RECON`, `PRD_DAILY_CHECK`, `ORD_DAILY_CHECK`, `PAY_DAILY_CHECK`, `DLV_DAILY_CHECK`, `SYS_DAILY_CHECK`, `ORD_AUTO_PURCHASE_CONFIRM`, `MBR_WITHDRAWAL_BATCH` |

## 3. 살아 있는 작업의 잠금이 먼저 풀리지 않나

새로 위험해지는 작업은 찾지 못했다.

- **감시가 이미 같은 기준을 쓴다.** `BatchMonitorService`는 마지막 진행 뒤 정체 한도가 지난 실행을 중단으로 적고 잠금을 푼다. 잠금만 기준이 달랐다.
- **매일 검증:** 규칙마다, 합계 규칙은 구간마다 진행을 적는다. 문장 하나가 30초로 막혀 있어, 정체 한도 10분에 닿으려면 한 규칙 안에서 30초짜리 문장이 20개 이어져야 한다.
- **업무 작업:** 대상 사이마다 10초가 지났으면 진행을 적는다. 그래서 대상 하나가 정체 한도보다 오래 걸릴 때만 문제가 된다.
- **조건 하나:** 외부 업체 호출의 제한 시간은 정체 한도보다 짧아야 한다. 알림 발송이 2분으로 가장 짧다. 1차의 업체는 모두 가짜라 지금은 해당이 없고, 실제 업체를 붙일 때 지켜야 한다.
- 첫 진행을 적기 전의 "시작 + 실행 한도"는 그대로 둔다. 첫 진행에서 만료가 앞당겨질 수 있지만(60분 → 10분) 첫 번째 까닭으로 괜찮다.

## 4. 얻는 것

작다. 서버가 죽은 뒤에도 감시가 정체 한도 뒤 5분 안에 잠금을 풀어 주므로, 차이는 길어야 약 5분이다. 감시가 돌지 못하는 때에는 더 길 수 있다.

## 5. 고칠 곳 (3번)

1. `BatchMapper.xml`의 `findJob`과 `BatchJobRow`에 `NO_PROGRESS_LIMIT_MINUTE_CNT`를 더한다.
2. `BatchRunner`가 `BatchContext`에 실행 한도 대신 이 값을 넘긴다. 시작할 때 잡는 잠금은 그대로 둔다.
3. 위의 "조건 하나"를 코드 설명에 적는다.

DB 구조와 시드는 그대로다. 이미 도는 실행은 관리자가 한도를 바꿔도 옛 값을 쓴다(지금과 같음).

## 6. 시험

1. 진행을 적은 뒤 잠금 만료 = 진행 시각 + 정체 한도.
2. 정체 한도 안에서는 다른 실행이 잡지 못하고, 지나면 잡는다.
3. 잠금을 넘겨준 실행은 다음 대상을 시작하지 않고, 새 실행의 잠금을 지우지 않는다.
4. 정체 한도를 넘지 않으면서 실행 한도보다 오래 도는 실행은 잠금을 끝까지 지킨다.
