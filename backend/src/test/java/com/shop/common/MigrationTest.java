package com.shop.common;

import com.shop.TestcontainersConfiguration;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/** db/migration V1~V15(V3 배치 IM-72 A, V4 시스템 인증번호·접속 기록 IM-116 A·IM-118 A, V13 기준 데이터 시드, IM-28 A)이 Flyway로 적용되고 서버 설정이 공통 결정과 같은지 (IM-4 A, IM-5 A, MY-4·MY-5·MY-14 A). */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class MigrationTest {

    @Autowired Flyway flyway;
    @Autowired JdbcTemplate jdbc;

    @Test
    @DisplayName("마이그레이션 26개가 모두 적용되고 시드 행이 들어간다")
    void appliesAllMigrations() {
        assertThat(flyway.info().applied()).hasSize(49);   // V45 AI 회의에서 시작하지 못한 사유 (AI-226 B).  V46 상품별 할인 한도 (STB-123).  V49 끝 상태 도달 일시 (STB-130).  V48 승인 기준 수정 금지 (STB-127).  V47 자동 구매 확정 예정일 (STB-126).  V44 창고 이동의 검수 대기와 부족 확보 (STB-109).  V43 유출 통지를 의심·확정·추가·유출 아님으로 (STB-99).  V42 상품 판매 집계에 못 받은 수량의 환불과 고객 반품 (STB-111).  V41 확인 중인 섬 지역 (대기-57 A).  V40 새 시도 코드 (STB-108).  V39 정리 작업이 잠긴 행을 기다리지 않고 건너뜀 (STB-44).  V38 정리 작업이 끝나지 않은 일을 남김 (STB-93).  V37 저장 용량 하루 기록 작업 (BT-81).  V36 빈 출고의 개인정보 정리 (STB-77).  V35 소셜 연결 폐기 재시도는 1시간마다.  V34 정리 작업 2개가 한 테이블이 실패해도 계속함 (STB-86).  V33 AI 기록 30일 뒤 회원 연결 끊기.  V32 배송 제한 지역 우편번호 (구현 IM-993).  V29~V31 AI 공통코드·시드·보관 정리.  V28 AI 공통 테이블 5개 (AI-94 A).  V27 클레임 공통코드 시드 (2026-12-20 차수-20, 클레임 CL-107 A).   // V26 1차 정리 작업 6개 (구현 IM-607 A·IM-608 A), V18~V25 공통코드 시드 (구현 IM-567 A), V17 주문 정리 (IM-458 A·IM-459 A), V14 배치 이벤트 프로시저 (IM-209 A), V15 통계·상품 판매 일 집계 프로시저 (IM-216 A), V16 비주문 출고 정리 (IM-326 A)
        assertThat(flyway.info().pending()).isEmpty();
        // 하루에 여러 번 도는 작업이 "기준 일자당 한 번만"이면 첫 실행 말고는 모두 건너뛴다. 하루 한 번 이하인 작업은 반대로 켜져 있어야 한다
        assertThat(jdbc.queryForList("SELECT JOB_CD FROM SYS_BATCH_JOB WHERE (ONCE_PER_BASE_DATE_YN = 'Y') <> (COALESCE(EXPECTED_INTERVAL_MINUTE_CNT, 0) >= 1440)", String.class)).isEmpty();
        Integer tables = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME <> 'flyway_schema_history'", Integer.class);
        Integer fks = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.REFERENTIAL_CONSTRAINTS WHERE CONSTRAINT_SCHEMA = DATABASE()", Integer.class);
        assertThat(tables).isEqualTo(97);   // 할인 한도 변경 요청 (V46).  AI 공통 테이블 5개 (AI-94 A).  2026-12-20 클레임 4개 1차 (고객 반품 신청 CL-107 A, 차수-20).  2026-12-20 배송지 주소록 (회원 C-311 A, 구현 IM-955 A).  2026-12-19 1차로 올린 4개: 분리 보관 (SY-80 A), 저장 결제수단 (C-304 A), 현금영수증·결제 부가 정보 (PYC-224 A·PYC-225 A), 다운로드 대상 상세 (SY-10 A, 구현 IM-690 A), 회원 등급 변경 이력 (C-302 A, 구현 IM-671 A), 외부 업체·영업일 달력 (구현 IM-544 A), 주문 처리 기록 (주문 OC-376 A, 구현 IM-454 A), 재사용 금지 값 (IM-270 A), 데이터 변경 로그 (IM-239 A), 알림 2개 (IM-226 A), 통계 2개 (IM-213 A), 관리자 작업 로그 (IM-215 A), 가입 유입 경로 (IM-214 A), 시스템 3개 (IM-116 A, IM-118 A, 상태 이력 IM-178 A), 상품 판매 일 집계 (PC-334 A)
        assertThat(fks).isEqualTo(245);   // 할인 한도 변경 요청 FK 4개 (V46).  AI FK 12개 (AI-94 A).  클레임 FK 20개, 결제 → 클레임 2개 (2026-12-20 CL-107 A).  배송지 → 회원, 회원 상세 기본 배송지 → 배송지 복합 (C-47, C-311 A),  분리 보관 → 회원, 저장 결제수단 → 회원, 현금영수증 4개 (결제, 결제 취소, 자기 참조 2), 결제 부가 정보 2개 (결제, 주문 변경 이력), 등급 변경 이력 3개 (회원, 이전·새 등급, 구현 IM-671 A), 공통코드 값 → 그룹 복합 FK (CM-2 B, 구현 IM-566 A), 외부 업체 4개 (알림 템플릿·발송·운송장 → 업체, 업체 → 담당 관리자, 구현 IM-544 A), 주문 처리 기록 5개 (주문·주문 상품 복합, 상태 이력 자동 확정 근거, 환불 요청 단일·복합, 구현 IM-454 A), 알림 7개 (템플릿 관리자 2, 발송 → 템플릿 복합·대체 자기·회원·주문·관리자, IM-226 A), 가입 유입 경로 → 회원 (IM-214 A), 판매 일 집계 → 컬러 복합 FK (IM-213 A 때 대응), 통합 뒤 넘김 정리 관리자 FK 10개 (IC-513 A, DC-196 A), 표시 내용 이력 → 상태 이력 (IM-178 A), 판매 일 집계 → 컬러 (PC-302 A)
        // 시드 (IM-27 B): 회원 등급 5, 창고 2, 관리 분류 88, 배치 작업 49
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_GRADE", Integer.class)).isEqualTo(5);
        assertThat(jdbc.queryForList("SELECT WAREHOUSE_CD FROM SCM_WAREHOUSE ORDER BY WAREHOUSE_ID", String.class)).containsExactly("ICH01", "BSN01");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRD_CATEGORY", Integer.class)).isEqualTo(88);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRD_COLOR WHERE COLOR_CD = 'NONE'", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_EXTERNAL_VENDOR", Integer.class)).isEqualTo(6);   // 1차 업체 (구현 IM-546 A)
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_CODE_GROUP", Integer.class)).isEqualTo(325);   // V46 상품별 할인 한도 (STB-123).  V47 자동 구매 확정 예정일 (STB-126).  배송 제한 지역 우편번호 +1 (V32).  AI 그룹 +17 (V29).  클레임 그룹 +19 (V27, 2026-12-20).  분리 보관 사유, 저장 결제수단 상태, 현금영수증·결제대금예치·FDS·추가 결제 사유 그룹 +10 (2026-12-19 1차 테이블 4개), 등급 변경 사유 그룹 (구현 IM-671 A), 공통코드 시드 V18~V25 (구현 IM-566 A·IM-567 A)
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_CODE", Integer.class)).isEqualTo(2045);   // AI 실행 실패 사유 +2 (V45).  V46 상품별 할인 한도 (STB-123).  V47 자동 구매 확정 예정일 (STB-126).  유출 통지 종류 +3 (V43, STB-99).  확인 중인 섬 지역 +3 (V41).  새 시도 코드 12 +1 (V40).  배송 제한 지역 우편번호 +2 (V32).  AI 에이전트 이름 +5 (AI-96 A, V29).  AI 값 +89 (V29).  명명 표준화 NS-101 A 시드 누락 값 +3 (직권 탈퇴 사유 101041·101042·101052). 클레임 값 +93 (V27, 2026-12-20).  회원당 배송지 최대 개수 정책값 1차 (C-311 A),  IP별 결제 실패 허용 횟수 정책값 +1 (구현 IM-874 A), 결제대금예치 배송 등록 재시도 횟수·간격 정책값 +2 (결제 PYC-226 A), 위 그룹의 값, 업무 참조 유형 출고 요청 (NT-68), 재판매 의심 보류 알림 (NT-69), 출고 취소 안내 (NT-65 A), UTM 조회 최대 기간 정책값 1차 (구현 IM-757 A), 등급 변경 사유 5 (구현 IM-671 A), 알림 종류 ORD_SUPPLY_DEADLINE_ALERT (NT-64 A)
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_CODE_GROUP_COLUMN", Integer.class)).isEqualTo(608);   // V46 상품별 할인 한도 (STB-123).  V47 자동 구매 확정 예정일 (STB-126).  AI 컬럼 +31 (V29).  클레임 코드 컬럼 +34 (V27, 2026-12-20).  배송지 주소록 코드 컬럼 5 (C-311 A),  새 1차 테이블 4개의 코드 컬럼, 다운로드 대상 상세의 정보주체 유형 +1 (SY-79 A), 상태 이력과 이름만 같은 로그 2칸 뺌, 다운로드 대상 상세 2 (IM-690 A), 등급 변경 이력 3, SKU 사이즈는 체계마다 그룹이 달라 뺌 (IM-566 A)
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_BUSINESS_CALENDAR", Integer.class)).isEqualTo(1461);   // 2024~2027 (구현 IM-545 A)
        // 배치 작업 47행 = 1차 작업 목록 (상품 보관 정리 BT-77, 재고 보관 정리 BT-76, 회원 수동 등급 만료 BT-75, 재고 등급 기준 적용 BT-71, 배치 BT-58~BT-68, BT-66·BT-67로 주문 정리 2개를 더하고 2차 테이블에 기대는 작업을 뺌), 처음 모양 (IM-80 B)
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_BATCH_JOB WHERE USE_YN = 'Y' AND LOCK_EXPIRES_AT IS NULL AND (UPDATED_AT IS NULL OR JOB_CD = 'MBR_SOCIAL_TOKEN_REVOKE')", Integer.class)).isEqualTo(52);   // 저장 용량 하루 기록 (V37).  // 소셜 재시도는 V35가 고침.    // AI 보관 정리 (V31),  회원 보관 정리 (BT-78 A), 재판매 의심 보류 알림 (BT-79, 구현 IM-853 C), 소셜 연결 폐기 재시도 (구현 IM-929 A)
        // 관리자 역할 8, 권한 58 = 1차 메뉴 22개의 권한 54행(AD-38 A) + 늦은 권한 4(재고 조정 승인 IM-314 A, 상품 마스터 승인 PC-354 A, 알림 템플릿 승인 NT-58 A, 주문 쓰기 AD-50 A),
        // 역할별 권한 118 = 설계 ROLES + 늦은 권한 연결 (AD-40 B·AD-45 A, 구현 IM-313 A·IM-387 A)
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_ADMIN_ROLE", Integer.class)).isEqualTo(8);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_ADMIN_PERMISSION", Integer.class)).isEqualTo(66);   // AI 사용량 메뉴 (V30),  개인정보 유출 대응 메뉴 3 (구현 IM-899 A), 고객 요청 처리 메뉴 2 (AD-55 A), PG 설정 메뉴 2 (AD-54 A)
        assertThat(jdbc.queryForList("SELECT CONCAT(MENU_CD, ':', PERMISSION_ACTION_CD) FROM SYS_ADMIN_PERMISSION", String.class))
                .contains("DLV_SHIPMENT:WRITE", "PRD_PRICE_CHANGE:READ", "PRD_PRICE_CHANGE:APPROVE", "SYS_ADMIN_USER:READ", "INV_STOCK:WRITE", "INV_STOCK:APPROVE",
                        "ORD_ORDER:PII_UNMASK", "MBR_MEMBER:READ", "SYS_STAT_SALES:EXPORT", "SYS_NOTIFICATION:WRITE", "SYS_BATCH:READ")
                .doesNotContain("SHIPMENT:WRITE", "STOCK_ADJUST:WRITE", "STOCK:READ", "ADMIN_USER:READ");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_ADMIN_ROLE_PERMISSION", Integer.class)).isEqualTo(130);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_ADMIN_ROLE_PERMISSION rp JOIN SYS_ADMIN_PERMISSION p ON p.ADMIN_PERMISSION_ID = rp.ADMIN_PERMISSION_ID"
                + " WHERE p.MENU_CD = 'INV_STOCK' AND p.PERMISSION_ACTION_CD = 'APPROVE'", Integer.class)).isEqualTo(1);
        // 알림 템플릿 13 (주문 법정 통지 3종 × 3채널, 최종 실패 알림, 인증번호 문자·이메일, 배치 감시 알림, IM-228 A·IM-233 A·IM-252 A)
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_TEMPLATE", Integer.class)).isEqualTo(47);   // 유출 통지 문구 +12 (V43, STB-99).   개인정보 유출 통지 3행 (구현 IM-899 A), 배송 지연 안내 2행 (구현 IM-870 A), 재판매 의심 보류 알림 1행 (구현 IM-853 C), 출고 취소 안내 2행 (구현 IM-824 B), 공급 기한 감시 1행 (구현 IM-603 A), 광고 수신 처리 결과 통지 3행 (구현 IM-534 A), 배송·결제 고객 안내 6행 (구현 IM-262 A), 결제 감시 1행 (구현 IM-332 A), 비밀번호 재설정 링크 1행 (구현 IM-373 B), 환불 완료 안내 2행 (구현 IM-408 A)
    }

    @Test
    @DisplayName("서버와 연결 설정이 공통 결정과 같다")
    void serverAndConnectionSettingsMatchDecisions() {
        var r = jdbc.queryForMap("SELECT @@time_zone tz, @@character_set_server cs, @@collation_server co, @@lower_case_table_names lc, @@character_set_connection cc");
        assertThat(r.get("tz")).isEqualTo("+09:00");
        assertThat(r.get("cs")).isEqualTo("utf8mb4");
        assertThat(r.get("co")).isEqualTo("utf8mb4_0900_ai_ci");
        assertThat(String.valueOf(r.get("lc"))).isEqualTo("0");
        assertThat(r.get("cc")).isEqualTo("utf8mb4");
        // 앱 연결의 기본 격리 수준 (구현 IM-787 A)
        assertThat(jdbc.queryForObject("SELECT @@transaction_isolation", String.class)).isEqualTo("READ-COMMITTED");
    }
}
