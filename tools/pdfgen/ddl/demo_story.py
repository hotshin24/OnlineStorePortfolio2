"""데모 상품 상세 이야기 콘텐츠 STORY_JSON (상품 PC-357 A, 구현 IM-438 A·IM-439 B·IM-441 A). demo_sql.py가 불러 쓴다.

대분류별 영문 문안 틀 + 상품 값(이름, 소재, 시안 설명)으로 49개 상품 모두 채운다. 고객 화면 글이라 영어.
디테일 포인트 사진은 그 상품 사진을 잘라 만들고(데모 썸네일 폴더), 핏 가이드·원단 사진은 시안에 없어
db/demo/generated/에 생성한 파일이 있을 때만 쓴다(없으면 화면이 자리 표시, 생성 요청 목록은 GENERATE_REQUESTS).
"""
import os, re
from PIL import Image, ImageFilter

import demo_crop as DC

GEN_DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', '..', 'db', 'demo', 'generated')

# 소재 계열: 원단 설명 사진(ABOUT PRODUCTION)과 KEY POINT FABRIC 문구
FABRIC = {
    'WOOL': ('Wool', 'Warm, soft-handle wool that keeps its shape', 'Soft wool with lasting warmth',
             'Woven from wool for natural warmth and a soft, dense handle. The fabric holds its structure through the day and recovers well between wears.'),
    'KNIT': ('Knit', 'Soft knit with natural stretch and warmth', 'A soft knit made to be lived in',
             'Knitted for a light, springy hand and natural stretch. The yarn traps warmth without bulk, so the piece layers easily under outerwear.'),
    'COTTON': ('Cotton', 'Breathable, easy-care everyday cotton', 'Breathable cotton for every day',
               'Cut from cotton that breathes and softens with every wash. A dependable fabric that keeps its colour and shape for daily wear.'),
    'DENIM': ('Denim', 'Rigid cotton denim that softens with wear', 'Denim that wears in, not out',
              'Woven cotton denim with a firm hand that relaxes and fades with wear, building a character that is unique to the person wearing it.'),
    'SILK': ('Silk', 'Fluid silk with a soft natural sheen', 'Silk with a quiet sheen',
             'Silk with a fluid drape and a soft lustre that catches the light. Lightweight and cool against the skin.'),
    'VISCOSE': ('Viscose', 'Fluid drape with a cool, smooth touch', 'A fluid drape with a cool touch',
                'A plant-based fibre with a smooth, cool touch and a fluid drape that moves with the body.'),
    'LEATHER': ('Leather', 'Supple leather that ages beautifully', 'Leather that ages with you',
                'Crafted from natural leather that is supple from the first wear and develops a rich patina over time.'),
}


def family(comp, name, path):
    c = (comp or '').lower()
    main = c.split('lining')[0]
    large, small = path.split('/')[0], path.split('/')[-1]
    if 'leather' in main and large in ('SHOES', 'BAG') or main.strip().startswith(('100% calf', 'main: 80% split', 'main: 100% calf', 'main: 80% full')):
        return 'LEATHER'
    if re.search(r'jean|denim', name, re.I) or 'DENIM' in path: return 'DENIM'
    if large == 'TOP' and re.search(r'knit|jumper|cardigan|sweater|pullover|vest', name + ' ' + small, re.I) and re.search(r'wool|mohair|alpaca|cashmere|yak', c):
        return 'KNIT'
    for key, words in (('WOOL', r'wool|mohair|alpaca|cashmere|yak'), ('SILK', r'\bsilk'), ('VISCOSE', r'viscose|modal|acetate'), ('LEATHER', r'leather'), ('COTTON', r'cotton')):
        if re.search(words, main): return key
    return 'COTTON'


# 핏 가이드 선택지: 대분류 → [(키, 표시 이름, 설명)] (옷은 공통코드 FIT 값의 뒤 단어와 같다)
FIT_OPTIONS = {
    'TOP': [('SLIM', 'Slim', 'Close to the body'), ('REGULAR', 'Regular', 'Classic, easy fit'), ('OVERSIZED', 'Oversized', 'Relaxed with extra room')],
    'BOTTOM': [('SLIM', 'Slim', 'Narrow through the leg'), ('REGULAR', 'Regular', 'Straight, classic leg'), ('WIDE', 'Wide', 'Loose with a wide leg')],
    'SHOES': [('SNUG', 'Snug', 'Size up for thick socks'), ('TRUE', 'True to size', 'Take your usual size'), ('ROOMY', 'Roomy', 'Size down for a closer fit')],
    'BAG': [('MINI', 'Mini', 'Phone, cards and keys'), ('MEDIUM', 'Medium', 'Daily essentials'), ('LARGE', 'Large', 'Room for a laptop')],
    'ACC': [('FITTED', 'Fitted', 'Sits close'), ('REGULAR', 'Regular', 'Comfortable everyday fit'), ('RELAXED', 'Relaxed', 'Loose and easy')],
}
FIT_GROUP = {'OUTER': 'TOP', 'TOP': 'TOP', 'DRESS': 'TOP', 'BOTTOM': 'BOTTOM', 'SHOES': 'SHOES', 'BAG': 'BAG', 'ACC': 'ACC'}


def fit_choice(large, name):
    g = FIT_GROUP[large]
    n = name.lower()
    if g == 'TOP':
        return 'OVERSIZED' if re.search(r'oversi|wide|boxy|relaxed|loose|drop', n) else ('SLIM' if re.search(r'slim|fitted|rib|tie waist', n) else 'REGULAR')
    if g == 'BOTTOM':
        return 'WIDE' if re.search(r'wide|flare|loose|baggy|fold|twisted|workwear', n) else ('SLIM' if re.search(r'slim|skinny|tapered', n) else 'REGULAR')
    if g == 'SHOES': return 'TRUE'
    if g == 'BAG': return 'MINI' if re.search(r'mini|small|pouch|clutch', n) else ('LARGE' if re.search(r'tote|large|shopper', n) else 'MEDIUM')
    return 'REGULAR'


def fit_cd(large, key):
    """상품 콘텐츠 FIT_CD (공통코드 FIT, 상의·하의 계열만)"""
    g = FIT_GROUP[large]
    return f'{g}_{key}' if g in ('TOP', 'BOTTOM') else None


FIT_TEXT = {
    ('TOP', 'SLIM'): 'Close-fitting cut that sits neatly on the body', ('TOP', 'REGULAR'): 'Classic cut with room to layer',
    ('TOP', 'OVERSIZED'): 'Relaxed, roomy cut with dropped shoulders', ('BOTTOM', 'SLIM'): 'Narrow leg that tapers to the hem',
    ('BOTTOM', 'REGULAR'): 'Straight leg with a classic rise', ('BOTTOM', 'WIDE'): 'Loose, wide leg that falls freely',
    ('SHOES', 'TRUE'): 'True to size with a comfortable footbed', ('BAG', 'MINI'): 'Compact size for the essentials',
    ('BAG', 'MEDIUM'): 'Everyday size that fits the essentials', ('BAG', 'LARGE'): 'Generous size for work and travel',
    ('ACC', 'REGULAR'): 'Easy, comfortable everyday fit',
}

# 디테일 포인트: 대분류 → 자를 세로 위치 3곳의 (제목, 설명)
POINTS = {
    'OUTER': [('Collar', 'A structured collar that keeps its shape, worn open or fastened to the top.'),
              ('Buttons', 'Clean front closure with tonal buttons for a refined, minimal look.'),
              ('Pockets', 'Roomy flap pockets placed for an easy reach.')],
    'TOP': [('Neckline', 'A neatly finished neckline that holds its shape wash after wash.'),
            ('Texture', 'The fabric is the focus: an even surface with a soft, substantial handle.'),
            ('Cuffs & hem', 'Finished cuffs and hem for a clean line when tucked or worn loose.')],
    'DRESS': [('Neckline', 'A considered neckline that frames the collarbone.'),
              ('Waist', 'Shaped through the waist for an easy, flattering line.'),
              ('Hem', 'A fluid hem that moves with every step.')],
    'BOTTOM': [('Waistband', 'A comfortable waistband with a clean, flat finish.'),
               ('Pockets', 'Functional pockets placed for easy reach.'),
               ('Hem', 'A finished hem that breaks neatly over the shoe.')],
    'SHOES': [('Collar', 'A padded collar that hugs the ankle without rubbing.'),
              ('Upper', 'Carefully stitched upper with a smooth, even finish.'),
              ('Sole', 'A durable sole built for everyday wear.')],
    'BAG': [('Handle', 'A comfortable handle shaped to sit well in the hand or on the shoulder.'),
            ('Body', 'A structured body that keeps its shape when full or empty.'),
            ('Base', 'A reinforced base so the bag stands on its own.')],
    'ACC': [('Shape', 'A defined shape that stays put through the day.'),
            ('Material', 'Chosen materials with a pleasing texture up close.'),
            ('Finish', 'Clean edges and careful finishing in every detail.')],
}


# 대분류별 디테일 포인트 위치: 제품 컷 상품 범위 안의 (가운데 x 비율, 가운데 y 비율, 한 변 / 상품 폭) × 3.
# POINTS 제목 순서와 같다 (사용자 지시 "point 1, 2, 3 이미지는 뭐가 키포인트야? ... 다시 이미지 편집해")
FOCUS = {
    'OUTER': [(.50, .10, .42), (.50, .42, .30), (.27, .66, .30)],    # 옷깃, 앞여밈 단추, 주머니
    'TOP': [(.50, .08, .42), (.50, .45, .30), (.20, .90, .30)],      # 목선, 몸판 조직, 소매 끝·밑단
    'DRESS': [(.50, .07, .40), (.50, .36, .38), (.50, .92, .42)],    # 목선, 허리, 밑단
    'BOTTOM': [(.50, .06, .48), (.25, .22, .36), (.28, .93, .36)],   # 허리, 주머니, 밑단
    'SHOES': [(.50, .12, .80), (.50, .55, .80), (.50, .90, .80)],    # 발목 둘레, 갑피, 밑창 (한 짝의 범위 안, single_shoe_box)
    'BAG': [(.50, .12, .50), (.50, .52, .42), (.50, .90, .42)],      # 손잡이, 몸판·여밈, 바닥
    'ACC': [(.50, .25, .50), (.50, .55, .40), (.50, .85, .40)],      # 모양, 소재, 마감
}


def single_shoe_box(src, box):
    """두 짝이 나란히 놓인 신발 사진에서 왼쪽 한 짝의 범위: 상품 범위 안의 빈 세로 띠(배경만 있는 열)로 나눈다. 못 나누면 그대로"""
    from PIL import ImageChops
    x0, y0, x1, y1 = box
    im = Image.open(src).convert('L')
    w, h = im.size
    bg = sorted(im.getpixel(p) for p in [(2, 2), (w - 3, 2), (2, h - 3), (w - 3, h - 3)])[1]
    m = ImageChops.difference(im, Image.new('L', im.size, bg)).point(lambda v: 255 if v > 28 else 0).filter(ImageFilter.MinFilter(5))
    px = m.load()
    cols = [sum(1 for y in range(y0, y1, 2) if px[x, y]) for x in range(x0, x1)]
    mid = range(int(len(cols) * 0.3), int(len(cols) * 0.7))
    i = min(mid, key=lambda k: cols[k])  # 가운데 쪽에서 가장 얇은 세로 띠 (그림자로 이어져도 나뉨)
    if cols[i] > max(cols) * 0.35: return box
    cut = x0 + i
    sub = m.crop((x0, y0, cut, y1)).getbbox()
    if not sub: return box
    # 그림자까지 들어간 범위의 가운데 대신 신발이 몰린 열의 무게중심을 가운데로
    left = cols[:i]
    cx = x0 + sum(k * v for k, v in enumerate(left)) / max(sum(left), 1)
    half = (sub[2] - sub[0]) / 2
    return (int(cx - half), y0 + sub[1], int(cx + half), y0 + sub[3])


def detail_crops(src, thumb_dir, style_no, large, size=600):
    """제품 컷 한 장에서 대분류별 포인트 부위(FOCUS)를 정사각형으로 잘라 썸네일 폴더에 둔다 → 파일 이름 목록.
    화면은 한 줄에 3장(칸 약 250px)이라 한 변 약 180px 이상이면 늘어나 보이지 않는다"""
    (x0, y0, x1, y1), (w, h) = DC.content_box(src)
    if large == 'SHOES': x0, y0, x1, y1 = single_shoe_box(src, (x0, y0, x1, y1))
    im = Image.open(src).convert('RGB')
    bw, bh = x1 - x0, y1 - y0
    out = []
    for i, (fx, fy, fs) in enumerate(FOCUS[large]):
        s = int(min(max(bw * fs, 180), w, h))
        cx, cy = x0 + bw * fx, y0 + bh * fy
        x = int(min(max(cx - s / 2, 0), w - s)); y = int(min(max(cy - s / 2, 0), h - s))
        f = f'{style_no}_point{i + 1}.webp'
        im.crop((x, y, x + s, y + s)).resize((size, size), Image.LANCZOS).filter(ImageFilter.UnsharpMask(radius=1.2, percent=50, threshold=2)).save(
            os.path.join(thumb_dir, f), 'WEBP', quality=90)
        out.append(f)
    return out


NOTICE_COMMON = 'Colours may look slightly different depending on your screen settings.'
NOTICE_RETURN = 'Please return items unworn with all original tags and the hanger to be eligible for an exchange or refund.'
NOTICE = {
    'WOOL': 'Natural wool may pill slightly with wear; remove gently with a fabric comb.',
    'KNIT': 'Knitwear may pill slightly with wear and stretch when hung; store it folded.',
    'COTTON': 'Cotton may shrink slightly on the first wash; follow the care label.',
    'DENIM': 'Indigo dye may transfer to light fabrics when new; wash separately before first wear.',
    'SILK': 'Delicate fabric: dry clean only and keep away from perfume and deodorant.',
    'VISCOSE': 'Viscose can shrink if washed warm; hand wash cold or dry clean.',
    'LEATHER': 'Natural leather may show small marks and creases. These are part of its character, not defects.',
}
NOTICE_OUTER = 'Pocket openings and the back vent are tacked to keep their shape. Snip the threads gently before wearing.'


def story(large, name, path, comp, summary, gender, point_media_ids, production_media_id):
    fam = family(comp, name, path)
    key = fit_choice(large, name)
    g = FIT_GROUP[large]
    opts = []
    for k, label, note in FIT_OPTIONS[g]:
        rel = fit_image(large, gender, k)
        opts.append({'key': k, 'label': label, 'note': note, 'imageUrl': rel})
    fab_label, fab_key, prod_title, prod_body = FABRIC[fam]
    body = summary or f'The {name} is designed for everyday wear with a considered finish.'
    sents = re.split(r'(?<=\.) ', body)
    notices = [NOTICE[fam]] + ([NOTICE_OUTER] if large == 'OUTER' else []) + [NOTICE_COMMON, NOTICE_RETURN]
    return {
        'keyPoints': [{'type': 'FIT', 'title': 'FIT', 'text': FIT_TEXT.get((g, key), 'Easy, comfortable fit')},
                      {'type': 'FABRIC', 'title': 'FABRIC', 'text': fab_key}],
        'intro': {'title': f'{dict((k, l) for k, l, _ in FIT_OPTIONS[g])[key]} {fab_label.lower()} {name}' if g in ('TOP', 'BOTTOM') else f'The {name}, in {fab_label.lower()}',
                  'body': ' '.join(sents[:3])},
        'styleInfo': [],
        'fitGuide': {'options': opts, 'current': key},
        'detailPoints': [{'mediaId': mid, 'title': t, 'text': x} for mid, (t, x) in zip(point_media_ids, POINTS[large])],
        'production': {'mediaId': production_media_id, 'title': prod_title, 'body': prod_body + (f' Composition: {comp}.' if comp else '')},
        'notices': notices,
    }, fam, key


def fit_image(large, gender, key):
    """생성한 핏 가이드 사진 경로 (editorial/fit/…), 파일이 없으면 None"""
    f = fit_file(large, gender, key)
    return f'editorial/fit/{f}' if os.path.exists(os.path.join(GEN_DIR, 'fit', f)) else None


def fit_file(large, gender, key):
    if large in ('OUTER', 'TOP', 'BOTTOM'):
        return f'{large.lower()}_{"women" if gender == "FEMALE" else "men"}_{key.lower()}.webp'
    return f'{large.lower()}_{key.lower()}.webp'


def fabric_file(fam):
    return f'{fam.lower()}.webp'


def fabric_image(fam):
    """생성한 원단 사진 (generated/fabric/…), 파일이 없으면 None"""
    f = fabric_file(fam)
    return f'generated/fabric/{f}' if os.path.exists(os.path.join(GEN_DIR, 'fabric', f)) else None


def generate_requests():
    """생성 요청 목록: (저장 경로, 설명)"""
    req = []
    for large, genders in (('OUTER', ('men', 'women')), ('TOP', ('men', 'women')), ('BOTTOM', ('men', 'women')), ('DRESS', ('',)),
                           ('SHOES', ('',)), ('BAG', ('',)), ('ACC', ('',))):
        g = FIT_GROUP[large]
        for gd in genders:
            for k, label, note in FIT_OPTIONS[g]:
                gender = 'FEMALE' if gd == 'women' else 'MALE'
                req.append((f'fit/{fit_file(large, gender, k)}', f'{large} {gd} {label}: {note}'.replace('  ', ' ')))
    for fam in FABRIC:
        req.append((f'fabric/{fabric_file(fam)}', f'{fam} fabric close-up'))
    return req
