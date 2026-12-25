"""상품 검색 견본 v1. 데모 상품의 이름, 분류, 컬러, 성별 칸만 쓴다. 사전(검색 사전 표에 들어갈 것)과 규칙은 이 파일에 모두 있다.
만드는 쪽의 코드가 아니라 방식의 견본이다. 23번의 검색어 25개를 열기 전에 해시로 얼린다."""
import re,unicodedata,json,time
N=lambda s:unicodedata.normalize('NFKC',s).lower().strip()
sq=lambda s:re.sub(r"[\s\-_/·.'’]+",'',N(s))
# 뜻 하나 = (고객이 쓰는 말, 이름에서 찾을 영어 낱말, 분류의 한글 이름, 컬러 계열)
C=[]
def c(words,name='',cat='',fam=''): C.append(([w.strip() for w in words.split(',')],[w for w in name.split(',') if w],[w for w in cat.split(',') if w],[w for w in fam.split(',') if w]))
c('코트,외투,coat,overcoat','coat','코트,싱글 코트,더블 코트'); c('재킷,자켓,쟈켓,jacket','jacket,blazer','재킷,블레이저,데님 재킷,레더 재킷,크롭 재킷'); c('블레이저,blazer,정장 자켓,정장 재킷,수트 자켓','blazer,tailored jacket','블레이저')
c('패딩,다운,푸퍼,puffer,padding,padded,down jacket,패딩 점퍼','puffer,padded','패딩'); c('점퍼,잠바,blouson,bomber,블루종,봄버,항공 점퍼','bomber,aviator jacket','블루종,점퍼·패딩'); c('아우터,겉옷,outer,outerwear','','아우터')
c('무스탕,시어링,shearling,양털,플리스','shearling',''); c('바이커,라이더,라이더 재킷,라이더 자켓,biker','biker',''); c('가디건,카디건,cardigan','cardigan','카디건'); c('조끼,베스트,vest,gilet','vest','')
c('니트,스웨터,sweater,jumper,knit,knitwear,pullover,풀오버','jumper,sweater,knit,knitted,cardigan,turtleneck','니트,풀오버,카디건'); c('터틀넥,목폴라,폴라티,폴라,turtleneck,turtle neck,roll neck,rollneck,하이넥','turtleneck,turtle neck','')
c('셔츠,남방,와이셔츠,shirt','shirt','셔츠'); c('블라우스,blouse','blouse','블라우스'); c('티셔츠,티,반팔,반팔티,t-shirt,t shirt,tshirt,tee','t-shirt','티셔츠,긴소매,반소매'); c('긴팔,긴소매,긴팔티,long sleeve','long sleeve','긴소매')
c('맨투맨,스웨트셔츠,스웻셔츠,sweatshirt','sweatshirt','맨투맨'); c('후드,후드티,후디,hoodie,hooded','hoodie','후드'); c('폴로,카라티,피케,polo,rugby shirt','polo,rugby',''); c('나시,민소매,탱크탑,끈나시,캐미솔,tank,sleeveless,cami,camisole','tank,cami','민소매'); c('상의,윗옷,탑,top','top','상의')
c('바지,팬츠,trousers,pants,trouser','trousers,jeans,shorts,sweatpants','하의,팬츠,슬랙스,와이드 팬츠,조거,반바지,데님'); c('슬랙스,정장 바지,slacks,dress pants','tailored trousers','슬랙스'); c('청바지,데님 팬츠,데님 바지,진,jeans,jean,denim pants','jeans','데님,스트레이트,와이드 데님'); c('데님,청,denim','denim,jeans','데님,데님 재킷')
c('반바지,쇼츠,숏팬츠,shorts','shorts','반바지'); c('추리닝,츄리닝,트레이닝,트레이닝 바지,조거,조거 팬츠,sweatpants,joggers,jogger,track pants','sweatpants','조거'); c('레깅스,leggings','leggings','')
c('스커트,치마,skirt','skirt,kilt','스커트,롱 스커트'); c('원피스,드레스,dress','dress','원피스,원피스·점프슈트'); c('미니스커트,미니 스커트,미니 치마,mini skirt','mini skirt','미니 스커트'); c('미디,midi','midi','미디'); c('미니,mini','mini','미니')
c('신발,슈즈,shoes,shoe','','신발'); c('부츠,boots,boot','boots','부츠,앵클 부츠,롱 부츠'); c('첼시,첼시 부츠,chelsea','chelsea',''); c('로퍼,loafers,loafer','loafer,moccasins','로퍼'); c('구두,dress shoes','loafer,heeled','구두·로퍼,펌프스'); c('힐,하이힐,펌프스,heels,heel,pumps','heeled','펌프스'); c('뮬,mules,mule','mule,mules','뮬')
c('샌들,sandals,sandal','sandal,slides','샌들·슬리퍼'); c('슬리퍼,쪼리,slippers,slides,slide','slides,slide,slipper','슬리퍼'); c('플랫,플랫슈즈,발레리나,ballet flats,flats','flats,ballerina',''); c('운동화,스니커즈,sneakers,sneaker,trainers','sneakers,trainers','스니커즈')
c('가방,백,bag,bags','bag,tote,cabas','가방'); c('숄더백,숄더 백,shoulder bag','shoulder','숄더백'); c('크로스백,메신저백,messenger bag,crossbody','messenger','크로스백'); c('토트백,토트,에코백,쇼퍼백,tote,shopper','tote,cabas','토트,토트백')
c('목도리,머플러,스카프,scarf,muffler','scarf','머플러,스카프,머플러·스카프'); c('모자,hat','hat,cap,beanie','모자,비니,볼캡'); c('비니,beanie','beanie','비니'); c('볼캡,야구 모자,캡,cap,baseball cap','cap','볼캡'); c('잡화,악세사리,액세서리,accessories','','패션잡화')
c('가죽,레더,leather','leather','레더 재킷'); c('스웨이드,세무,suede','suede',''); c('실크,silk','silk',''); c('울,모직,양모,wool,woollen,woolen','wool,woollen,woolen',''); c('면,코튼,cotton','cotton',''); c('린넨,마,linen','linen',''); c('캐시미어,cashmere','cashmere',''); c('코듀로이,골덴,corduroy','corduroy',''); c('캔버스,canvas','canvas',''); c('레이스,lace','lace',''); c('트위드,tweed','tweed',''); c('나일론,nylon','nylon','')
c('줄무늬,스트라이프,단가라,striped,stripe,stripes','striped,breton',''); c('체크,체크무늬,격자,plaid,check,checked,checkered,tartan','plaid,checkered,kilt',''); c('꽃무늬,플로럴,floral,flower','floral',''); c('아가일,argyle','argyle',''); c('페어아일,fairisle,fair isle','fairisle',''); c('프린트,print,printed','print,printed',''); c('꽈배기,케이블,cable','cable','')
c('오버핏,오버사이즈,루즈핏,oversized,oversize','oversized',''); c('크롭,cropped,crop','cropped,shrunken','크롭 재킷'); c('롱,긴,long,longline','long,longline','롱,롱 부츠'); c('와이드,통바지,wide','wide','와이드 팬츠,와이드 데님'); c('슬림,slim','slim,fitted',''); c('주름,플리츠,pleated','pleated,pleat',''); c('브이넥,v넥,v-neck,v neck','v-neck',''); c('턱시도,tuxedo','tuxedo',''); c('작업복,워크웨어,workwear','workwear',''); c('정장,수트,suit,formal','tailored,formal,tuxedo','블레이저,슬랙스')
c('검정,검은,검은색,검정색,까만,블랙,black','','','BLACK'); c('흰,흰색,하얀,하얀색,화이트,white','','','WHITE'); c('회색,그레이,쥐색,grey,gray','','','GRAY'); c('차콜,charcoal','','','@charcoal'); c('남색,네이비,navy,곤색','','','NAVY'); c('파란,파란색,파랑,블루,blue','','','BLUE'); c('하늘색,스카이블루,sky blue,light blue','','','@powder blue,@misty blue,@cornflower blue')
c('빨간,빨간색,빨강,레드,red','','','RED'); c('버건디,와인색,와인,burgundy,wine','','','@burgundy'); c('분홍,분홍색,핑크,pink','','','PINK'); c('노란,노란색,노랑,옐로우,yellow','','','YELLOW'); c('주황,주황색,오렌지,orange','','','ORANGE'); c('초록,초록색,녹색,그린,green','','','GREEN'); c('민트,mint','','','@mint'); c('보라,보라색,퍼플,purple','','','PURPLE')
c('갈색,브라운,밤색,brown','','','BROWN'); c('카멜,camel,tan','','','@tan,@camel'); c('베이지,beige','','','BEIGE'); c('아이보리,크림,크림색,ivory,cream,ecru','','','@ivory,@ecru,@cream,@off white'); c('카키,khaki,olive,올리브','','','KHAKI')
G={'MALE':'남성,남자,남,남성용,남자용,men,mens,men’s,man,male,gentleman','FEMALE':'여성,여자,여,여성용,여자용,women,womens,women’s,woman,ladies,lady,female'}
STOP='the,a,an,for,with,in,of,and,옷,상품,제품,추천,색,색상,용,좀,있는,의'.split(',')
W={}; 
for i,(ws,*_) in enumerate(C):
    for w in ws: W.setdefault(sq(w),[]).append(i)
GW={sq(w):g for g,v in G.items() for w in v.split(',')}; ST={sq(w) for w in STOP}
KNOWN=set(W)|set(GW)|ST
def words(q):
    raw=[w for w in re.split(r'[\s,/·+&]+',N(q)) if w]; out=[]; i=0
    while i<len(raw):
        for j in range(min(len(raw),i+3),i,-1):
            w=sq(''.join(raw[i:j]))
            k=next((x for x in (w,w[:-1] if w.endswith('s') and w.isascii() else w,w[:-2] if w.endswith('es') else w) if x in KNOWN),None)
            if k: out.append(k); i=j; break
        else:
            w=sq(raw[i]); i+=1; k=0; rest=''
            while k<len(w):   # 한글을 붙여 쓴 것: 아는 말 가운데 가장 긴 것부터
                for e in range(len(w),k,-1):
                    if w[k:e] in KNOWN and not w[k:e].isascii() and (e-k>1 or k==0 or e==len(w)): out+= [rest] if rest else []; rest=''; out.append(w[k:e]); k=e; break
                else: rest+=w[k]; k+=1
            if rest: out.append(rest)
    return out
BIG={}
def inname(nm,w): return re.search(r"(?<![a-z\-])"+re.escape(w)+r"(?:s|es)?(?![a-z\-])",nm) is not None
def catset(p):
    s=set()
    for ko,en in p['cats']:
        s.add(ko); 
        for k in ('Skirt','Dress'):
            if en.endswith(k): s.add(ko+(' 스커트' if k=='Skirt' else ' 원피스'))
    return s
def hit(p,w):
    nm=N(p['nm']); best=0; big=p['cats'][1][0] if len(p['cats'])>1 else p['cats'][0][0]
    if w not in W: return 3 if (inname(nm,w) if w.isascii() else w in sq(nm)) and len(w)>1 else 0
    for i in W[w]:
        _,ns,cs,fs=C[i]
        # 종류를 말하는 낱말은 대분류가 맞을 때만 이름으로 찾는다: "셔츠"에 셔츠 원피스, "로퍼"에 로퍼 백이 나오지 않게
        if any(inname(nm,x) for x in ns) and (not cs or not BIG.get(i) or big in BIG[i]): best=max(best,3)
        if set(cs)&catset(p): best=max(best,3 if cs[0] in catset(p) else 2)
        for f in fs:
            for col in p['cols']:
                t=N(col[0])
                if f==col[3] or (f[0]=='@' and f[1:] in t): best=max(best,3)
                elif f[0]!='@' and any(x.isascii() and re.search(r'\b'+re.escape(N(x))+r'\b',t) for x in C[i][0]): best=max(best,2)
        if fs and any(x.isascii() and inname(nm,N(x)) for x in C[i][0]): best=max(best,2)
    return best
jamo=lambda s:unicodedata.normalize('NFD',s)
def dist(a,b):
    if abs(len(a)-len(b))>2: return 9
    p=list(range(len(b)+1)); pp=None
    for i,x in enumerate(a,1):
        r=[i]
        for j,y in enumerate(b,1):
            v=min(p[j]+1,r[j-1]+1,p[j-1]+(x!=y))
            if pp and i>1 and j>1 and x==b[j-2] and a[i-2]==y: v=min(v,pp[j-2]+1)
            r.append(v)
        pp,p=p,r
    return p[-1]
V=[(w,jamo(w)) for w in W if len(w)>1]
def near(w):
    j=jamo(w); r=sorted((dist(j,v),abs(len(j)-len(v)),x) for x,v in V if v[0]==j[0])
    return r[0][2] if r and len(j)>=5 and r[0][0]<=(1 if len(j)<8 else 2) else None
def search(P,q):
    """돌려주는 것: 상품(순서대로), 0건일 때 권하는 말"""
    m=re.fullmatch(r'mw\d{2}[a-z]{4}\d{3}',sq(q))
    if m: return [p for p in P if p['no'].lower()==m[0]],None
    if not BIG:
        L={}
        for p in P:
            for k in catset(p): L.setdefault(k,set()).add(p['cats'][1][0])
        for i,(_,_,cs,_) in enumerate(C): BIG[i]=set().union(*(L.get(k,set()) for k in cs)) if cs else set()
    ws=words(q); g={GW[w] for w in ws if w in GW}; t=[w for w in ws if w not in GW and w not in ST]
    if not t and not g: return [],None
    out=[]
    for p in P:
        if p['status']!='ON_SALE' or p['shown']!='Y' or (len(g)==1 and p['g'] not in g): continue
        h=[hit(p,w) for w in t]
        if all(h): out.append((-sum(h),-p['id'],p))
    out=[x[2] for x in sorted(out,key=lambda x:x[:2])]
    if out: return out,None
    fix=[(near(w) or w) if w not in W else w for w in t]
    return [],(' '.join([*(w for w in ws if w in GW),*fix]) if fix!=t else None)
