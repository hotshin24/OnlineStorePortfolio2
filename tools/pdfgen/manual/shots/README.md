# 메뉴얼에 넣을 새 사진 (11번 세션, 2026-12-25)

이 폴더에 아래 이름으로 `.png`나 `.jpg`를 넣고 `/usr/bin/python3 tools/pdfgen/manual/gen.py <작업 폴더> --install`을 돌리면 메뉴얼에 들어간다. 글은 고칠 필요가 없다. 넣은 사진은 자르지 않으므로 보여 줄 부분만 찍는다. 같은 이름의 예전 사진(`tools/pdfgen/screen/frontend/img`)보다 여기 것을 먼저 쓴다.

**찍는 법:** 시연 사이트를 새 판으로 바꾼 뒤, 창 너비 1280px. 관리자는 `admin.root`. 데모 자료만 나오게 하고, 이름과 연락처는 가려진 그대로 찍는다. 확인하려고 자료를 새로 만들거나 바꾸지 않는다.

## 새로 필요한 것 (없으면 그 자리는 빠진 채로 나온다)

| 파일 이름 | 화면 | 보여 줄 것 |
|---|---|---|
| `new_pg_settings` | 관리자 `/pg-settings` | 라우팅 탭의 표 |
| `new_pii_breach` | 관리자 `/pii-breaches` | 사고 상세. 데모에 사고가 없으면 찍지 않는다 |
| `new_ai_panel` | 관리자 오른쪽 위 [AI 도우미] | 운영 도우미의 답과 출처. "테스트 모델 답" 표시가 보이게. AI가 꺼진 판이면 찍지 않는다 |
| `new_ai_usage` | 관리자 AI 사용량·시험 | 사용량·비용 탭 |
| `new_ops_integrity` | 관리자 관제센터 | 무결성 탭 |
| `new_ops_storage` | 관리자 관제센터 | 저장 공간 탭의 위쪽(지금 볼 것, 디스크) |
| `new_ai_ask` | 고객 [Ask] | Find products의 답. 조건은 위와 같다 |

## 다시 찍으면 좋은 것 (지금은 좁은 창이나 예전 색으로 찍은 사진)

| 파일 이름 | 화면 |
|---|---|
| `admin_14_sends`, `admin_14_templates`, `admin_14_job_detail` | 알림 발송 조회, 문구 상세, 배치 작업 상세 |
| `admin_15_user_list`, `admin_15_user_detail`, `admin_15_roles` | 계정 목록, 계정 상세, 역할·권한 표 |
| `admin_16_access`, `admin_16_review`, `admin_16_action`, `admin_16_change` | 접속 기록, 점검 요약, 작업 로그, 데이터 변경 로그 |
| `admin_02_list`, `admin_02_detail`, `admin_04_list`, `admin_05_list`, `admin_12_detail` | 주문 목록·상세, 출고 목록, 재고 목록, 회원 상세 (20일에 바뀐 배경색 전) |

## 찍은 것과 찍지 않은 것 (12-25 13:20, 시연 사이트 `bc245980e`)

- 넣은 것: 이 폴더의 `.jpg` 20장. 조회만 했고 저장한 것은 없다. 조회한 기록(개인정보 접속 기록)은 남았다.
- 찍지 않은 것: `new_ai_ask`, `new_ai_panel`, `new_ai_usage`(이 판은 AI가 꺼져 있음), `new_pii_breach`(사고 자료가 없음), `new_ops_storage`(저장 공간 수집이 꺼져 있어 빈 화면).
- 화면이 또 바뀌면 이 사진들도 다시 찍는다.
