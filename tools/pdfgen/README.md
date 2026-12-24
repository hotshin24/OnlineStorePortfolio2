# PDF 생성 스크립트

회원·상품·주문·결제·배송 도메인 문서 PDF를 만드는 스크립트다. `build.sh`는 회원 도메인만 만들고, 상품·주문·결제·배송은 아래 "상품·주문·결제 도메인"의 명령으로 따로 만든다. HTML을 만든 뒤 Chrome headless로 A4 PDF를 출력한다 (글꼴 한글 AppleGothic, 코드 Monaco. Apple SD Gothic Neo·Menlo·Pretendard는 Chrome이 Type3 조각 글꼴로 넣어 PDF 텍스트 검색이 안 되어 2026-12-01에 바꿈. 새 글꼴은 일반 TTF만 쓴다).

## 실행

```bash
tools/pdfgen/build.sh /tmp/pdfout            # 출력 폴더에만 생성
tools/pdfgen/build.sh /tmp/pdfout --install  # docs/pdf/의 PDF 6개를 덮어씀
```

## 구성

| 폴더 | 파일 | 만드는 문서 |
|---|---|---|
| `cols/` | `data.py` 테이블·컬럼·코드 값 (단일 출처)<br>`order.py` 테이블·컬럼 그룹 순서 (규칙 8)<br>`related.py` 코드 값별 관련 정보<br>`render.py` 렌더러 (`--phase1`이면 1차 테이블만 담은 판, `order.py`의 `PHASE`·`PHASE_COL`이 차수 칸을 정함: 1차 테이블 안의 컬럼은 "1차", "1차 생성 (2차 사용)"(C-121 A, 72개, assert로 개수 검사), "1차 (FK 2차)". 같은 이름 코드 컬럼은 정의서 순서로 처음 나온 곳에 값 행을 두고 뒤에는 ↺ 참조 행(PYC-86 A, `FOLD_FIRST`). 코드 값 행 ☑는 그 컬럼이 확정됐을 때만(C-124 A)) | `회원_테이블이름_확정.pdf`, `회원_컬럼정의서_검토용.pdf`, `회원_테이블이름_확정_1차.pdf`, `회원_컬럼정의서_검토용_1차.pdf` |
| `cmm/` | `cmm.py` (`cols/data.py`의 코드를 읽음) | `공통코드_CMM_CODE_회원도메인.pdf` (그룹 48개, 값 322개), `code_ids.json` (가상 CODE_ID) |
| `col_decision/` | `col_decision.py` 컬럼 검토 결정 C-1~C-255 (선택지·답변, C-229~C-239는 DB 전환 회원 적용, C-240은 생성 컬럼 표기, C-241~C-248은 28-4 목록 밖 탈퇴 처리·보유 기간·FK 인덱스, C-249~C-252는 상품 넘김 받기, C-253은 1차 확정 칸 정리, C-254~C-255는 암호문 길이·순환 FK 닫기) | `회원_컬럼검토_결정.pdf` |
| `rules/` | `rules.py` 지시 규칙 1~8 (정렬 예시는 `cols/order.py`에서 읽음) | `DB설계_지시규칙_1-8.pdf` |
| `policy/` | `content.py` 조문 내용<br>`render.py` 렌더러<br>`prd_content.py`, `ord_content.py`, `pay_content.py`, `dlv_content.py`, `inv_content.py`와 렌더러 `render_domain.py` (상품·주문·결제·배송·재고) | `회원도메인_정책명세.pdf`, `상품도메인_정책명세.pdf`, `주문도메인_정책명세.pdf`, `결제도메인_정책명세.pdf`, `배송도메인_정책명세.pdf`, `재고도메인_정책명세.pdf` |
| `decision_change/` | `chg.py` 변경 안내 쪽<br>`merge.swift` PDF 앞에 쪽 붙이기 | 회원결정 3·4·6·7·8·9·10·12·13·15·17·18·20·21·22·23·24·25·26·27·28·30·31·32·35·37·39·41·42·43·44·46·47번, 선행결정 3·5·6·14·15번의 첫 쪽, 선행결정 13번(알림 NT-3 B, `SN` → `chgN13`, 2026-12-05) |
| `erd/` | `erd.py` ERD 생성 (`cols/data.py`·`order.py`를 읽고 `prd/erd_prd.py`, `ord/erd_ord.py`, `pay/erd_pay.py`, `dlv/erd_dlv.py`를 불러 씀, `build.sh`와 별도 실행) | `docs/mmd/*.mmd` 6개, `docs/drawio/전체_ERD.drawio` |
| `prd/` | `data.py` 상품 테이블·컬럼·코드 값 (단일 출처, 확정 표시 포함)<br>`cmm.py` 공통코드 (회원 `code_ids.json` 뒤에 이어서 발번)<br>`render.py`, `col_review.py`(PC-n), `erd_prd.py` | `상품_테이블이름_검토.pdf`, `상품_컬럼정의서_검토용.pdf`, `상품_컬럼검토_결정.pdf`, `공통코드_CMM_CODE_상품도메인.pdf` |
| `prd_decision/` | `gen.py`, `data1~3.py` 상품결정 본문과 설계 패턴 (패턴 문서는 `pattern_shell.py` 틀) | `상품결정_NN_*.pdf` 74개, `상품도메인_설계패턴_53.pdf` |
| `ord/` | `data.py` 주문 테이블·컬럼·코드 값 (단일 출처, `CONFIRMED_GROUPS` 확정 표시, `PHASE`·`PHASE_COL` 차수 칸)<br>`render.py`, `col_review.py`(OC-n), `erd_ord.py` | `주문_테이블이름_검토.pdf`, `주문_컬럼정의서_검토용.pdf`, `주문_컬럼검토_결정.pdf` (공통코드 PDF는 없음. `cmm.py`가 `code_ids_ord.json`에 가상 `CODE_ID`를 매기고 정의서 메모 칸에 적음, 2026-12-05) |
| `pay/` | `data.py` 결제 테이블·컬럼·코드 값 (단일 출처, 확정 표시·`CONFIRM`·차수 `PHASE`·`PHASE_COL` 포함, 원장·로그·대사의 FK 없는 값 참조는 `ref()`)<br>`render.py`(`ord/style.css`를 함께 씀, `col_review.py`의 `C`를 읽어 PYC 범위 계산), `col_review.py`(PYC-n, 새 결정은 `C` 끝에), `erd_pay.py` | `결제_테이블이름_검토.pdf`, `결제_컬럼정의서_검토용.pdf`, `결제_컬럼검토_결정.pdf` (공통코드 PDF는 아직 없음, `CODE_ID` 미발번) |
| `ord_decision/` | `gen.py`, `d1~3.py`, `md.py`, `orig/`(결정 당시 원문) 주문결정 본문과 설계 패턴. 나중에 바뀐 결정은 `gen.py`의 `CHANGES`에 변경 안내를 적는다 (지금 5-5, 9-2, 3-6, 4-4, 6-4, 7-3, 3-9, 4-6, 8-3, 5-4) | `주문결정_NN-NN_*.pdf` 80개, `주문도메인_설계패턴_80.pdf` |
| `pay_decision/` | `gen.py`, `fields.py`(12개 분야 이름·소개·패턴 수), `orig/`(2026-11-25 대화 원문, 패턴마다 질문과 답변, `history_1~4.md` 부록). `ord_decision/`의 `md.py`·`style.css`를 함께 쓴다. 선택지·추천·답은 원문에서 읽고, 답이 한 글자가 아니었던 2-1·7-1·12-4는 `CHOSEN`, 결정 단계 기록은 `NOTE`, 나중에 바뀐 결정의 변경 안내는 `CHANGES`(지금 4-3, 10-1)에 적는다 | `결제결정_NN-NN_*.pdf` 76개, `결제도메인_설계패턴_76.pdf` |
| `dlv/` | `data.py` 배송 테이블·컬럼·코드 값 (단일 출처, `CONFIRM`·`POLICY`·`EXTERNAL_SOURCED` 포함, 주문·클레임 ID는 `ref()`)<br>`render.py`(`pay/render.py`에서 가져옴), `col_review.py`(전제·축, T-n, DC-n 결정 242개를 대화 원문 그대로, 새 결정은 `C` 끝에, 배송 사고 보강 DC-207~DC-222는 `acc1212.py`가 `orig/accident_2026-12-12.md`에서 읽음, 창고 본 설계 넘김 DC-223~DC-228은 `handoff/q1212e.py`가 `handoff/orig_2026-12-12e.md`에서 읽음), `split.py <폴더>`(결정 하나당 HTML, `names.txt`에 파일 이름), `col_record.py <출력.html>`(DC-n만 모은 컬럼 검토 결정 기록), `erd_dlv.py` | `배송_테이블이름_검토.pdf`, `배송_컬럼정의서_검토용.pdf`, `docs/pdf/결정/배송결정/배송결정_<번호>_<제목>.pdf` 119개 (공통코드 PDF는 아직 없음) |
| `inv/` | `decision.py` 공통코드 `cmm.py`(회원·상품·배송·주문·결제 번호 뒤 그룹 1461~·값 102041~ 고정 블록, `code_ids_inv.json`을 `render.py`가 읽음, `build.py`가 회원부터 차례로 돌림, IC-489~IC-492)<br>재고 결정 571개(축 8개 결정 52개 + 후속 2개 + 테이블 T-1~T-11 + 컬럼 IC-1~IC-532, 재확인 질문 `RECONFIRM`)를 대화 원문 그대로 (튜플에 "무엇을 정하나"와 "설명·예시"가 따로 있음, 변경 안내 `CHANGED`, 다른 결정으로 정해진 세부 `SETTLED`), `split.py <폴더>`(결정 하나당 HTML, `names.txt`). `add_decision.py <결정.txt> [<변경안내.txt>]`(결정 원문 추가). `data.py` 테이블 7개·컬럼·코드 단일 출처(`CONFIRM`, `POLICY`, 이름 확정 `NAME_CONFIRMED`), `render.py <폴더>`(names.html, columns.html), `col_record.py <출력.html>`(IC-n 기록 → `재고_컬럼검토_결정.pdf`), `erd_inv.py`(`erd/erd.py`가 부름) | `docs/pdf/결정/재고결정/` 105개(`재고결정_<NN-NN>_<제목>.pdf`, `재고결정_T-<NN>_<제목>.pdf`, `재고결정_IC-<NN>_<제목>.pdf`), `docs/pdf/테이블_컬럼/05_재고/` |
| `wms/` | 창고(WMS) 도메인: 창고·로케이션 마스터 (2026-12-05 WC-1~WC-13)와 사은품 품목(2차)·운영자재 품목(4차) 마스터 (2026-12-12 WC-101~WC-128, 질문 원문 `wms/orig/*.md`, 새 값은 늦은 블록 103761~103780 `WMS_LATE2_COLS`, 결정 PDF는 `util/split_decisions.py wms`), 4차 창고 본 설계 (2026-12-12 WC-129~WC-194, 테이블 19개는 `core.py`(`data.py` 끝에서 `install()`), 결정 기록 원문은 `core_review.py`가 `orig/10~21`에서 읽어 `col_review.py`가 잇고, 새 코드는 블록 그룹 1901~·값 104401~), 2차 법률 검토 (2026-12-12 WC-195~WC-200, 원문 `orig/22_법률검토.md`를 `legal_review.py`가 읽음, 이어서 2026-12-13 WC-266은 `orig/23_법적절차반출.md`, 정책값 2개는 늦은 블록 3 정책 값 끝 104500·104501). `data.py` 테이블 23개·컬럼·코드 단일 출처(`CONFIRM`, `CODE_PHASE`), `render.py <폴더>`(names.html, columns.html, 같은 폴더 `code_ids_wms.json` 필요), `cmm.py <폴더> <code_ids.json> <prd> <dlv> <ord> <pay> <inv>`(재고 뒤 그룹 1521~·값 102281~ 고정 블록), `col_review.py <출력.html>`(WC-n 대화 원문), `erd_wms.py`(`erd/erd.py`가 읽음, 본 설계 테이블은 관리자·창고·로케이션·품목·상품·로트·자기 참조 FK 선을 빼고 개수를 설명 줄에), 정책명세 `policy/wms_content.py`(제6장이 본 설계, 결정 반영 칸에서 만듦), 설계 패턴 `wms_pattern/gen.py`(9개 축, 세부 68개)·`axes/wms.py` | `공급정산_테이블이름_검토.pdf`, `공급정산_컬럼정의서_검토용.pdf`·`.xlsx`, `공급정산_컬럼검토_결정.pdf`, `공통코드_CMM_CODE_창고도메인.pdf`, `공급정산_정책명세.pdf`, `테스트데이터_공급정산.xlsx` |
| `common/` | 공통코드 CMM (2026-12-05 CM-1~CM-57, CM-57은 2026-12-20 배포 전 명명 표준화의 코드 변경(상품 NS-53, 결제 NS-71, 재고 NS-76, 배송 NS-86, 운영 기반 NS-90에 적용)(질문 원문 `handoff/orig_2026-12-20-cm57.md`), CM-40~CM-51은 2026-12-13, CM-34~CM-37은 2026-12-07, CM-38은 2026-12-10, CM-39는 2026-12-12 배송 사고 넘김). `data.py` 테이블 3개(`SYS_CODE_GROUP`, `SYS_CODE`, `SYS_CODE_GROUP_COLUMN`)·정책 그룹 4개(`POLICY_GROUPS`) 단일 출처(`CONFIRM`, `POLICY_UNIT`), `render.py <폴더>`(names.html, columns.html, 같은 폴더 `code_ids_cmm.json` 필요), `cmm.py <폴더> <code_ids.json> <prd> <dlv> <ord> <pay> <inv> <wms>`(WMS 뒤 그룹 1541~·값 102301~ 고정 블록, 값 자리 102340까지), `col_review.py <출력.html>`(질문 원문 `orig/*.md`를 질문별로 나눠 읽음), `erd_common.py`(`erd/erd.py`가 `cmm-summary` 쪽). 정책명세 `policy/common_content.py`. 산출물은 `docs/pdf/테이블_컬럼/11_공통/` |
| `adm/` | 관리자 ADM 최소 설계 (2026-12-05 AD-1~AD-22, 2026-12-06 AD-23~AD-29, 2026-12-10 AD-30~AD-31, 2026-12-12~13 다른 도메인 넘김 AD-32~AD-35, 2026-12-13 1차 메뉴와 역할별 권한 AD-36~AD-45, 1차 메뉴 22개 `MENUS`·역할 8개 `ROLES`는 `data.py` 끝에 있고 정책명세 부록이 읽음). `data.py` 테이블 8개·컬럼·코드·정책값(`POLICY`) 단일 출처(`CONFIRM`), `render.py <폴더>`(names.html, columns.html, 같은 폴더 `code_ids_adm.json` 필요, 개인정보 보유 공통 컬럼 4개를 붙임), `cmm.py <폴더> <code_ids.json> <prd> <dlv> <ord> <pay> <inv> <wms> <cmm>`(공통코드 정책 블록 뒤 그룹 1561~·값 102461~ 고정 블록, 값 자리 102520까지, 정책 그룹 `ADMIN_POLICY`, 퇴사 보유 사유는 회원 그룹 1007에), `col_review.py <출력.html>`(AD-n 대화 원문), `erd_adm.py`(`erd/erd.py`가 `adm-summary` 쪽), 정책명세 `policy/adm_content.py` | `운영기반_테이블이름_검토.pdf`, `운영기반_컬럼정의서_검토용.pdf`·`.xlsx`, `운영기반_컬럼검토_결정.pdf`, `공통코드_CMM_CODE_관리자도메인.pdf`, `운영기반_정책명세.pdf`, `테스트데이터_운영기반.xlsx` |
| `sys/` | 시스템 SYS 설계 (2026-12-05 SY-1~SY-32, SY-29~SY-32는 법률 검토, 2026-12-06 SY-33~SY-35는 관리자 화면 질문, SY-36~SY-40은 다값 인덱스 시험과 [제안] 값 확정, 이후 넘김 SY-41~SY-55, 2026-12-10 SY-56~SY-61, 2026-12-12 정산 넘김 SY-62~SY-63(늦은 블록 6 `LATE_VALS8`·`DCT_LATE7` 104021~104040), 배송 사고 넘김 SY-64~SY-65(늦은 블록 7 `LATE_VALS9`·`DCT_LATE8` 104061~104080), 늦은 블록 5 `LATE_VALS5`·`DCT_LATE5` 103641~103700). `data.py` 테이블 13개(1차 10, 2차 3)·컬럼·코드·정책값(`POLICY`)·데이터 변경 대상 시드(`DATA_CHANGE_TARGET`) 단일 출처(`CONFIRM`), `render.py <폴더>`(names.html, columns.html, 같은 폴더 `code_ids_sys.json` 필요, 분리 보관에 개인정보 보유 공통 컬럼 4개), `cmm.py <폴더> <code_ids.json> <prd> <dlv> <ord> <pay> <inv> <wms> <cmm> <adm>`(관리자 블록 뒤 그룹 1581~·값 102521~ 고정 블록, 그룹 1620·값 102680까지, 정책 그룹 `SYSTEM_POLICY`, 판매 채널·운영체제·보유 사유는 회원 그룹 재사용), `col_review.py <출력.html>`(SY-n 대화 원문, 질문 원문은 `sys/orig/*.md`), `split.py <폴더>`(결정 하나당 HTML, Chrome PDF → `docs/pdf/결정/운영기반결정/시스템결정_SY-NN_제목.pdf`), `erd_sys.py`(`erd/erd.py`가 `sys-summary` 쪽), 정책명세 `policy/sys_content.py`, 선행결정 6번 변경 안내 `decision_change/chg.py`의 `SY`(`chgY06`), 패턴 `sys_pattern/gen.py`, 축별 `axes/sysd.py`(모듈 이름 `sys`는 파이썬 모듈과 겹쳐 `sysd`: `axes/gen.py sysd`, `axes/gen.py --compact sysd`) | `운영기반_테이블이름_검토.pdf`, `운영기반_컬럼정의서_검토용.pdf`·`.xlsx`, `운영기반_컬럼검토_결정.pdf`, `공통코드_CMM_CODE_시스템도메인.pdf`, `운영기반_정책명세.pdf`, `시스템도메인_설계패턴_55.pdf`·`축별_55.pdf`·`10개축.pdf` |
| `bat/` | 배치 BAT 최소 설계 (2026-12-05 BT-1~BT-24, 이후 법률 검토·넘김 BT-25~BT-45, 2026-12-10 BT-46~BT-48, 2026-12-12 정산 넘김 BT-49~BT-50, 배송 사고 넘김 BT-51). `data.py` 테이블 2개(`SYS_BATCH_JOB`, `SYS_BATCH_RUN`)·컬럼·코드·정책값(`POLICY`)·작업 목록(`JOBS` 77개 = 1차 47개 + 2차 30개(정산·이체 9개는 2026-12-12 BT-49 A, 배송 사고 감시 1개는 BT-51 A, 통계 `SYS_STAT_DAILY_AGGREGATE`는 2026-12-10 ST-35 A, 상품 판매 일 집계 `PRD_SALES_AGGREGATE`는 같은 날 상품 PC-338 A, 클레임 BT-37~BT-41, 프로모션 BT-42, 전시·리뷰·고객센터 BT-46), 알림 4개는 NT-28 A, 시스템·알림 3개는 BT-32~BT-36, 차수는 `JOB_PHASE`, 테스트 데이터 시드는 1차만 `JOBS_P1`) 단일 출처(`CONFIRM`), `render.py <폴더>`(names.html, columns.html, 같은 폴더 `code_ids_bat.json` 필요), `cmm.py <폴더> <code_ids.json> <prd> <dlv> <ord> <pay> <inv> <wms> <cmm> <adm> [<sys>]`(시스템 블록 뒤 그룹 1621~·값 102681~ 고정 블록, 값 자리 102720까지, 정책 그룹 `BATCH_POLICY`, 소유 도메인은 공통 그룹 `OWNER_DOMAIN` 재사용, 실행 계기 그룹 이름은 `BATCH_EXECUTION_TRIGGER`), `col_review.py <출력.html>`(BT-n 대화 원문), `erd_bat.py`(`erd/erd.py`가 `bat-summary` 쪽), 정책명세 `policy/bat_content.py`(부록 1차 작업 목록은 `render_domain.py`의 `APPENDIX`), 패턴 `bat_pattern/gen.py`, 축별 `axes/bat.py` | `운영기반_테이블이름_검토.pdf`, `운영기반_컬럼정의서_검토용.pdf`·`.xlsx`, `운영기반_컬럼검토_결정.pdf`, `공통코드_CMM_CODE_배치도메인.pdf`, `운영기반_정책명세.pdf`, `배치도메인_설계패턴_28.pdf`·`축별_28.pdf`·`6개축.pdf`, `테스트데이터_운영기반.xlsx` |
| `ntf/` | 알림 NTF 최소 설계 (2026-12-05 NT-1~NT-28, 이후 법률 검토·넘김 NT-29~NT-43, 2026-12-10 NT-44~NT-48, 2026-12-12 배송 사고 넘김 NT-49). `data.py` 테이블 2개(`SYS_NOTIFICATION_SEND`, `SYS_NOTIFICATION_TEMPLATE`)·컬럼·코드·정책값(`POLICY`)·알림 종류 목록(`TYPES` 47개, 클레임·프로모션 넘김 종류는 늦은 값 2 `LATE_VALS2` 103141~103160, 전시·리뷰·고객센터 넘김 12개와 배송 사고 1개는 늦은 값 3 `LATE_VALS3` 103701~103720, 대체 없는 종류는 `NO_FALLBACK`) 단일 출처(`CONFIRM`), `render.py <폴더>`(names.html, columns.html, 같은 폴더 `code_ids_ntf.json` 필요), `cmm.py <폴더> <code_ids.json> <prd> <dlv> <ord> <pay> <inv> <wms> <cmm> <adm> <bat> [<sys>]`(배치 블록 뒤 그룹 1641~·값 102721~ 고정 블록, 값 자리 102800까지, 정책 그룹 `NOTIFICATION_POLICY`, 실패 사유 그룹 이름은 결제와 겹쳐 `NOTIFICATION_FAILURE_REASON`), `col_review.py <출력.html>`(NT-n 대화 원문), `erd_ntf.py`(`erd/erd.py`가 `ntf-summary` 쪽), 정책명세 `policy/ntf_content.py`(부록 알림 종류 목록 2개), 패턴 `ntf_pattern/gen.py`(축 비교 문단은 NT-1 경위 원문에서 읽음), 축별 `axes/ntf.py`, 선행결정 13번 변경 안내는 `decision_change/chg.py`의 `SN`(→ `chgN13.html`, 원본 앞에 붙임) | `운영기반_테이블이름_검토.pdf`, `운영기반_컬럼정의서_검토용.pdf`·`.xlsx`, `운영기반_컬럼검토_결정.pdf`, `공통코드_CMM_CODE_알림도메인.pdf`, `운영기반_정책명세.pdf`, `알림도메인_설계패턴_30.pdf`·`축별_30.pdf`·`6개축.pdf`, `테스트데이터_운영기반.xlsx` |
| `clm/` | 클레임 CLM 설계 (2026-12-06 CL-1~CL-42, 모두 2차). `data.py` 테이블 4개(`CLM_CLAIM`, 1:1 정산 상세 `CLM_CLAIM_SETTLEMENT`, `CLM_CLAIM_ITEM`, `CLM_CLAIM_STATUS_HIST`)·컬럼·코드·정책값(`POLICY`) 단일 출처(`CONFIRM`), `render.py <폴더>`(names.html, columns.html, 같은 폴더 `code_ids_clm.json` 필요, 정산 상세에 개인정보 보유 공통 컬럼 4개), `cmm.py <폴더> <code_ids.json> <prd> <dlv> <ord> <pay> <inv> <wms> <cmm> <adm> <sys> <bat> <code_ids_ntf.json>`(관리자 늦은 블록 뒤 그룹 1661~·값 102841~ 고정 블록, 값 자리 102980까지, `code_ids_clm.json`), `col_review.py <출력.html>`(CL-n, 질문 원문은 `orig/*.md`를 질문별로 나눠 읽음, 그룹 첫 결정은 `GROUP_OF`), 결정별 PDF는 `util/split_decisions.py clm <폴더>`, `erd_clm.py`(`erd/erd.py`가 `clm-summary` 쪽), 정책명세 `policy/clm_content.py`(부록 상태 전이표, 넘김 사항의 다른 도메인 반영 표시), 패턴 `clm_pattern/gen.py`, 축별 `axes/clm.py`. 테스트 데이터·DDL 대응은 2차라 없음 | `고객지원_테이블이름_검토.pdf`, `고객지원_컬럼정의서_검토용.pdf`·`.xlsx`, `고객지원_컬럼검토_결정.pdf`, `공통코드_CMM_CODE_클레임도메인.pdf`, `고객지원_정책명세.pdf`, `클레임도메인_설계패턴_46.pdf`·`축별_46.pdf`·`8개축.pdf` |
| `dsp/` | 마케팅·전시 묶음의 전시 설계 (2026-12-07 PM-50~PM-100, 모두 3차). `data.py` 테이블 16개(전시 카테고리, 편입 규칙·예외·결과·아웃박스, 기획전·섹션, 편성 페이지·섹션·아이템, 콘텐츠·상품 태그, 공지, 노출 대상, 검색 사전, 게시 버전 이력)·코드·정책값(`DISPLAY_POLICY`), `render.py`, `col_review.py`(질문 원문 `orig/*.md`), `cmm.py`(프로모션 뒤, 그룹 1701~·값 103221~ 고정, `code_ids_dsp.json`), `erd_dsp.py`(`erd/erd.py`가 `dsp-summary` 쪽), 정책명세 `policy/dsp_content.py`, 패턴 `dsp_pattern/gen.py`, 축별 `axes/dsp.py`, 결정별 `util/split_decisions.py dsp`. 법률 검토(PM-95~PM-100)는 로컬 전용 `docs/pdf/법률검토/_src/dsp_gen.py`가 `마케팅전시_법률검토.pdf` 전시 부로 | 마케팅·전시 묶음 문서의 전시 부(`group/build.py`), `docs/pdf/결정/마케팅전시결정/전시결정_PM-NN_*.pdf`, `docs/mmd/마케팅전시_전시_관계요약.mmd` |
| `rvw/` | 마케팅·전시 묶음의 리뷰 설계 (2026-12-08 PM-101~PM-147, 법률 검토 PM-143~PM-147 포함, 모두 3차). `data.py` 테이블 4개(리뷰, 리뷰 미디어, 리뷰 신고, 리뷰 도움돼요)·코드·컬럼 없는 그룹 `REVIEW_DETAIL_RATING_ITEM`·정책값(`REVIEW_POLICY`), `render.py`, `col_review.py`(질문 원문 `orig/*.md`), `cmm.py`(전시 뒤, 그룹 1721~·값 103362~ 고정, 103361은 전시 공지 유형 `REVIEW_POLICY`, `code_ids_rvw.json`), `erd_rvw.py`(`erd/erd.py`가 `rvw-summary` 쪽), 정책명세 `policy/rvw_content.py`, 패턴 `rvw_pattern/gen.py`, 축별 `axes/rvw.py`, 결정별 `util/split_decisions.py rvw` | 마케팅·전시 묶음 문서의 리뷰 부(`group/build.py`), `docs/pdf/결정/마케팅전시결정/리뷰결정_PM-NNN_*.pdf`, `docs/mmd/마케팅전시_리뷰_관계요약.mmd` |
| `cs/` | 고객 지원 묶음의 고객센터 설계 (2026-12-08 CL-43~CL-91, 법률 검토 CL-86~CL-91 포함, 넘김 받기 CL-92~CL-101(CL-99~CL-101은 창고 본 설계 넘김의 클레임 몫, `handoff/q1212e.py`), 모두 3차). `data.py` 테이블 7개(1:1 문의, 문의 메시지, 문의 첨부 파일, 상품 Q&A, FAQ, 답변 템플릿, 법정 문서)·코드·컬럼 없는 그룹 `INQUIRY_TYPE`·정책값(`INQUIRY_POLICY`), `render.py`, `col_review.py`(질문 원문 `orig/*.md`), `cmm.py`(리뷰 뒤, 그룹 1741~·값 103501~ 고정, 주문 접수 경로 `EMAIL` 103569, `code_ids_cs.json`), `erd_cs.py`(`erd/erd.py`가 `cs-summary` 쪽), 정책명세 `policy/cs_content.py`, 패턴 `cs_pattern/gen.py`, 축별 `axes/cs.py`, 결정별 `util/split_decisions.py cs` | 고객 지원 묶음 문서의 고객센터 부(`group/build.py`), `docs/pdf/결정/고객지원결정/고객센터결정_CL-NN_*.pdf`, `docs/mmd/고객지원_고객센터_관계요약.mmd`, `docs/테스트데이터/테스트데이터_고객지원.xlsx` |
| `stat/` | 운영 기반 묶음의 통계 설계 (2026-12-10 ST-1~ST-39, 법률 검토 ST-36~ST-38 포함, ST-39는 2026-12-12 생산·소싱 넘김, 1차). `data.py` 테이블 2개(일 매출 통계 `SYS_STAT_DAILY_SALES`, 일 회원 통계 `SYS_STAT_DAILY_MEMBER`)·코드·정책값(`STAT_POLICY`)·2차 통계 목록(`LATER_STATS`) 단일 출처(`CONFIRM`), `render.py <폴더>`(같은 폴더 `code_ids_stat.json` 필요), `col_review.py`(질문 원문 `orig/*.md`), `split.py <폴더>`(결정별 HTML `통계결정_ST-NN_*`), `cmm.py <폴더> <회원부터 고객센터까지 json 17개>`(그룹 1761~1780·값 103721~103760 고정), `erd_stat.py`(`erd/erd.py`가 `stat-summary` 쪽, FK 없어 상자만), 정책명세 `policy/stat_content.py`(부록 2차 통계 목록). 통계가 다른 부에 더한 값은 그 부의 늦은 블록: 관리자 작업 유형 `STAT_DOWNLOAD`(시스템 `sys/data.py` `LATE_VALS6`, 103682), 권한 동작 `EXPORT`(관리자 `adm/cmm.py` `ADM_LATE_VALS2`, 102825), 배치 작업 `SYS_STAT_DAILY_AGGREGATE`(`bat/data.py` `JOBS` 1차 46번째). 패턴 `stat_pattern/gen.py`, 축별 `axes/statd.py`(파이썬 `stat` 모듈과 겹쳐 `statd`) | 운영 기반 묶음 문서의 통계 부, `docs/pdf/결정/운영기반결정/통계결정_ST-NN_*.pdf` |
| `aidb/` | 운영 기반 묶음의 AI 공통 테이블 (2026-12-24 AI-75~AI-96, 사용자 확정, 5개 157칸). `data.py`가 테이블·코드·번호·정책값(`AI_POLICY`) 단일 출처, `cmm.py`·`render.py`·`col_review.py`(결정 목록, 원문은 `ai/decision.txt`)·`erd_ai.py`, 정책명세 `policy/ai_content.py`. DDL은 `ddl/gen.py`(`model.TAIL`) → V28, 공통코드는 `ddl/codes.py`(`ai_files`) → V29, 권한·작업 행은 `ddl/seed.py`(`TAIL_SEED`) → V30. 기존 V 파일 번호를 밀지 않는다. 모든 AI 테이블은 20~40칸이고 `data.py`가 검사한다 | `docs/pdf/테이블_컬럼/10_운영기반/` 등 운영 기반 묶음 문서 |
| `stl/` | 공급·정산 묶음의 정산 설계 (2026-12-12 WC-14~WC-72, 법령 대조 WC-53~WC-58, 정산 넘김 받기 WC-59~WC-63, 배송 사고 넘김 받기 WC-64~WC-66, 생산·소싱 넘김 받기 WC-67~WC-72 포함, 모두 4차). `data.py` 테이블 19개(`SCM_SETTLEMENT_*`)·코드·정책값(`SETTLEMENT_POLICY`) 단일 출처(`CONFIRM`), `render.py <폴더>`(같은 폴더 `code_ids_stl.json` 필요), `col_review.py`(질문 원문 `orig/*.md`), `cmm.py <폴더> <회원부터 통계까지 json 18개>`(그룹 1781~1820·값 103781~104020 고정), `erd_stl.py`(`erd/erd.py`가 `stl-summary` 쪽), `pattern_review.py`(결정 전 검토본), 정책명세 `policy/stl_content.py`, 설계패턴 `stl_pattern/gen.py`·`axes/stl.py`, 결정 PDF는 `util/split_decisions.py stl` | `docs/pdf/테이블_컬럼/09_공급정산/`·`docs/pdf/정책명세/공급정산_정책명세.pdf`(정산 부), `docs/pdf/결정/공급정산결정/정산결정_*`, `docs/pdf/설계패턴/*/공급정산_*`, `docs/mmd/공급정산_정산_관계요약.mmd` |
| `sou/` | 공급·정산 묶음의 생산·소싱 설계 (2026-12-12 WC-201~WC-265, 법령 대조 WC-258~WC-265 포함, 2026-12-13 WC-268 지급 승인 기록, 모두 4차). `data.py` 테이블 28개(`SCM_*`)·코드·정책값(`SOURCING_POLICY`) 단일 출처(`CONFIRM`), `render.py <폴더>`(같은 폴더 `code_ids_sou.json` 필요), `col_review.py <출력.html>`(질문 원문 `orig/*.md`), `cmm.py <폴더> <code_ids.json> <prd> … <stat> <stl>`(그룹 1841~1900·값 104081~104400 고정), `erd_sou.py`(`erd/erd.py`가 `sou-summary` 쪽), 정책명세 `policy/sou_content.py`, 패턴 `sou_pattern/gen.py`·축별 `axes/sou.py`, 결정 PDF `util/split_decisions.py sou`. 묶음 문서는 `group/build.py`. |
| `group/` | 묶음 문서 빌드 (2026-12-06 도메인 통합 DG-6 B). `build.py <작업 폴더> [--install] [묶음 폴더 이름 ...]`: 작업 폴더에 도메인 공통코드 생성기 출력(`<폴더>/code_ids_*.json`, `cmm.html`)이 먼저 있어야 한다(회원부터 프로모션까지 `cmm.py` 차례). 묶음 4개(`GROUPS`: 운영기반 = 공통코드 `common`·관리자 `adm`·시스템 `sys`·배치 `bat`·알림 `ntf`, 마케팅전시 = `prm`, 고객지원 = `clm`, 공급정산 = 창고 `wms`·정산 `stl`)마다 도메인 `render.py`·`col_review.py`·`policy/render_domain.py`를 돌려 HTML을 부(部)로 이어 붙이고(표지·부 머리 띠, 옛 문서 이름을 묶음 이름으로 바꿈), 테이블 이름·정의서는 WebKit 가로, 결정 기록·정책명세·공통코드는 Chrome. 앞으로 설계할 도메인(전시·리뷰, 고객센터, 생산·소싱)은 `GROUPS`의 부 목록에 더한다 | `docs/pdf/테이블_컬럼/<묶음>/<묶음>_테이블이름_검토.pdf`·`_컬럼정의서_검토용.pdf`·`.xlsx`·`_컬럼검토_결정.pdf`, `docs/pdf/정책명세/<묶음>_정책명세.pdf`, `docs/pdf/테이블_컬럼/11_공통/공통코드_SYS_CODE_<묶음>.pdf` |
| `group/merge_html.py` | 도메인 문서 HTML 여러 개를 묶음 문서 하나로 잇는다 (2026-12-06 사용자 "법률검토, 설계패턴도 도메인 정리해줘."). `python3 group/merge_html.py <묶음 폴더 이름> <문서 이름> <출력.html> <도메인>=<입력.html> ...`, 입력은 각 `*_pattern/gen.py`·`axes/gen.py <adm|sysd|bat|ntf|statd|clm|prm|dsp|rvw>`·`axes/gen.py --compact`·법률검토 `_src/*_gen.py` 출력(Chrome). 본문의 옛 도메인 파일 이름은 묶음 이름으로 바꿈(`PAT`에 묶음 패턴 수·축 수: 운영기반 177·37, 마케팅전시 137·24, 고객지원 90·16, 공급정산 163·25(창고 본 설계 68 + 정산 39 + 생산·소싱 56)) | `docs/pdf/설계패턴/설계패턴/<묶음>_설계패턴_<n>.pdf`, `설계패턴_축별/<묶음>_설계패턴_축별_<n>.pdf`, `축별/<묶음>_설계패턴_<n>개축.pdf`, 법률검토(로컬 전용) `docs/pdf/법률검토/<묶음>_법률검토.pdf` |
| `pattern_shell.py` | 설계 패턴 검토본 6개가 함께 쓰는 틀 (2026-11-29 형식 통일 C안): 제목 "{도메인} 도메인 설계 패턴 (N개 분야/축, 패턴 N개)", 메타 줄, "이 문서" 상자, 목차(번호 제목 — 고른 안), 검토 경위, 분야마다 새 쪽, 패턴마다 설명 → 선택지 표(굵은 기호 추천, 파란 행 고른 안) → 추천 → 결정 상자(결정 뒤 변경은 붉은 글씨), 따로 묻지 않은 세부는 점선 상자. CSS는 `ord_decision/style.css` | - |
| `mbr_pattern/` | `gen.py <출력.html>` 회원 도메인 설계 패턴 검토본 (9개 분야, 패턴 47개). 본문은 `patterns.md`(2026-11-20 검토본 원문을 2026-11-29 원래 PDF에서 옮김, `#` 분야, `##` 패턴, `###` 세부 패턴), 부록은 `appendix.md`, 결정 상자는 `axes/mbr.py`의 `DEC`·`CHG`에서 읽는다 | `회원도메인_설계패턴_47.pdf` |
| `dlv_pattern/` | `gen.py` 배송 도메인 설계 패턴 검토본 (5개 축, 세부 81개). 축 데이터·세부 목록이 스크립트 안에 있고, 세부마다 결정 기록(`dlv/col_review.py`)의 선택지 표·추천·결정을 `axes/dlv.py`와 같은 연결로 싣는다 (결정 표가 없는 세부는 `axes/dlv.py`의 수동 연결·정책명세 근거). 이유 칸에 섞인 답변 뒤 대화는 잘라 낸다. 세부 개수를 assert로 검사한다 | `배송도메인_설계패턴_81.pdf` |
| `inv_pattern/` | `gen.py` 재고 도메인 설계 패턴 검토본 (축 8개, 세부 69개 = 검토 대화 66개 + 결정 단계에서 더한 8-9·8-8 후속·8-9 후속). 축마다 검토 단계 패턴 비교(기호는 ①②③을 A/B/C로 바꿈)와 세부마다 `inv/decision.py`의 설명·예시·선택지 표·추천·결정을 싣고, 따로 묻지 않은 15개는 `SETTLED`에서 읽는다. 세부 개수를 assert로 검사한다 | `재고도메인_설계패턴_69.pdf` |
| `axes/` | `gen.py <pay\|ord\|prd\|mbr\|inv\|dlv> <출력.html>` 결정을 마친 6개 도메인의 설계 패턴을 배송 문서 형식(큰 틀 축, 패턴 비교, 고른 안, 세부 표, 외부 정리본에서 바로잡은 점)으로 다시 묶은 문서. 축 구성은 사용자가 받은 외부 정리본(`*_N개축.pdf`)을 따른다. 고른 안은 `src.py`가 결제 `pay_decision/orig/`, 주문 `ord_decision/d1~d3.py`, 상품 `prd_decision/data1~3.py`에서 읽고, 회원은 `mbr.py`의 `DEC`에 직접 적었다. 도메인 모듈(`pay.py` 등)에 축·세부 배치·바뀐 내용(`CHG`)이 있고, 결정 번호가 빠지거나 겹치면 assert 오류 | `docs/pdf/설계패턴/{결제\|주문\|상품\|회원}도메인_설계패턴_축별_{76\|80\|53\|47}.pdf` 재고(`inv.py`)는 패턴 비교를 `inv_pattern/gen.py`에서, 고른 안을 `inv/decision.py`의 축 결정 54개와 `SETTLED` 15개(다른 결정으로 정해짐)에서, 붉은 글씨를 `CHANGED`에서 읽는다. `gen.py --compact inv <출력.html>`은 축 요약판(`재고도메인_설계패턴_8개축.pdf`)을 다른 도메인 외부 정리본과 같은 모양(Noto Sans KR, 붉은 막대 제목, 구성·현재 상자, 고른 방식 "← 현재", 방식 기호 A~D, 합니다체)으로 만든다. 내용은 `inv.py`의 `COMPACT`다. 도메인별 가장 무거운 축 표(`HEAVY`)를 고치면 5개 축별 PDF를 모두 다시 만든다. 배송(`dlv.py`, 2026-11-29)은 외부 정리본 대신 패턴 검토본(`dlv_pattern/gen.py`)의 5개 축을 쓰고, 세부 81개를 결정 번호(`dlv/col_review.py`의 대상 칸) → 정책명세 조문 근거 → `_MANUAL` 순서로 결정에 잇는다. |
| `overview/` | `gen.py` 전체 도메인 설계 패턴 개요 (진행 현황, 공통 결정, 도메인을 가로지르는 틀, 도메인별 고른 패턴, 남은 도메인의 넘어온 결정, 2026-11-20 개요와 달라진 점). 숫자는 CLAUDE.md와 맞춘다<br>`counts.py <출력.html>` 6개 도메인 테이블 수·컬럼 수 요약표 (각 `data.py`와 차수 목록에서 셈, 컬럼·테이블·차수가 바뀌면 다시 돌림) | `docs/pdf/설계패턴/전체도메인_설계패턴_개요.pdf`, `docs/pdf/종합점검/테이블_컬럼_수.pdf` |
| `screen/` | `screen/*.html` 화면 와이어프레임 (HTML 원본을 직접 고침, 2026-12-16 목록 정리). 관리자 22개: `admin_account.html`, `admin_cart.html`, `admin_delivery.html`, `admin_display.html`, `admin_inquiry.html`, `admin_inventory.html`, `admin_inventory_inbound.html`, `admin_member.html`, `admin_operations.html`, `admin_order.html`, `admin_payment.html`, `admin_price.html`, `admin_product.html`, `admin_product_master.html`, `admin_promotion.html`, `admin_review.html`, `admin_settlement.html`, `admin_shipment_work.html`, `admin_sourcing.html`, `admin_stat.html`, `admin_system.html`, `admin_warehouse.html`. 회원 17개: `cart.html`, `order.html`, `payment.html`, `order_detail.html`, `member_order_list.html`, `member_delivery.html`, `member_account.html`, `member_login.html`, `member_main.html`, `member_product_list.html`, `member_product.html`, `member_coupon.html`, `member_display.html`, `member_review.html`, `member_inquiry.html`, `member_shipping_returns.html`, `member_privacy_terms.html`. 프론트엔드 태그 트리 `screen/frontend/customer_NN_*.html` (쪽 순서 번호, 구현 IM-340 C). 차수 표지는 `b2`·`b3`·`b4` (2·3·4차, 2026-12-16) | `docs/pdf/화면/관리자/`: `관리자_계정_화면.pdf`, `관리자_장바구니_화면.pdf`, `관리자_배송_화면.pdf`, `관리자_전시_화면.pdf`, `관리자_고객센터_화면.pdf`, `관리자_재고_화면.pdf`, `관리자_재고_입고_화면.pdf`, `관리자_회원_화면.pdf`, `관리자_운영_화면.pdf`, `관리자_주문_화면.pdf`, `관리자_결제_화면.pdf`, `관리자_가격_화면.pdf`, `관리자_상품_화면.pdf`, `관리자_상품마스터_화면.pdf`, `관리자_프로모션_화면.pdf`, `관리자_리뷰_화면.pdf`, `관리자_정산_화면.pdf`, `관리자_출고작업_화면.pdf`, `관리자_생산소싱_화면.pdf`, `관리자_통계_화면.pdf`, `관리자_시스템_화면.pdf`, `관리자_창고_화면.pdf`<br>`docs/pdf/화면/회원/`: `장바구니_화면.pdf`, `주문서_화면.pdf`, `결제_화면.pdf`, `주문상세_화면.pdf`, `주문목록_화면.pdf`, `배송조회_화면.pdf`, `회원계정_화면.pdf`, `로그인_가입_화면.pdf`, `메인_화면.pdf`, `상품목록_화면.pdf`, `상품상세_화면.pdf`, `쿠폰_화면.pdf`, `전시_화면.pdf`, `리뷰_화면.pdf`, `고객센터_화면.pdf`, `배송반품안내_화면.pdf`, `개인정보처리방침_화면.pdf`<br>`docs/pdf/화면/프론트엔드/`: `고객_NN_<쪽 이름>_태그트리.pdf` |
| `glossary/` | `gen.py <db\|biz> <출력.html>` 용어집 (항목 데이터가 스크립트 안의 `DB`·`BIZ`에 있음, A4 가로). PDF는 `swift tools/pdfgen/util/wkpdf.swift <html> <pdf> landscape 12 12` (2026-12-04 도구-2 A, 한글 검색) | `docs/pdf/용어집/DB용어집.pdf`, `업무용어집.pdf` |
| `testdata/` | `gen.py <폴더>` 테스트 데이터 엑셀. `load.py`가 네 도메인 `data.py`(회원은 `cols/order.py` 순서)에서 컬럼을 읽고, 시나리오 값은 `rows.py` | `docs/테스트데이터/테스트데이터_{회원\|상품\|주문\|결제}.xlsx` |
| `handoff/` | 여러 도메인에 걸친 넘김 정리 질문의 대화 원문(`orig_2026-12-07.md`·`orig_2026-12-07b.md`·`orig_2026-12-07c.md`·`orig_2026-12-10.md`·`orig_2026-12-10b.md`·`orig_2026-12-10c.md`·`orig_2026-12-10d.md`·`orig_2026-12-12.md`·`orig_2026-12-12b.md`·`orig_2026-12-12c.md`), 원문 파서 `q.py`(2026-12-07 통합 뒤 넘김 정리)와 `q1210.py`(2026-12-10 운영 기반 넘김 받기, 배치·관리자·알림 결정 기록이 읽음, `make`로 넘김 받기 2-1 주문·결제와 2-2 회원·상품, 2-3 리뷰·고객센터 결정 기록도 읽음, 시스템·공통코드는 각 `orig/` 폴더의 md로 나눔) | (각 도메인 결정 기록에 들어감) |
| `util/` | `pdf2txt.swift` PDF 텍스트 추출 (검증용)<br>`split_decisions.py <adm|bat|ntf|common|wms|clm|prm|dsp|rvw> <폴더>` 관리자·배치·알림·공통코드·창고·클레임·프로모션 결정을 결정 하나당 HTML로(파일 이름은 도메인 접두어 그대로, PDF는 묶음 폴더 `운영기반결정/`·`마케팅전시결정/`·`고객지원결정/`·`공급정산결정/`에 둔다, 2026-12-06 DG-6 B)(각 `col_review.py`의 `C`·`CHANGED`를 읽음, Chrome PDF → `docs/pdf/결정/<관리자|배치|알림|공통코드|창고>결정/`, 2026-12-06, 시스템은 `sys/split.py`)<br>`pg.swift` 쪽수 확인·쪽 PNG<br>`mysql.py` MySQL 변환 규칙(타입 `to_mysql_type`, `utf8mb4_bin` 판정 `binary_collation`, 64자 이름 줄임 `short_name`·`ABBR`, 한글 컬럼 판정 `korean_text`, DB 전환 MY-1~MY-14, MySQL 검사 `check_tables`·`check_all`: 렌더러 5개가 정의서를 만들 때 경고를 찍고, `python3 tools/pdfgen/util/mysql.py`는 6개 도메인을 한 번에 검사, 2026-12-04 도구-1 A)<br>`wkpdf.swift` WebKit PDF 출력 (파일 크기가 4초 멈추면 끝냄, 2026-12-04 도구-3 A)<br>`to_mysql.py` 한 번 쓴 변환기(2026-12-03, 단일 출처의 Oracle 타입·기본값·긴 이름을 바꿈. 다시 돌리지 않는다) | |
| `dbms/` | `build.py <폴더>` DB 전환 결정 HTML (원문 `decision.txt`, 형식은 `scope/`와 같음) | `docs/pdf/결정/DB전환결정/DB전환결정_<번호>_제목.pdf` (번호 두 자리, `MY-01`) |
| `impl/` | `build.py <폴더>` 구현 결정 HTML (원문 `decision.txt`, 형식은 `dbms/`와 같음, 2026-12-05 IM-9 A) | `docs/pdf/결정/구현결정/구현결정_<번호>_제목.pdf` (번호 두 자리, `IM-01`) |
| `dgrp/` | `build.py <폴더>` 도메인 통합 결정 HTML (2026-12-06 DG-1~DG-8, 원문 `decision.txt`, DG-1 재확인 원문 `reconfirm.txt`, 형식은 `impl/`와 같음, 대화 안의 다른 표는 "열 이름 값;" 문장으로) | `docs/pdf/결정/도메인통합결정/도메인통합결정_DG-NN_제목.pdf` (Chrome) |
| `naming/` | `build.py <출력.html>` → `swift tools/pdfgen/naming/wkpdf20.swift <html> <pdf> landscape 12 12`(689쪽이라 공용 wkpdf.swift는 잘림, 20초 판) 공통 명명 정책 결정 기록 (2026-12-20~21 NS-1~NS-115, 재고 1차 NS-73~NS-78의 지시·보고·답 원문은 `orig/56~60`, 공급·정산 1차 NS-79~NS-81은 `orig/61~63`, 배송 1차 NS-82~NS-87은 `orig/64~68`, 운영 기반 1차 NS-88~NS-91은 `orig/69~71`, 전 도메인 공통 컬럼 13종 NS-92~NS-95는 `orig/72~74`, 1차 공통코드 NS-96~NS-103은 `orig/75~77`, 1차 정책 키 NS-104~NS-109는 `orig/78~80`, 통합 검증·최종 확정 NS-110~NS-113은 `orig/81~87`, 실제 반영 준비(집계 정정·신규 테이블 연계 적용 승인, 새 결정 번호 아님)는 `orig/88`(상품 논리명 확정 `LOGICAL` NS-110, 캐시 논리명 NS-111과 `_C111`, NS-102 정정 `_R112`). `changes.py <출력 폴더>`는 통합 변경 목록 `docs/db/naming/approved_changes.json`·`approved_changes.tsv`·`pending_changes.tsv`·`README.md`를 결정 기록과 통합 기준 커밋 `278b6957`의 V1~V12·V18 이후(`git show`, 작업 폴더는 읽지 않음, 기존 86개 범위는 이전 기준 `249641e9`의 테이블·코드 ID로 판정)로 만든다(NS-113, 기존 86개 `approved`·신규 연계 `linked`·제외 `pending`·스키마 밖 보완 `supplements`, 2026-12-21 v2부터 이전 판 `docs/db/naming/archive/`의 SHA-256을 확인하고 차이 목록 `approved_changes_diff_v1_v2.tsv`와 행마다 `기록 유형`을 만든다(2차 정정 `orig/89`, NS-114·NS-115), 정렬 사전 `util/mysql.py`도 기준 커밋 판을 읽는다, 손으로 고치지 않음, 결정 기록을 고치면 다시 돌림. 제약·인덱스 이름은 승인 약어와 `util/mysql.py` 사전으로 만들고 이 파일은 고치지 않는다. 검증 실패는 assert로 멈춘다), 질문·답 원문 `orig/*.md`, 고른 안·확정 내용 `D`, 도메인별 이름 확정 `WORDS`·`NAMES`·`KEYS`, 이름을 바꿀 때 확인할 곳 `TEXTUSE`, 1차 86개 최종 현황은 `NAMES`·`KEYS`에서 만든 7장, 도메인별 컬럼명 확정 `COLS`·`LOGICAL` 8장, 함께 정한 설계 결정(반영 대기) `DESIGN` 9장, 기존 결정과의 관계 `REL`). PDF는 `swift tools/pdfgen/util/wkpdf.swift <html> <pdf> landscape 12 12`(689쪽이라 공유 판이 잘릴 수 있어 2026-12-21에는 20초 판정 사본으로 출력하고 마지막 쪽을 확인했다) | `docs/pdf/결정/명명규칙결정/명명규칙_결정기록.pdf` |

- 실행 순서가 중요하다. `cmm.py`가 만든 `code_ids.json`을 `cols/render.py`가 읽는다.
- 코드 값을 추가하면 가상 CODE_ID가 밀릴 수 있다. 생성 후 `code_ids.json`을 이전 것과 비교한다.

## 단일 출처와 생성기 규칙

### 회원 (`cols/`)
- `cmm/cmm.py`가 공통코드 PDF와 `code_ids.json`(가상 CODE_ID)을 만들고, `cols/render.py`가 그것을 읽는다.
- `col_decision/col_decision.py`를 결정 기록 PDF와 법률검토 L10~L12 생성 스크립트(`docs/pdf/법률검토/_src/`)가 함께 읽는다.
- `cols/data.py` 컬럼 설명 끝의 `[확정 YYYY-MM-DD]`는 정의서에서 ☑ 확정 표시로 렌더링된다 (문구는 출력되지 않음). 그룹을 통째로 확정할 때는 설명에 표시를 달지 않고 `cols/order.py`의 `CONFIRMED_GROUPS`에 (테이블, 그룹명)을 넣는다 (2026-11-23 사용자 지시).
- 코드 값 행은 컬럼 이름으로 연결된다(CODE_MAP). 같은 `_CD` 컬럼을 가진 모든 테이블에 값 행이 나온다.
- 값을 `SYS_CODE`에만 둔 컬럼(`cols/data.py`의 `CODES`에 없고 `cmm/cmm.py` 그룹의 쓰는 컬럼 칸에 `` `MBR_테이블.컬럼` ``으로 적힌 것)은 `cmm.py`가 함께 쓰는 `code_values.json`에서 값을 읽어 값 행을 그린다. 큰 표준 목록(`CMM_BIG`: 은행, 카드사, 시도, 시군구)은 참조 행 한 줄이다 (2026-11-30, 지시 규칙 4). 값마다 차수가 다르면 `cols/order.py`의 `PHASE_VAL`에 적는다.
- `cols/related.py`의 코드 값별 관련 정보는 `{TABLE.COLUMN}` 자리표시자로 쓴다. 없는 컬럼이면 생성 때 오류가 난다.
- 컬럼이 아닌 안내 줄(참고 행)은 `cols/order.py`의 `REF_BEFORE`에 넣으면 지정한 컬럼 바로 앞에 나온다. 번호와 컬럼 수에는 들어가지 않는다. 지금은 쓰는 곳이 없다.
- 테이블 그룹·컬럼 그룹 순서(규칙 8)는 `cols/order.py`에서 정한다. 테이블 수는 `len(T)`로 계산되므로 숫자를 직접 쓰지 않는다.
- 코드 값을 중간에 추가하면 뒤 값의 CODE_ID가 밀린다. 새 값은 `cmm.py`의 `LATE` 목록(뒤에 붙일 그룹은 `LATE_GROUPS*`, 마지막은 `LATE_LAST`)에 넣어 기존 ID를 지킨다.
- 결정 하나를 바꾸면: `data.py`·`col_decision.py`(필요하면 `policy/content.py`, `chg.py`, `cmm.py`)를 고치고 → `build.sh --install` → 변경 안내 쪽 다시 붙이기(아래 "회원결정 변경 안내 쪽") → `erd.py` → (법률 결정과 같은 C-n이면) 법률검토 빌드.

### 상품·주문·결제·배송 (`prd/`, `ord/`, `pay/`, `dlv/`)
- `data.py` 하나가 단일 출처다: 테이블·컬럼(그룹 순서 = 정의서 순서)·코드 값, `TABLE_GROUPS`, `CONFIRM`(확인 필요 사항), 확정 표시 `CONFIRMED_GROUPS`(테이블, 그룹)·`CONFIRMED_TABLES`. `order.py`는 없다.
  - `CONFIRMED_TABLES`는 컬럼·코드 값·인덱스·제약·테이블 이름 행까지 ☑, `CONFIRMED_GROUPS`는 그 그룹의 컬럼과 코드 값 행만 ☑.
- `col_review.py` 튜플은 (번호, 제목, 대상, 경위, 선택지[(기호, 방식, 장점, 단점)], 추천, 이유, 선택, 답변, 반영, 바뀐 결정)이다 (배송은 마지막 항목 없음). 새 결정은 목록 끝에 붙인다 (주문은 `CSS =` 앞).
- 상품만: `data.py`에 `POLICY_GROUPS`(정책값 코드), `GROUP_NAME`(회원 코드 그룹 이름 충돌 회피)이 더 있다. `prd/cmm.py`는 회원 코드 그룹 이름과 겹치면 오류를 낸다 (예: 회원 `WITHDRAWAL_REASON` 때문에 `PRICE_WITHDRAWAL_REASON_CD`). 상품 공통코드는 회원 빌드의 `code_ids.json`을 인자로 받으므로 회원 빌드를 먼저 한다.
- 결제·배송:
  - `render.py`·`col_review.py`는 `ord/style.css`를 함께 쓴다. 배송 `render.py`는 `pay/render.py`에서 가져온다.
  - 원장·로그·대사 테이블의 주문·결제 ID(배송은 주문·클레임 ID)는 `ref()`(FK 없이 인덱스만)로 둔다. 처음 이유는 Oracle 파티션 제거(ORA-02266)였고, MySQL 전환 뒤 결제는 지우는 시점이 서로 달라서다(PYC-154 A). ERD는 이 값 참조를 그리지 않는다.
  - Oracle 가상 컬럼은 다른 가상 컬럼을 참조할 수 없다 (결제 취소 상태는 원래 금액 컬럼으로 계산). MySQL 생성 컬럼은 참조할 수 있지만 식은 그대로 둔다 (DB 전환 MY-10 A).
  - 값 행 접기: 이름이 다른 컬럼이 값 목록을 재사용하면 `REUSE`·`REUSE_NO_ROWS`(PYC-51 A), 같은 이름 코드 컬럼이 다른 테이블에 다시 나오면 `SAME_NAME_FOLD`(PYC-86 A, `render.py`가 정의서 순서로 처음 나온 곳을 `FIRST`에 기억). 둘 다 값 행 대신 노란 참조 행(`n-n-↺`)을 둔다. 배송은 다른 도메인 그룹을 재사용하는 컬럼(`REUSE`)에도 적용한다.
  - 외부에서 오는 컬럼은 번호를 굵게 표시한다: 결제 `PG_SOURCED`, 배송 `EXTERNAL_SOURCED`. 배송 공통코드 정책값은 `POLICY`.
- 결정 PDF 생성기(`prd_decision/`, `ord_decision/`, `pay_decision/`)는 컬럼 생성기와 독립이다.
  - 주문·결제는 결정 당시 대화 원문(`orig/*.md`)을 `ord_decision/md.py`로 바꾼다 (`style.css` 공유).
  - 나중에 바뀐 결정은 `ord_decision/gen.py`·`pay_decision/gen.py`의 `CHANGES`에 변경 안내를 적는다 (결정 PDF 맨 위에 나옴).
- 배송은 결정을 대화로 했으므로 `dlv/col_review.py` 하나에 질문 원문을 담고, `split.py`가 결정 하나당 PDF로(DC는 두 자리 번호), `col_record.py`가 DC-n만 모은 컬럼 검토 결정 기록을 만든다. 42개 전체 묶음은 두지 않는다 (2026-11-27 사용자 A 선택).
- 배송 패턴 검토본 `dlv_pattern/gen.py`는 세부 개수를 `assert n == 81`로 검사하므로 항목을 더하면 숫자도 고친다.
- 축별 설계 패턴(`axes/`)은 결정이 바뀌면 도메인 모듈의 `SHORT`·`CHG`를 고친다. 외부 정리본(`*_N개축.pdf`)은 사용자 파일이라 덮어쓰지 않는다. 예외는 `--compact`로 만드는 재고·회원 8개축 요약판이다(회원은 2026-11-30 사용자 지시로 바꿈, `axes/mbr.py`의 `COMPACT`).

### 재고 (`inv/`)
- `inv/decision.py` 튜플은 11개 항목이다: (번호, 제목, 대상(축), 무엇을 정하나, 설명·예시, 선택지, 추천, 이유, 선택, 답변, 반영). 배송과 달리 "무엇을 정하나"와 "설명·예시"가 따로 있고, 본문은 간단한 마크다운(문단, `- ` 목록, `1. ` 목록, `**굵게**`)으로 렌더링한다. 문자열은 Python 3.9 긴 줄 오류를 피하려고 120자 조각으로 나눠 적었으니 손으로 더할 때도 나눈다. 새 결정은 `C` 끝에 붙인다.
- 재고 ERD(`inv/erd_inv.py`, drawio 7쪽): 확보 해제·전환 이력은 확보 아래, 스냅샷·월 마감은 한 줄 아래(Y0 기준 760)에 있고, 입고 예정 → 현재고 선은 y=1080으로 돌아간다. 사은품·운영자재 6개와 WMS 품목 마스터 2개는 오른쪽 끝(x 2200, 2700)에 있다. 보류 건은 현재고 왼쪽 위, 안전 재고 변경 이력은 왼쪽 아래(x 100)이고 현재고의 entryX=0.2로 들어간다(가운데 세로 점선과 겹치지 않게). 재고 대사 실행은 원장 위(x 1000, 위 안내문과 겹치지 않게 Y0 + 20)이고, 재고 예외의 처음·마지막 실행 FK 두 개를 컬럼 키 `ROUTE`로 따로 그린다. 같은 쌍의 FK 두 개(확보 해제·전환 이력 → 입고 예정)는 컬럼 키 `ROUTE`로 따로 그린다.
- 재고 결정 날짜는 `inv/decision.py`의 `day()`가 번호로 정한다 (IC-130부터 2026-11-29, IC-30부터 2026-11-28, 나머지 2026-11-27). 다른 날 결정을 더하면 `day()`를 고친다.
- 차수 칸: `data.py`의 `PHASE`(테이블, 없으면 2차), `PHASE_COL`(1차 테이블 안의 2차 컬럼), `PHASE_ORDER`(1차 검토 순서), `PHASE_Q`(다시 물을 것의 차수). 인덱스·제약 행은 2차 컬럼만 가리키면 2차, 1차 컬럼과 섞인 CHECK는 `1차*`(2차 컬럼을 더할 때 다시 만듦)로 `render.py`가 정한다.
- `add_decision.py <결정.txt> [<변경안내.txt>]`가 결정 원문을 `decision.py`의 `C` 끝에 더하고 `CHANGED`를 고친다. 입력 형식은 스크립트 머리 주석에 있다.

### 차수 결정 (`scope/`)
- `build.py <폴더>`가 `decision.txt`(1차 범위 질문 원문, `add_decision.py`와 같은 형식)를 결정 하나당 HTML로 만든다 → Chrome PDF → `docs/pdf/결정/차수결정/`. 모양은 재고 결정 PDF와 같다.

### 정책명세 (`policy/`)
- 상품·주문·결제·배송·재고는 `policy/render_domain.py <모듈> <출력.html>`이 렌더링한다. 모듈은 조문(`P`), 다른 도메인 넘김 사항(`HANDOFF`), 미결 목록(`OPEN`)을 담는다. 조문 본문에 조 번호를 직접 쓰지 않는다 (조를 더하면 번호가 밀림).

### 화면 (`screen/`)
- `screen/*.html`을 직접 고쳐 그대로 PDF로 출력한다 (A4 가로). 쪽마다 왼쪽에 와이어프레임(동그라미 번호), 오른쪽에 "화면 요소별 저장·조회 위치" 표(No, 화면 요소, 컬럼, 근거 결정)와 짧은 주석을 둔다. 스타일은 `admin_order.html`을 복사해 쓴다 (2026-11-26 사용자 지시).

## 상품·주문·결제·배송 도메인

HTML을 만든 뒤 Chrome headless로 PDF를 출력해 `docs/pdf/`의 해당 위치에 복사한다.

```bash
OUT=/tmp/pdfout
# 상품
python3 tools/pdfgen/prd/cmm.py $OUT/prd/cmm.html <회원 빌드 출력폴더>/code_ids.json
python3 tools/pdfgen/prd/render.py $OUT/prd; python3 tools/pdfgen/prd/col_review.py $OUT/prd/review.html
python3 tools/pdfgen/prd_decision/gen.py $OUT/prd_dec
# 주문
python3 tools/pdfgen/ord/cmm.py $OUT/ord <회원 빌드 출력폴더>/code_ids.json $OUT/prd/code_ids_prd.json $OUT/dlv/code_ids_dlv.json  # 주문 CODE_ID (배송 cmm.py 뒤)
python3 tools/pdfgen/ord/render.py $OUT/ord; python3 tools/pdfgen/ord/col_review.py $OUT/ord/review.html
python3 tools/pdfgen/policy/render_domain.py ord_content $OUT/ord_policy.html
python3 tools/pdfgen/ord_decision/gen.py $OUT/ord_dec      # dec/*.html, patterns.html
# 결제 (pay/cmm.py가 정의서 폴더에 cmm.html과 code_ids_pay.json을 먼저 만든다. 회원·상품·배송·주문 cmm.py 뒤에 돌린다)
python3 tools/pdfgen/pay/cmm.py $OUT/pay <회원 빌드 출력폴더>/code_ids.json $OUT/prd/code_ids_prd.json $OUT/dlv/code_ids_dlv.json $OUT/ord/code_ids_ord.json
python3 tools/pdfgen/pay/render.py $OUT/pay; python3 tools/pdfgen/pay/col_review.py $OUT/pay/review.html
python3 tools/pdfgen/policy/render_domain.py pay_content $OUT/pay_policy.html
python3 tools/pdfgen/pay_decision/gen.py $OUT/pay_dec      # dec/*.html, patterns.html, names.txt
# 배송 (dlv/cmm.py가 정의서 폴더에 code_ids_dlv.json을 먼저 만든다. 회원 cmm/cmm.py → 상품 prd/cmm.py 뒤에 돌린다)
python3 tools/pdfgen/dlv/cmm.py $OUT/dlv/cmm.html <회원 빌드 출력폴더>/code_ids.json $OUT/prd/code_ids_prd.json [$OUT/ord/code_ids_ord.json]  # 주문 json을 주면 주문 그룹 재사용 값 번호를 채움
python3 tools/pdfgen/dlv/render.py $OUT/dlv; python3 tools/pdfgen/dlv/split.py $OUT/dlv_dec      # 결정별 HTML, names.txt
python3 tools/pdfgen/dlv/col_record.py $OUT/dlv/review.html   # DC-n 컬럼 검토 결정 기록
python3 tools/pdfgen/policy/render_domain.py dlv_content $OUT/dlv_policy.html
# 재고
python3 tools/pdfgen/inv/render.py $OUT/inv      # names.html, columns.html (폴더를 먼저 만든다)
python3 tools/pdfgen/inv/render.py $OUT/inv1 --phase1   # 1차 테이블만 → 재고_테이블이름_검토_1차.pdf, 재고_컬럼정의서_검토용_1차.pdf
python3 tools/pdfgen/inv/build.py $OUT/inv_build IC-283 IC-290   # 위 재고 문서 전부 + PDF 출력·복사 (인자는 다시 출력할 결정 번호)
python3 tools/pdfgen/inv/split.py $OUT/inv_dec      # 결정별 HTML, names.txt → docs/pdf/결정/재고결정/
python3 tools/pdfgen/inv/col_record.py $OUT/inv/review.html   # IC-n 컬럼 검토 결정 기록
python3 tools/pdfgen/policy/render_domain.py inv_content $OUT/inv_policy.html
# 화면: tools/pdfgen/screen/*.html을 그대로 PDF로 출력 (A4 가로)
```

- PDF 복사 위치 (names → `*_테이블이름_검토`, columns → `*_컬럼정의서_검토용`, review → `*_컬럼검토_결정`):
  - 상품: `docs/pdf/테이블_컬럼/02_상품/`, 공통코드(cmm) → `docs/pdf/테이블_컬럼/11_공통/공통코드_CMM_CODE_상품도메인.pdf`, 결정·설계 패턴 → `docs/pdf/결정/상품결정/`, `docs/pdf/설계패턴/설계패턴/상품도메인_설계패턴_53.pdf`.
  - 주문: `docs/pdf/테이블_컬럼/03_주문/`, 정책명세 → `docs/pdf/정책명세/주문도메인_정책명세.pdf`, 결정 → `docs/pdf/결정/주문결정/`, 설계 패턴 → `docs/pdf/설계패턴/설계패턴/주문도메인_설계패턴_80.pdf`.
  - 결제: `docs/pdf/테이블_컬럼/04_결제/`, 공통코드(cmm, Chrome) → `docs/pdf/테이블_컬럼/11_공통/공통코드_CMM_CODE_결제도메인.pdf`, 정책명세 → `docs/pdf/정책명세/결제도메인_정책명세.pdf`, 결정 → `docs/pdf/결정/결제결정/`, 설계 패턴 → `docs/pdf/설계패턴/설계패턴/결제도메인_설계패턴_76.pdf`.
  - 재고: `docs/pdf/테이블_컬럼/05_재고/` (names, columns, review → `재고_컬럼검토_결정`), 결정 → `docs/pdf/결정/재고결정/` (결정 하나당 PDF), 정책명세 → `docs/pdf/정책명세/재고도메인_정책명세.pdf`, 설계 패턴 → `docs/pdf/설계패턴/설계패턴/재고도메인_설계패턴_69.pdf`.
  - 회원 설계 패턴: `python3 tools/pdfgen/mbr_pattern/gen.py <출력.html>` → `docs/pdf/설계패턴/설계패턴/회원도메인_설계패턴_47.pdf`.
  - 배송: `docs/pdf/테이블_컬럼/06_배송/` (names, columns, review → `배송_컬럼검토_결정`), 공통코드(cmm, Chrome) → `docs/pdf/테이블_컬럼/11_공통/공통코드_CMM_CODE_배송도메인.pdf`, 결정 → `docs/pdf/결정/배송결정/` (결정 하나당 PDF), 정책명세 → `docs/pdf/정책명세/배송도메인_정책명세.pdf`, 설계 패턴 → `docs/pdf/설계패턴/설계패턴/배송도메인_설계패턴_81.pdf` (`python3 tools/pdfgen/dlv_pattern/gen.py <출력.html>` 뒤 Chrome으로 PDF).
- 결정 기록 범위 표기: 상품 "PC-1~PC-n"은 `prd/col_review.py`, `prd/render.py`, `prd/cmm.py`, 주문 "OC-16~OC-n"은 `ord/col_review.py`, `ord/render.py`, `policy/ord_content.py` 세 곳에 있어 함께 바꾼다. 결제 "PYC-1~PYC-n"은 `pay/render.py`가, 배송 "DC-1~DC-n"은 `dlv/render.py`가 `col_review.py`의 `C`에서 계산한다.
- Python 3.9는 한글이 든 약 1000바이트 넘는 소스 줄에서 "Non-UTF-8 code" 오류를 낸다. 긴 문자열은 나눠 쓴다 (`awk '{if (length($0)>950) print NR}'`로 확인).

## 회원결정 변경 안내 쪽

`docs/pdf/결정/회원결정/`의 3·4·6·7·8·9·10·12·13·15·17·18·20·21·22·23·24·25·26·27·28·30·31·32·35·37·39·41·42·43·44·46·47번에는 변경 안내 쪽이 이미 붙어 있다 (3·4·6·7·8·9·10·12·13·15·18·20·21·22·23·24·25·26·27·30·32·35·37·41·42·43·44·46은 컬럼 검토, 나머지는 법률 검토이고 17·28번에는 컬럼 검토 보완·변경 행도 있다. 4·6·7·9번은 2026-11-30 C-100~C-124로, 15·18·24·41·44·46번은 같은 날 C-168 C(회원 테이블 분리)로, 23·37·42번은 2026-12-02 C-188 B(회원 상세 분리)·C-210~C-219(위시리스트)로 새로 붙였고, 같은 날 7·8·9·17·21·28·30번에 C-188 B·C-193 B·C-198 A·C-205 A 행을 더했다. 2026-12-03 31번에 C-238 A(DB 직접 조회 기록 수단) 행을 더했다(31번은 법률 검토 쪽이라 머리 상자 범위가 없음). 컬럼 검토 쪽의 머리 상자 범위는 C-1~C-219). 다시 만들 때는 원본(커밋 `77b85b7`의 PDF)에 붙인다. 선행결정 3·5·6·14·15번(`chgS03.pdf` 컬럼 검토 C-70·C-76, `chgS05.pdf` C-25·C-39·C-49·C-70·C-72, `chgS06.pdf` C-193 B, `chgS14.pdf` C-85, 주문 OC-83 A, `chgS15.pdf` C-168 C)의 원본은 커밋 `2cb6480`의 `docs/pdf/선행결정/`의 해당 PDF다. 원본 커밋 당시 경로는 `docs/pdf/회원결정/`, `docs/pdf/선행결정/`이고, 2026-11-25에 `docs/pdf/결정/` 아래로 옮겼다.

`build.sh --install`은 변경 안내 쪽을 붙이지 않는다. 회원 빌드 뒤 매번 아래를 실행한다 (`$OUT`은 빌드 출력 폴더, `chg*.pdf`가 있어야 함):

```bash
M=tools/pdfgen/decision_change/merge.swift
for n in 03 04 06 07 08 09 10 12 13 15 17 18 20 21 22 23 24 25 26 27 28 30 31 32 35 37 39 41 42 43 44 46 47; do
  f=$(git -c core.quotepath=off ls-tree --name-only 77b85b7 "docs/pdf/회원결정/" | grep "회원결정_${n}_")
  git show 77b85b7:"$f" > $OUT/orig.pdf
  swift $M $OUT/chg$n.pdf $OUT/orig.pdf $OUT/new.pdf >/dev/null && cp $OUT/new.pdf "docs/pdf/결정/${f#docs/pdf/}" || echo FAIL $n
done
for n in 03_네이밍규칙 05_개인정보암호화해시 06_범용테이블채택 14_비회원주문 15_적립금쿠폰원장구조; do
  f="docs/pdf/선행결정/선행결정_$n.pdf"; git show 2cb6480:"$f" > $OUT/orig.pdf
  swift $M $OUT/chgS${n:0:2}.pdf $OUT/orig.pdf $OUT/new.pdf >/dev/null && cp $OUT/new.pdf "docs/pdf/결정/${f#docs/pdf/}" || echo FAIL $n
done
```

- 선행결정 3번의 공통 명명 정책 안내(`chg.py`의 `SR` → `chgR03`, 2026-12-24)는 그전 안내까지 붙은 PDF 맨 앞에 한 번만 붙인다.
- 선행결정 4·9·12·17번과 회원결정 14·16·29·36번의 안내(`chg.py`의 `SV` → `chgV##`·`chgW##`, 2026-12-24)는 원본 PDF 앞에 한 번만 붙인다.
- 설계 패턴 PDF 끝의 "이름이 바뀐 것" 표는 HTML을 만든 뒤 `python3 tools/pdfgen/util/naming_note.py <입력.html> <출력.html> <도메인> ...`으로 붙인다(도메인은 `docs/db/naming/approved_changes.json`의 "소속 도메인", 본문에 나오는 옛 이름만 실음, 2026-12-24). 검토본 본문의 옛 이름은 당시 기록이라 두고 첫 쪽에 안내를 단다. 축별 정리본·축 요약은 `axes/gen.py`가 지금 이름으로 쓰므로 `--current`를 준다.
- 변경 안내 쪽을 새 결정 번호에 추가하면 `chg.py`, `build.sh`, 이 문서, 이 반복문의 번호 목록을 함께 고친다.

## 검증

생성한 PDF의 텍스트를 이전 PDF와 비교한다.

```bash
swift tools/pdfgen/util/pdf2txt.swift 새.pdf 새.txt
swift tools/pdfgen/util/pdf2txt.swift 이전.pdf 이전.txt
```

## 저장소에 없는 생성 스크립트

회원결정 30·31번은 결정 당시 장단점 없이 제시해서 장단점을 보충 설명으로 추가했다. 선행결정, 회원결정 1~47번 본문, 회원 설계패턴, 후보테이블의 생성 스크립트는 없다 (상품·주문·결제 설계패턴은 `prd_decision/`, `ord_decision/`, `pay_decision/`, 배송은 `dlv_pattern/`, 재고는 `inv_pattern/`에 있다). 지시규칙은 2026-11-22에 PDF 내용을 바탕으로 `rules/`에 새로 만들었다. 앞의 문서들은 세션 임시 폴더에서 만들었고, 그 폴더가 지워져서 최종본을 확인할 수 없다. 스크립트가 없는 문서를 고칠 때는 HTML을 세션 스크래치패드에 작성해 Chrome으로 PDF를 출력하고, 쪽수(`pg.swift`)와 쪽 이미지로 한글이 제대로 나오는지 본다.

## 법률검토 (로컬 전용, 커밋하지 않음)

`bash docs/pdf/법률검토/_src/build.sh <작업폴더>`가 도메인별 PDF 5개(`회원도메인_법률검토.pdf` L1~L12, `상품도메인_법률검토.pdf` L13~L18, `주문도메인_법률검토.pdf` 1~13절 + 세법·소비자분쟁해결기준 추가분, `결제도메인_법률검토.pdf`, `배송도메인_법률검토.pdf`)를 만든다. 원문 법령 48개는 `docs/pdf/법률/`에 있다 (역시 로컬 전용).

- 결제·배송은 따로 낸 검토 문서가 없어서 2026-11-27에 결정 원문의 "법에서 오는 조건"(결제는 여신전문금융업법 검토 기록 `pay_decision/orig/history_3.md` 포함)과 정의서·정책명세의 근거 조문을 모아 정리했다. 기록에 없는 판단은 더하지 않았다.
- 정책명세와 회원결정 17·28·31·39·47번 변경 안내 쪽이 이 경로를 참조한다.

- 회원 = L1~L9 원본 13쪽(`법률검토_L1-L9_원본.pdf`, 스크립트 없음) + L10 + L11 + L12. L10~L12 스크립트는 결정 내용을 `col_decision/col_decision.py`에서 읽는다.
- 상품 = L13~L18(`l13_gen.py`), 주문 = 원본 + 추가분(`ord_add_gen.py`), 결제 = `pay_gen.py`, 배송 = `dlv_gen.py` (렌더러 `law_doc.py`).
- 새 법률 검토는 해당 도메인 파일에 더한다 (회원이면 `build.sh`의 합치는 순서에 추가, 결제·배송이면 `pay_gen.py`·`dlv_gen.py`의 `S`에 추가).
- 회원 컬럼 검토 결정(L10~L12와 같은 C-n)이나 결제·배송의 법령 근거를 고치면 함께 다시 돌린다.

## ERD (mmd, drawio)

컬럼이 바뀌면 다시 만든다. `build.sh`에는 들어 있지 않다.

```bash
python3 tools/pdfgen/erd/erd.py
```

- mmd: 회원 컬럼 포함판 `회원_MBR_ERD.mmd`(업무 컬럼만, 공통 컬럼 생략)과 회원·상품·주문·결제·배송 관계 요약판(테이블과 관계만). 상품·주문·결제·배송 배치는 `prd/erd_prd.py`, `ord/erd_ord.py`, `pay/erd_pay.py`, `dlv/erd_dlv.py`의 `POS`에서 직접 정한다 (테이블을 추가하면 넣어야 함). 결제·배송은 결정으로 FK 없이 둔 값 참조(`ref()` 컬럼)를 그리지 않는다.
- 생성 날짜가 모든 파일에 찍혀, 한 도메인만 고쳐도 다른 도메인 파일의 날짜 줄이 바뀐다.
- drawio 1개 파일 (규칙 6: 전체 ERD 1개 파일, 도메인별 페이지): 페이지 "회원 (MBR) 관계 요약"(배치는 `summary_positions()`에서 직접 정함), "회원 (MBR)"(컬럼 포함, 그룹별 열 배치), "상품 (PRD) 관계 요약", "주문 (ORD) 관계 요약", "결제 (PAY) 관계 요약", "배송 (DLV) 관계 요약".
- 다른 도메인 FK 대상은 회색 점선 상자의 후보 이름으로만 그린다 (`EXT_NOTE`). 다른 도메인을 설계하면 페이지를 추가한다.
- 배송 `ROUTE`의 좌표는 `Y0`를 더한 절대 좌표로 적는다. FK가 아직 없는 다른 도메인 참조는 `REF`에 적는다. `POS`에 없는 테이블은 assert 오류다.
- 검증: mmd는 mermaid-cli로 렌더링해 문법을 확인한다 (전역 설치가 없어 스크래치패드에 `npm i @mermaid-js/mermaid-cli`로 설치하고 puppeteer 설정의 `executablePath`를 Chrome으로 지정). drawio는 데스크톱 앱 CLI로 PNG를 뽑아 본다 (페이지 번호는 1부터).
  ```bash
  "/Applications/draw.io.app/Contents/MacOS/draw.io" --export --format png --page-index 1 --scale 0.6 --output <출력.png> docs/drawio/전체_ERD.drawio
  ```

## 테스트 데이터

```bash
python3 tools/pdfgen/testdata/gen.py docs/테스트데이터
```

- 컬럼을 고치면 다시 돌린다. 정의서에 없는 컬럼이나 값 목록에 없는 코드를 넣으면 경고가 나온다.
- 적지 않은 NOT NULL 칸은 DDL 기본값으로 채우고, 기본값도 없으면 규칙으로 채워 회색 기울임으로 표시한다.
- openpyxl이 없어 xlsx를 zipfile로 직접 쓴다. 엑셀 잠금 파일(`~$*.xlsx`)은 커밋하지 않는다.
