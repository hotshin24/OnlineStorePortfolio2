"""code_index의 자체 시험. 작은 가짜 저장소를 만들어 답을 아는 것만 넣는다. 사용: python3 -B tools/audit/test_code_index.py"""
import os, tempfile, code_index as c
COLS = {'AAA_ONE': {'', 'AAA_ID', 'SHARED_CD', 'ONLY_A_CD'}, 'BBB_TWO': {'', 'BBB_ID', 'AAA_ID', 'SHARED_CD'}, 'CCC_HIST': {'', 'CCC_ID'}}
XML = '''<mapper namespace="com.x.XMapper">
<!-- AAA_ONE.ONLY_A_CD는 주석이라 세지 않는다 -->
<sql id="cols">ONLY_A_CD</sql>
<select id="lockA">SELECT <include refid="cols"/> FROM AAA_ONE WHERE AAA_ID = #{id} FOR UPDATE</select>
<select id="lockB">SELECT b.SHARED_CD FROM BBB_TWO b JOIN AAA_ONE a ON a.AAA_ID = b.AAA_ID FOR UPDATE OF b</select>
<select id="lockBoth">SELECT SHARED_CD FROM BBB_TWO b JOIN AAA_ONE a ON a.AAA_ID = b.AAA_ID FOR UPDATE</select>
<sql id="fromB">FROM BBB_TWO b</sql>
<select id="lockFrag">SELECT 1 <include refid="fromB"/> WHERE b.BBB_ID = 1 FOR UPDATE OF b</select>
<select id="lockAny">SELECT 1 FROM ${table} FOR UPDATE</select>
<insert id="hist">INSERT INTO CCC_HIST (CCC_ID) VALUES (1)</insert>
</mapper>'''
SVC = '''package com.x;
class %s {
    private final XMapper mapper;
    private final Other other;
%s
}'''
FILES = {'resources/mapper/x/X.xml': XML, 'java/com/x/XMapper.java': 'package com.x;\ninterface XMapper { }', 'java/com/x/Other.java': SVC % ('Other', '''    @Transactional(propagation = Propagation.MANDATORY)
    void inner() { mapper.lockB(); mapper.lockA(1); }'''),
    'java/com/x/Good.java': SVC % ('Good', '''    @Transactional
    void ab() { mapper.lockA(1); mapper.hist(); mapper.lockB(); }
    @Transactional
    void nested() { use(mapper.lockB(), mapper.lockA(1)); }
    @Transactional
    void argFirst() { helperB(helperA()); }
    int helperA() { return mapper.lockA(1); }
    void helperB(int x) { mapper.lockB(); }
    @Transactional
    void later() { mapper.lockA(1); mapper.hist(); AfterRelease.run(() -> { mapper.lockB(); }); }
    @Transactional
    void frag() { mapper.lockFrag(); mapper.lockAny(); }
    @Transactional
    void ternary(boolean x) { use(x ? mapper.lockB() : mapper.lockA(1)); }
    @Transactional
    void early(boolean x) { if (x) { mapper.lockB(); return; } mapper.lockA(1); }
    @Transactional
    void ifElse(boolean x) { if (x) mapper.lockB(); else mapper.lockA(1); }
    @Transactional
    void deep(boolean x) { if (x) { mapper.hist(); } else { mapper.lockB(); } mapper.lockA(1); }
    @Transactional
    void linked(boolean x) { use(x ? mapper.lockB() : mapper.hist()); if (!x) { mapper.lockA(1); } }
    @Transactional
    void ref(List<Long> ids) { ids.forEach(mapper::lockA); mapper.lockB(); }
    @Transactional
    void same() { mapper.lockBoth(); }
    @Transactional(readOnly = true)
    void look() { mapper.lockB(); mapper.lockA(1); }''')}


def main():
    with tempfile.TemporaryDirectory() as d:
        c.ROOT, c.MAIN = d, d + '/backend/src/main/'
        for p, s in FILES.items(): os.makedirs(os.path.dirname(c.MAIN + p), exist_ok=True); open(c.MAIN + p, 'w').write(s)
        os.makedirs(d + '/db/migration'); ls, ps, _ = c.locks(COLS); o = {r['entry']: [(x['table'], x['how']) for x in r['order']] for r in ls}; A, B, H = ('AAA_ONE', 'LOCK'), ('BBB_TWO', 'LOCK'), ('CCC_HIST', 'INSERT')
        assert o == {'Good.ab': [A, H, B], 'Good.nested': [B, A], 'Good.argFirst': [A, B], 'Good.later': [A, H], 'Good.same': [B, A], 'Good.ternary': [B, A], 'Good.early': [B, A], 'Good.ifElse': [B, A], 'Good.deep': [H, B, A], 'Good.linked': [B, H, A], 'Good.ref': [A, B], 'Good.frag': [B, ('(표를 모름)', 'LOCK')]}, o      # MANDATORY와 readOnly는 뿌리가 아니고, 미룬 일은 뺀다
        assert len(ps) == 1 and ps[0]['tables'] == ['AAA_ONE', 'BBB_TWO'] and ps[0]['firstThen'] == ['Good.ab', 'Good.argFirst', 'Good.ref'] and ps[0]['opposite'] == ['Good.deep', 'Good.nested'] and ps[0]['commonFirst'] == [], ps      # 한 문장이 함께 잡은 same과 함께 일어나지 않는 갈래는 짝에 넣지 않는다
        u = {(x['table'], x['column'], x['how']): x['lines'] for x in c.usages(COLS)}; assert u['AAA_ONE', 'ONLY_A_CD', 'EXACT'] == [3] and u['BBB_TWO', 'SHARED_CD', 'EXACT'] == [5] and ('AAA_ONE', 'SHARED_CD', 'MAYBE') in u and ('BBB_TWO', 'SHARED_CD', 'MAYBE') in u, u
        x = c.args('a, f(b, c), (d) -> e) z', 0); assert x == (3, 21), x
    print('통과: 잠금 차례 13가지, 거꾸로인 짝, 칸을 쓰는 곳의 확실함')


if __name__ == '__main__': main()
