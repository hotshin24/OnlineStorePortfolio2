#!/usr/bin/env python3
"""사용자가 12-25에 준 기술 목록이 어느 글에 얼마나 설명됐는지 (24번 세션).
사용: python3 tools/pdfgen/devlog/topics.py → docs/개발기록/기술목록.tsv와 요약. 코드 경로가 없으면 멈춘다.
한 줄: 기술 | 쓰는가 | 깊이 | 글 | 코드·근거
쓰는가: 씀 / 일부 / 개발에만(앱이 아니라 만드는 과정) / 만드는 중 / 목표만 / 안 씀
깊이: 3 전용 글이나 장이 있음, 2 한 절, 1 말만 나옴, 0 없음"""
import re, sys
from collections import Counter, defaultdict
from pathlib import Path
R = Path(__file__).resolve().parents[3]; J = 'backend/src/main/java/com/shop/'; C = 'frontend/customer/src/'; A = 'frontend/admin/src/'
T = {
'DB': f'''데이터 모델링|씀|3|01 29|db/migration/V9__ord.sql
정규화와 비정규화|씀|3|01 19|db/migration/V9__ord.sql
PK·FK·UNIQUE·CHECK|씀|3|01 33|db/migration/V8__inv.sql
인덱스와 SQL 튜닝|씀|3|05|db/migration/V9__ord.sql
트랜잭션과 ACID|씀|3|20 02|{J}common/persistence/LockConflictRetry.java
Lock과 Deadlock|씀|3|03 30 38|{J}member/service/MemberLockSupport.java
MVCC|씀|3|43|backend/src/main/resources/application.yml
동시성 제어|씀|3|03 25|{J}inventory/service/StockCommitmentService.java
데이터 무결성|씀|3|33 01|tools/pdfgen/ddl/neg
스냅샷|씀|3|43 19|db/migration/V9__ord.sql
이력 테이블|씀|2|01 33|{J}common/history/StatusHistory.java
파티셔닝|일부|3|43|db/migration/V4__sys_system.sql
마이그레이션|씀|3|40 39|db/migration/V13__seed.sql
백업과 복구|일부|2|39 40 46|tools/db_archive
마이그레이션 중단과 복구 (Atomic DDL, Crash Recovery)|개발에만|3|46|docs/개발기록/학습/46_마이그레이션_장애대응과_데이터무결성.md
대용량 데이터 처리|씀|2|연05 05 40|tools/scale_db
DB 계정과 권한 분리|씀|2|33 35|db/callback/afterMigrate__app_grants.sql''',
'Java·Spring': f'''객체지향 (캡슐화·추상화)|씀|1|12 13 14|{J}common/persistence/Audited.java
상속|씀|3|13|{J}common/persistence/Audited.java
다형성|씀|3|14|{J}payment/pg/PgClient.java
인터페이스|씀|3|12 14|{J}payment/pg/PgClient.java
컬렉션과 제네릭|씀|3|15 09|{J}common/persistence/LockConflictRetry.java
예외 처리|씀|3|09 21|{J}common/web/GlobalExceptionHandler.java
스트림|씀|2|09|{J}order/service/OrderCreateService.java
프로세스와 스레드|씀|3|연07 41|{J}ai/engine/AiRunExecutor.java
가상 스레드|일부|2|26 36|{J}ai/engine/AiRunExecutor.java
동기화와 비동기|씀|2|26 16|{J}ai/engine/AiRunExecutor.java
스레드 풀|씀|2|38 41|backend/src/main/resources/application.yml
IoC·DI|씀|3|16 02|{J}payment/pg/PgClient.java
MVC|씀|3|16|{J}order/api/OrderController.java
AOP|일부|2|02|{J}common/persistence/LockConflictRetry.java
JDBC와 MyBatis|씀|3|17 02|{J}common/persistence/AuditInterceptor.java
REST API|씀|3|21|{J}common/web/GlobalExceptionHandler.java
트랜잭션 관리|씀|3|02 20|{J}inventory/service/StockCommitmentService.java
디자인 패턴|씀|3|12|{J}payment/pg/PgClient.java
배치 처리|씀|3|11|{J}batch/BatchRunner.java
인증과 인가|씀|3|10|{J}admin/web/AdminPermissionInterceptor.java''',
'프론트엔드': f'''HTML·CSS|씀|3|06 44|frontend/tokens.css
JavaScript·TypeScript|씀|3|44|{C}lib/order.ts
React|씀|3|06 44|{C}components/ui/ListboxSelect.tsx
Next.js|씀|3|06 44|{C}app/layout.tsx
컴포넌트 구조|씀|2|06|{C}components/ui/ListboxSelect.tsx
DOM|씀|3|44|{C}components/ui/ListboxSelect.tsx
상태 관리|씀|3|44|{C}components/layout/session.ts
반응형 웹|씀|3|44|frontend/tokens.css
서버 데이터와 클라이언트 상태|씀|3|44 06|{A}lib/queryClient.ts
API 연동|씀|2|06 21|{A}lib/api.ts
브라우저 캐시|씀|3|44|{C}lib/catalog.ts
웹 접근성|씀|2|06|frontend/e2e/tests/customer/a11y.spec.ts
화면 자동 시험|씀|2|04|frontend/e2e/playwright.config.ts''',
'AI': f'''LLM|만드는 중|2|07 42|{J}ai/model
AI Agent|만드는 중|3|07 36|{J}ai/engine/AiRunLoop.java
Multi-Agent System|만드는 중|2|36|{J}ai/run/AiRunService.java
Tool Calling|만드는 중|3|07 26|{J}ai/agent/FindTools.java
Agent Orchestration|만드는 중|1|36|{J}ai/engine/AiRunLoop.java
Harness|만드는 중|1|04 36|tools/ai_vc
역압력과 진행 중 일의 제한|개발에만|3|49 38|docs/개발기록/학습/49_역압력과_독립품질보증.md
On-demand Agent (API 임시 작업자)|개발에만|3|48 27|docs/개발기록/API크레딧_활용계획_2026-12-25.md
Prompt Engineering|만드는 중|1|07|{J}ai/agent
Structured Output|만드는 중|3|36|{J}ai/answer/AiAnswerReader.java
Embedding|만드는 중|3|42|docs/AI서비스검토/검색고도화_임베딩과벡터_비교_13번.md
Vector Search|만드는 중|3|42|docs/AI설계_구현현황.md
Hybrid Search|만드는 중|3|42|docs/AI설계_구현현황.md
Reranking|만드는 중|3|42|docs/AI설계_구현현황.md
자연어 검색|만드는 중|3|42 23|{J}ai/search/ProductSearch.java
RAG|안 씀|2|42 37|docs/AI설계_구현현황.md
ONNX Runtime|만드는 중|2|42|docs/AI서비스검토/검색고도화_임베딩과벡터_비교_13번.md
모델 양자화|만드는 중|2|42|docs/AI서비스검토/검색고도화_임베딩과벡터_비교_13번.md
AI 평가 지표|만드는 중|3|42 04|tools/search_eval/metrics.py
토큰과 비용 관리|만드는 중|2|07 36|{J}ai/engine/AiRunAllowance.java
AI 보안과 개인정보|만드는 중|2|07 36|{J}ai/engine/AiPrivateText.java''',
'운영체제·인프라': '''프로세스와 스레드의 관계|씀|3|41 연07|docs/개발기록/07_병렬분산_개발체제.md
멀티태스킹|개발에만|3|41|docs/개발기록/07_병렬분산_개발체제.md
동시성과 병렬 처리|씀|3|연07 41|docs/개발기록/07_병렬분산_개발체제.md
CPU 코어와 스케줄링|개발에만|3|41 27|docs/개발기록/학습/27_개발방법론과_AI협업.md
메모리와 가상 메모리|개발에만|3|41|docs/개발기록/학습/27_개발방법론과_AI협업.md
Swap|개발에만|3|41|docs/개발기록/학습/27_개발방법론과_AI협업.md
SSD와 HDD|개발에만|3|41|docs/개발기록/학습/27_개발방법론과_AI협업.md
Docker|씀|3|41|compose.yaml
가상화|개발에만|3|41|compose.yaml
WSL2|개발에만|3|41|docs/개발기록/학습/30_2-4차와_홈서버_과정기록.md
Linux|씀|2|41|.github/workflows/db-test.yml
SSH|개발에만|2|41|docs/개발기록/학습/30_2-4차와_홈서버_과정기록.md
VPN|개발에만|2|41|docs/개발기록/학습/30_2-4차와_홈서버_과정기록.md
Nginx와 Reverse Proxy|목표만|2|39 41|docs/db/2-4차구현/배포구조_검토_2026-12-25.md
CI/CD|일부|2|04 27 41|.github/workflows/db-test.yml
Health Check|일부|2|39|compose.yaml
무중단 배포|목표만|3|39|docs/db/2-4차구현/배포구조_검토_2026-12-25.md
Blue-Green Deployment|목표만|3|39 46|docs/db/2-4차구현/배포구조_검토_2026-12-25.md
Rollback|목표만|2|39 40 46|docs/개발기록/학습/39_배포_10초와_2분.md
모니터링과 관제|일부|2|11|docs/아키텍처고도화/구성도.md''',
}


def main():
    out, bad = [], []; L = R / 'docs/개발기록'
    have = {p.name[:2] for p in (L / '학습').glob('[0-9][0-9]_*.md')}
    for area, t in T.items():
        for l in t.split('\n'):
            n, use, dep, docs, code = l.split('|')
            if not (R / code).exists(): bad.append((n, code))
            miss = [d for d in docs.split() if not d.startswith('연') and d not in have]
            if miss: dep = '0'; docs += f' (아직 없음: {" ".join(miss)})'
            out.append((area, n, use, dep, docs, code))
    assert not bad, bad
    (L / '기술목록.tsv').write_text('분야\t기술\t쓰는가\t깊이(0~3)\t글(학습 번호, 연 = 연대기)\t코드나 근거\n' + '\n'.join('\t'.join(r) for r in out) + '\n')
    c = defaultdict(Counter)
    for r in out: c[r[0]][r[3]] += 1
    print('기술', len(out), {k: dict(sorted(v.items(), reverse=True)) for k, v in c.items()}); print('쓰는가', dict(Counter(r[2] for r in out)))
    print('얕거나 없는 것', [r[1] for r in out if r[3] in '01'])


main()
