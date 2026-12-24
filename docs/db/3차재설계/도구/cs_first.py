"""고객센터를 먼저 열 때의 최종 칸 표를 초안_고객센터.md에서 뽑는다 (승인 전 준비 문서). 고칠 것은 FIX에만 적는다.
사용법: python3 docs/db/3차재설계/도구/cs_first.py  -> 고객센터먼저열기_칸표.md"""
from review_first import D, tables
t = (D / '초안_고객센터.md').read_text()
ORDER = ['CLM_INQUIRY', 'CLM_INQUIRY_MESSAGE', 'CLM_INQUIRY_ATTACHMENT', 'CLM_PRODUCT_QNA', 'CLM_FAQ']
EXTRA = {'CLM_INQUIRY': 'PII', 'CLM_PRODUCT_QNA': 'PII', 'CLM_FAQ': 'DEL'}
FIX = {
 ('CLM_INQUIRY', 'INQUIRY_KIND_CD'): (None, '처음에는 일반과 A/S만 받음. 개인정보 요구와 권리침해는 전화와 이메일로'),
 ('CLM_INQUIRY', 'MEMBER_ID'): (None, 'CL-210 A면 접수 때 늘 있음. 탈퇴하면 비움'),
 ('CLM_INQUIRY', 'REVIEW_ID'): (None, '상품평 표가 아직 없으면 FK 없이 비움. 도구가 FK를 미룸'),
 ('CLM_INQUIRY', 'CLOSE_REASON_CD'): (None, 'CL-214 A면 값 "회원 탈퇴"를 더함'),
 ('CLM_INQUIRY', 'ABUSIVE_YN'): (None, '사유와 표시한 관리자가 평가 표에 있어 처음에는 쓰지 않음'),
 ('CLM_INQUIRY_MESSAGE', 'ANSWER_TEMPLATE_ID'): (None, '답변 템플릿 표가 없어 비움'),
 ('CLM_INQUIRY_MESSAGE', 'INQUIRY_CONSULTATION_ID'): (None, '상담 기록 표가 없어 비움. 도구가 FK를 미룸'),
 ('CLM_INQUIRY_MESSAGE', 'EXTERNAL_MESSAGE_IDENTIFIER_VAL'): (None, '외부 채팅이 없어 비움'),
 ('CLM_INQUIRY_ATTACHMENT', 'FILE_FORMAT_CD'): (None, 'CL-213 A면 처음에는 JPG와 PNG만'),
 ('CLM_INQUIRY_ATTACHMENT', 'SENSITIVE_EVIDENCE_YN'): (None, 'CL-213 A면 처음에는 늘 N'),
}
if __name__ == '__main__':
    out, n = tables(t, ORDER, FIX, EXTRA)
    head = f'''# 고객센터를 먼저 열 때의 최종 칸 표 (9번 세션, 승인 전)

**확정이 아니다.** `도구/cs_first.py`가 `초안_고객센터.md`에서 뽑는다. CL-201, CL-204, CL-205, CL-207, CL-208과 새 질문(CL-209~CL-215)의 답이 모두 추천대로일 때의 모양이다. 설명은 `고객센터먼저열기_준비.md`에 있다.

다섯 표 {n}칸이다. 나머지 여섯 표(신청인, 법정 요구, 상담 기록, 평가, 답변 템플릿, 법정 문서)는 다음 순서에 만든다.
'''
    (D / '고객센터먼저열기_칸표.md').write_text(head + '\n'.join(out) + '\n'); print('칸', n)
