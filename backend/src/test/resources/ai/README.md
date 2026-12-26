# 검토한 AI 시험 목록

## 사은품 예약 대사 (C36-018)

- 설계 원문: `tools/pdfgen/handoff/orig_2026-12-13-freebie.md`, 결정 IC-537 및 OC-362 A~OC-364 A.
- 결정 연결: `tools/pdfgen/inv/decision.py`의 IC-537. 사은품 예약 수량을 주문의 예약 기록 합계와 대조하고 재고 예외로 제공한다.
- 확정 이름: `docs/db/naming/approved_changes.tsv` CODE:102278, `INTERNAL_RECONCILIATION_FREEBIE`.
- `AiCatalogTest`의 설명표 기대 목록과 `tool_permissions.tsv`의 `DAILY_CHECK_EXPLAINER.stock_exceptions.type`에 이 값 하나를 추가한다.
- 메뉴 `INV_STOCK:READ`, 담당 범위 `WAREHOUSE`, 읽기 전용, 20행 상한, 반환 필드는 유지한다. 권한·범위를 넓히지 않는다.
- srv4 실행 160535942739(AiCatalogTest), 160535942811(AiToolPermissionTest)의 차이는 이 유형 하나였다.
- 서버 통합판의 사은품 설명표·BatchTools 유형 추가와 함께 검증해야 한다. s36-ci 자체의 제품 파일에는 이 추가가 아직 없으므로, 이 기록은 통과 증거가 아니다.
