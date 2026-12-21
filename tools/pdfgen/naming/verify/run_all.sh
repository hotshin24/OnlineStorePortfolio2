#!/bin/bash
# 1차 명명 실제 반영 최종 통합 검증 (1번 세션, 2026-12-21). 읽기만 한다. 저장소 루트에서:
#   bash tools/pdfgen/naming/verify/run_all.sh [<출력 폴더>]   # 기본 docs/db/naming/verify_v2
set -e
D="$(cd "$(dirname "$0")" && pwd)"; OUT="${1:-docs/db/naming/verify_v2}"; mkdir -p "$OUT"
python3 "$D/verify_apply.py" "$OUT" > /dev/null                      # 승인 행 판정·승인 밖 변경·보류·구현 옛 이름
python3 "$D/ddl_cmp.py" "$OUT/ddl_compare.json" > "$OUT/ddl_compare.txt"  # 278b6957 + 승인 지도 = 593c1d9d DDL 인지
python3 "$D/desc_cls.py" "$OUT/ddl_compare.json" > "$OUT/desc_classes.txt" # 설명 변경 분류
python3 "$D/table_comment.py" > "$OUT/table_comment.txt"               # 테이블 COMMENT·논리명 18개
python3 "$D/code_counts.py" > "$OUT/code_counts.txt"                   # 공통코드 범위별 개수·ID 집합
python3 "$D/xlsx_check.py" 정의서_1차.xlsx > "$OUT/xlsx_check.txt"     # 1차 정의서 엑셀 ↔ DDL
echo "완료: $OUT"
# 종료 보고 PDF (최종검증 문서를 고친 뒤):
#   python3 tools/pdfgen/naming/verify/md2html.py docs/db/naming/최종검증_2026-12-21.md /tmp/final.html
#   swift tools/pdfgen/util/wkpdf.swift /tmp/final.html docs/pdf/결정/명명규칙결정/명명규칙_1차_종료보고서.pdf portrait 14 14
