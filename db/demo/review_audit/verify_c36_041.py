"""SQL 정적 계약 검사. MySQL 실행·API 검증을 대신하지 않는다."""
import re
from pathlib import Path

ROOT=Path(__file__).resolve().parents[3]
def split(s):
    out=[]; start=0; quote=False; depth=0; i=0
    while i<len(s):
        c=s[i]
        if c=="'":
            if quote and i+1<len(s) and s[i+1]=="'": i+=2; continue
            quote=not quote
        if not quote:
            if c=='(': depth+=1
            if c==')': depth-=1
            if c==',' and depth==0: out.append(s[start:i].strip()); start=i+1
        i+=1
    return out+[s[start:].strip()]

def rows(path=None, *, text=None):
    if text is None: text=path.read_text()
    pat=r'INSERT INTO `?(\w+)`?\s*\(([^\n]+?)\)\s*(?:SELECT (.*?) FROM DUAL WHERE NOT EXISTS|VALUES \((.*?)\);)'
    for m in re.finditer(pat,text,re.S):
        cols=[x.strip().strip('`') for x in m[2].split(',')]
        vals=split(m[3] if m[3] is not None else m[4])
        assert len(cols)==len(vals),(path,m[1],len(cols),len(vals))
        yield m[1],dict(zip(cols,vals)),text.count('\n',0,m.start())+1

if __name__=='__main__':
    import subprocess
    current=list(rows(ROOT/'db/demo/full_review.sql'))
    original=subprocess.run(['git','show','4a3e9c22ed24cb4c35d75f7b5de0c564355ff703:db/demo/full_review.sql'],cwd=ROOT,check=True,capture_output=True,text=True).stdout
    def indexed(rs):
        return {(t,next(iter(d.values()))):d for t,d,_ in rs}
    old=indexed(rows(text=original)); new=indexed(current)
    assert len(current)==925 and len(new)==len(old)+6
    changed_tables={'PRM_DISPLAY_PAGE','PRM_DISPLAY_CATEGORY','PRM_DISPLAY_SECTION','PRM_DISPLAY_SECTION_ITEM','PRM_DISPLAY_RULE'}
    assert [(t,d) for t,d,_ in rows(text=original) if t not in changed_tables]==[(t,d) for t,d,_ in current if t not in changed_tables]
    assert old.keys()<=new.keys() and len(new.keys()-old.keys())==6
    for (table,key),before in old.items():
        after=new[table,key]
        if table in ('PRM_DISPLAY_SECTION','PRM_DISPLAY_SECTION_ITEM'): continue
        allowed={'PRM_DISPLAY_PAGE':{'DISPLAY_START_AT'},'PRM_DISPLAY_CATEGORY':{'DISPLAY_CATEGORY_EN_NM'}}.get(table,set())
        assert {k for k in before.keys()|after.keys() if before.get(k)!=after.get(k)}<=allowed,(table,key)
    sections=[d for t,d,_ in current if t=='PRM_DISPLAY_SECTION']
    assert [d['SECTION_TYPE_CD'] for d in sections]==["'BANNER'","'AUTO'","'BANNER'","'AUTO'","'BANNER'","'BANNER'"]
    assert [d['SORT_SN'] for d in sections]==['10','20','30','40','50','60']
    assert [d['AUTO_ITEM_LIMIT_CNT'] for d in sections if d['SECTION_TYPE_CD']=="'AUTO'"]==['8','8']
    assert [d['AUTO_TARGET_GENDER_CD'] for d in sections if d['SECTION_TYPE_CD']=="'AUTO'"]==["'MALE'","'FEMALE'"]
    assert [d['BANNER_LAYOUT_CD'] for d in sections if d['SECTION_TYPE_CD']=="'BANNER'"]==["'HERO'","'IMAGE_RIGHT'","'IMAGE_LEFT'","'TILE'"]
    section_by_id={d['DISPLAY_SECTION_ID']:d for d in sections}
    items=[d for t,d,_ in current if t=='PRM_DISPLAY_SECTION_ITEM']
    assert len(items)==10
    for d in items:
        assert section_by_id[d['DISPLAY_SECTION_ID']]['SECTION_TYPE_CD']==d['SECTION_TYPE_CD']
        targets=['STYLE_ID','EXHIBITION_ID','DISPLAY_CONTENT_ID','LINK_DISPLAY_CATEGORY_ID','LINK_URL']
        assert sum(d.get(k,'NULL')!='NULL' for k in targets)==1
        assert d['PC_IMAGE_URL'].startswith("'editorial/") and not d['PC_IMAGE_URL'].startswith("'/")
        assert d['MOBILE_IMAGE_URL']==d['PC_IMAGE_URL'] and d['ALTERNATIVE_TEXT_CN']!='NULL'
        assert len(d['ITEM_TITLE_NM'])<=52
    for page_id in ['9180000001','9180000002']:
        assert new['PRM_DISPLAY_PAGE',page_id]['DISPLAY_START_AT']=="'2027-01-20 00:00:00'"
    assert new['PRM_DISPLAY_RULE','9180000912']['DISPLAY_CATEGORY_ID']=='9180000901'
    assert new['PRM_DISPLAY_RULE','9180000912']['TARGET_GENDER_CD']=="'FEMALE'"
    patch=(ROOT/'db/demo/shop_try_home_C36_041.sql').read_text()
    patched={}
    for m in re.finditer(r'INSERT INTO `(\w+)` \(([^\n]+)\)\s+VALUES \((.*?)\)\s+ON DUPLICATE KEY UPDATE',patch,re.S):
        cols=[x.strip('`') for x in m[2].split(',')]; vals=split(m[3]);assert len(cols)==len(vals)
        d=dict(zip(cols,vals)); patched[m[1],next(iter(d.values()))]=d
    assert len(patched)==17
    for key,d in patched.items(): assert new[key]==d,key
    # 원본의 복합 FK 상태에서 임시 이동 후 갱신하는 순서를 모의한다.
    move_at=patch.index('UPDATE PRM_DISPLAY_SECTION_ITEM SET DISPLAY_SECTION_ID=9180000001')
    assert move_at<patch.index('VALUES (9180000002,9180000001,\'AUTO\'')
    assert "DATABASE() <> 'shop_try'" in patch and 'ROLLBACK;' in patch
    assert patch.count('공개 상품 8개 미만')==2
    assert not re.search(r'FOREIGN_KEY_CHECKS\s*=\s*0|\bDELETE\s+FROM|\bTRUNCATE\b',patch,re.I)
    print('C36-041 STATIC PASS: 925 rows; 6 sections; 10 banners; 2 AUTO limits=8; seed/patch parity=17; other data unchanged')

