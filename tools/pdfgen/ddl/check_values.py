# CHECK 식에서 코드 컬럼의 값 읽기 (공통코드 시드 생성기 ddl/codes.py가 씀, 공통 명명 정책 실제 반영 2026-12-21 보완)
# 두 가지를 따로 돌려준다.
#   evidence(컬럼) : 식 안에서 그 값이 "쓰인다"는 근거가 되는 값. 긍정 조건 `c IN (...)`·`c = 'v'`(CASE WHEN 안 포함)만 센다.
#                    `c NOT IN (...)`·`c <> 'v'`·NOT(...) 안의 긍정 조건은 그 값을 막는 조건이라 근거가 아니다.
#   allowed(컬럼)  : 이 CHECK가 통과시키는 NULL 아닌 값의 범위(위로 잡은 값). None = 제한 없음.
#                    값 목록이면 그 집합. 이것이 그룹 값 전부와 같을 때만 전체 그룹 열거 CHECK(사용 컬럼 CHECK 표시 Y)다.
# 규칙 (식이 통과시키는 값의 상한):
#   c IN S → S, c = v → {v}, c NOT IN S·c <> v → 제한 없음(S 밖 아무 값), c IS NULL → {} (NULL 아닌 값은 없음), c IS NOT NULL → 제한 없음
#   다른 컬럼만의 조건·함수·CASE 등 해석하지 않는 항 → 제한 없음
#   A AND B → 교집합, A OR B → 합집합, NOT A → 제한 없음(위로 잡음)
# 위로 잡는 방향이라 전체 열거가 아닌 CHECK를 열거로 잘못 보지 않는다 (조건부 IN, IN이 OR 한쪽에만 있는 식 등).
import re

KW = {'AND', 'OR', 'NOT', 'IN', 'IS', 'NULL', 'CASE', 'WHEN', 'THEN', 'ELSE', 'END', 'BETWEEN', 'LIKE', 'REGEXP', 'TRUE', 'FALSE'}
TOK = re.compile(r"\s*(?:('(?:[^']|'')*')|(<>|!=|<=|>=|=|<|>)|([(),])|([A-Za-z_][A-Za-z0-9_.]*)|(-?\d+(?:\.\d+)?)|(\S))")
ANY = None  # 제한 없음


def tokens(s):
    out, i = [], 0
    while i < len(s):
        m = TOK.match(s, i)
        if not m or m.end() == i:
            if s[i:].strip() == '': break
            raise ValueError(s[i:i + 30])
        i = m.end()
        st, op, p, w, n, o = m.groups()
        if st is not None: out.append(('S', st[1:-1].replace("''", "'")))
        elif op: out.append(('O', op))
        elif p: out.append(('P', p))
        elif w: out.append(('K', w.upper()) if w.upper() in KW else ('I', w))
        elif n: out.append(('N', n))
        elif o: out.append(('O', o))
    return out


def _and(a, b): return b if a is ANY else a if b is ANY else a & b
def _or(a, b): return ANY if a is ANY or b is ANY else a | b


class _P:
    def __init__(self, toks, col, domain=None):
        self.t, self.i, self.c, self.ev, self.dom = toks, 0, col, [], domain
    def peek(self, k=0):
        j = self.i + k
        return self.t[j] if j < len(self.t) else ('E', '')
    def take(self): x = self.peek(); self.i += 1; return x
    def bound(self, x): return x == ('E', '') or x == ('P', ')') or x in (('K', 'AND'), ('K', 'OR'), ('K', 'WHEN'), ('K', 'THEN'), ('K', 'ELSE'), ('K', 'END'))
    def note(self, vals, pos):
        if pos: self.ev.extend(v for v in vals if v not in self.ev)

    def expr(self, pos):
        a = self.conj(pos)
        while self.peek() == ('K', 'OR'):
            self.take(); a = _or(a, self.conj(pos))
        return a
    def conj(self, pos):
        a = self.neg(pos)
        while self.peek() == ('K', 'AND'):
            self.take(); a = _and(a, self.neg(pos))
        return a
    def neg(self, pos):
        if self.peek() == ('K', 'NOT'):
            self.take(); self.neg(not pos); return ANY
        return self.prim(pos)

    def close_of(self, j):
        d = 0
        for k in range(j, len(self.t)):
            if self.t[k] == ('P', '('): d += 1
            elif self.t[k] == ('P', ')'):
                d -= 1
                if d == 0: return k
        raise ValueError('괄호 짝 없음')

    def prim(self, pos):
        x = self.peek()
        if x == ('P', '('):
            k = self.close_of(self.i)
            nxt = self.t[k + 1] if k + 1 < len(self.t) else ('E', '')
            if self.bound(nxt):  # 괄호로 묶은 논리식
                self.take(); r = self.expr(pos); assert self.take() == ('P', ')'); return r
            if self.peek(1) == ('K', 'CASE') and self.t[k - 1] == ('K', 'END') and self.t[k + 1:k + 3] == [('K', 'IS'), ('K', 'TRUE')] \
                    and self.bound(self.t[k + 3] if k + 3 < len(self.t) else ('E', '')):
                self.take(); r = self.case(pos, strict=True); assert self.take() == ('P', ')'); self.i += 2; return r
            return self.opaque(pos)  # (a + b) > 3 같은 꼴
        if x[0] == 'I':
            y, z = self.peek(1), self.peek(2)
            if y == ('K', 'IN') and z == ('P', '('):
                self.i += 2; vals = self.lst(); return self.atom(x[1], 'in', vals, pos)
            if y == ('K', 'NOT') and z == ('K', 'IN'):
                self.i += 3; vals = self.lst(); return self.atom(x[1], 'notin', vals, pos)
            if y == ('O', '=') and z[0] == 'S' and self.bound(self.peek(3)):
                self.i += 3; return self.atom(x[1], 'in', [z[1]], pos)
            if y in (('O', '<>'), ('O', '!=')) and z[0] == 'S' and self.bound(self.peek(3)):
                self.i += 3; return self.atom(x[1], 'notin', [z[1]], pos)
            if y == ('K', 'IS'):
                if z == ('K', 'NULL') and self.bound(self.peek(3)):
                    self.i += 3; return set() if x[1] == self.c else ANY
                if z == ('K', 'NOT') and self.peek(3) == ('K', 'NULL') and self.bound(self.peek(4)):
                    self.i += 4; return ANY
        if x == ('K', 'CASE'): return self.case(pos, strict=False)
        return self.opaque(pos)

    def case(self, pos, strict):
        """CASE를 논리값으로 쓴 꼴. 통과 값 상한 = 갈래 결과 상한의 합. ELSE가 없으면 NULL: IS TRUE(strict)면 막고, 아니면 CHECK가 통과시킨다."""
        assert self.take() == ('K', 'CASE'); subj = None
        if self.peek() != ('K', 'WHEN'):
            x = self.take(); assert x[0] == 'I' and self.peek() == ('K', 'WHEN'), ('CASE 대상이 컬럼 하나가 아님', x)
            subj = x[1]
        r = set(); has_else = False
        while self.peek() == ('K', 'WHEN'):
            self.take()
            if subj is None: self.expr(pos)
            else:
                v = self.take(); assert v[0] in ('S', 'N'), v
                if subj == self.c: self.note([v[1]], pos)
            assert self.take() == ('K', 'THEN'); r = _or(r, self.expr(pos))
        if self.peek() == ('K', 'ELSE'):
            self.take(); has_else = True; r = _or(r, self.expr(pos))
        assert self.take() == ('K', 'END')
        return r if has_else or strict else ANY

    def lst(self):
        assert self.take() == ('P', '('); vals = []
        while True:
            x = self.take()
            if x == ('P', ')'): return vals
            if x[0] in ('S', 'N'): vals.append(x[1])
            elif x == ('P', ','): continue
            else: raise ValueError(('값 목록이 아님', x))

    def atom(self, c, kind, vals, pos):
        if c != self.c: return ANY
        if kind == 'in': self.note(vals, pos); return set(vals) if self.dom is None else set(vals) & self.dom
        # NOT IN·<> : 그 값만 막고 다른 값은 통과, 근거 아님. 컬럼이 가질 수 있는 값(domain)을 알 때만 그 나머지로 줄인다
        return ANY if self.dom is None else self.dom - set(vals)

    def opaque(self, pos):
        """해석하지 않는 항: 경계까지 소비. 안에 든 긍정 조건(CASE WHEN c = 'v' 등)은 근거로만 센다."""
        d, start = 0, self.i
        while True:
            x = self.peek()
            if x == ('E', ''): break
            if x == ('K', 'CASE'): d += 1; self.take(); continue  # 항 안의 CASE … END 는 한 덩어리
            if x == ('K', 'END') and d > 0: d -= 1; self.take(); continue
            if d == 0 and self.bound(x): break
            if x == ('K', 'BETWEEN') and d == 0:  # BETWEEN a AND b 의 AND는 논리 연산이 아니다
                self.take(); self.take()
                if self.peek() == ('K', 'AND'): self.take()
                continue
            if x == ('P', '('): d += 1
            elif x == ('P', ')'): d -= 1
            self.take()
        seg = self.t[start:self.i]
        for j, x in enumerate(seg):
            if x != ('I', self.c): continue
            nx = seg[j + 1:j + 3]
            prev_not = j > 0 and seg[j - 1] == ('K', 'NOT')
            if len(nx) == 2 and nx[0] == ('K', 'IN') and nx[1] == ('P', '('):
                k = j + 3; vals = []
                while k < len(seg) and seg[k] != ('P', ')'):
                    if seg[k][0] in ('S', 'N'): vals.append(seg[k][1])
                    k += 1
                if not prev_not: self.note(vals, pos)
            elif len(nx) >= 2 and nx[0] == ('O', '=') and nx[1][0] == 'S' and not prev_not:
                self.note([nx[1][1]], pos)
        return ANY


def analyze(body, col, domain=None):
    """CHECK 식 body(바깥 CHECK ( ) 안)에서 col의 (근거 값 목록, 통과 값 상한: set 또는 None).
    domain: 컬럼이 가질 수 있는 값을 다른 데서 알 때(값만 내는 생성 컬럼 식) 그 집합. 상한은 그 안으로 줄인다."""
    p = _P(tokens(body), col, set(domain) if domain is not None else None)
    r = p.expr(True)
    if p.peek() != ('E', ''): raise ValueError(('식이 남음', p.t[p.i:p.i + 5]))
    return p.ev, r


def columns(body):
    """식에 나오는 컬럼 이름 (값 조건 꼴 `c IN`·`c NOT IN`·`c =`·`c <>` 의 c)."""
    ts = tokens(body); out = []
    for j, x in enumerate(ts[:-1]):
        if x[0] != 'I': continue
        y = ts[j + 1]
        if y in (('K', 'IN'), ('K', 'NOT')) or (y[0] == 'O' and j + 2 < len(ts) and ts[j + 2][0] == 'S'):
            if x[1] not in out: out.append(x[1])
    return out


def check_body(line):
    """`  CONSTRAINT 이름 CHECK (식),` 줄에서 식."""
    m = re.search(r'\bCHECK \(', line)
    if not m: return None
    s = line[m.end() - 1:]; d = 0; q = False
    for k, ch in enumerate(s):
        if ch == "'": q = not q
        elif not q and ch == '(': d += 1
        elif not q and ch == ')':
            d -= 1
            if d == 0: return s[1:k]
    raise ValueError(line[:80])


def generated_domain(expr):
    """생성 컬럼 식이 문자열 값만 내면 그 값 집합 (CASE WHEN … THEN 'A' … ELSE 'B' END). 아니면 None."""
    ts = tokens(expr)
    if not ts or ts[0] != ('K', 'CASE') or ts[-1] != ('K', 'END'): return None
    out = set()
    for j, x in enumerate(ts):
        if x in (('K', 'THEN'), ('K', 'ELSE')):
            if ts[j + 1][0] != 'S' or ts[j + 2] not in (('K', 'WHEN'), ('K', 'ELSE'), ('K', 'END')): return None
            out.add(ts[j + 1][1])
    return out if ('K', 'ELSE') in ts else None
