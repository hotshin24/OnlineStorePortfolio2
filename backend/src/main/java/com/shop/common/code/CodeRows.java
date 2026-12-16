package com.shop.common.code;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 공통코드 행 (SYS_CODE_GROUP, SYS_CODE, SYS_CODE_GROUP_COLUMN) */
public final class CodeRows {

    private CodeRows() {}

    public static class Group extends Audited {
        public Long codeGroupId;
        public String codeGroupCd;
        public String codeGroupNm;
        public String codeGroupEnglishNm;
        public String ownerDomainCd;
        public String useYn;
        public String attr1Nm, attr1TypeCd, attr1RefGroupCd;
        public String attr2Nm, attr2TypeCd, attr2RefGroupCd;
        public String attr3Nm, attr3TypeCd, attr3RefGroupCd;
        public String attr4Nm, attr4TypeCd, attr4RefGroupCd;
        public String attr5Nm, attr5TypeCd, attr5RefGroupCd;
        public String codeGroupDesc;
        public int rowVer;
        /** 값 수와 CHECK가 걸린 컬럼 수 (목록 조회에만) */
        public int valueCnt;
        public int checkColumnCnt;

        /** 추가 속성 정의 5칸: {뜻, 형식, 참조 그룹} */
        public String[][] attrs() {
            return new String[][]{{attr1Nm, attr1TypeCd, attr1RefGroupCd}, {attr2Nm, attr2TypeCd, attr2RefGroupCd}, {attr3Nm, attr3TypeCd, attr3RefGroupCd},
                    {attr4Nm, attr4TypeCd, attr4RefGroupCd}, {attr5Nm, attr5TypeCd, attr5RefGroupCd}};
        }
    }

    public static class Value extends Audited {
        public Long codeId;
        public Long codeGroupId;
        public String codeGroupCd;
        public String codeCd;
        public String codeNm;
        public String codeEnglishNm;
        public String codeDesc;
        public int sortSn;
        public String useYn;
        public String adminValueEditYn;
        public String attr1Val;
        public String attr2Val;
        public String attr3Val;
        public String attr4Val;
        public String attr5Val;
        public int rowVer;

        public String[] attrs() {
            return new String[]{attr1Val, attr2Val, attr3Val, attr4Val, attr5Val};
        }

        public void attrs(String[] a) {
            attr1Val = a[0];
            attr2Val = a[1];
            attr3Val = a[2];
            attr4Val = a[3];
            attr5Val = a[4];
        }
    }

    public static class Column {
        public String codeGroupCd;
        public String tableNm;
        public String columnNm;
        public String checkConstraintYn;
    }

    /** 바뀐 행이 있는지 보는 표식: 가장 늦은 생성·수정 시각(CM-21 A)에 행 수·행 버전 합을 더한다. 늦게 커밋된 앞선 시각의 수정도 놓치지 않으려는 것 */
    public static class Stamp {
        public LocalDateTime changedAt;
        public long rowCnt;
        public long verSum;

        boolean same(Stamp o) {
            return o != null && rowCnt == o.rowCnt && verSum == o.verSum && java.util.Objects.equals(changedAt, o.changedAt);
        }
    }
}
