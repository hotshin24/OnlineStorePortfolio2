"""데모 카드 이미지 고르기·자르기 (구현 IM-364 A, IM-365 A). demo_sql.py가 불러 쓴다.
제품 컷 = 배경과 다른 부분이 좌우 테두리에 닿지 않고 위 9% 아래·아래 91% 위 안에 있는 사진 (시안 사진은 모델 전신이 위 4~5%부터 아래 92~93%까지, 확대 컷은 테두리에 닿음)."""
from PIL import Image, ImageChops, ImageFilter

# 대분류별 모델 컷 자르기: (가운데 x 비율, 위 y 비율, 한 변 / 너비). 위 y가 None이면 아래쪽에 붙임
CROP = {'OUTER': (.5, .08, .66), 'TOP': (.5, .10, .62), 'DRESS': (.5, .16, .72), 'BOTTOM': (.5, .47, .62),
        'SHOES': (.5, None, .42), 'BAG': (.5, .30, .70), 'ACC': (.5, .02, .62)}


def content_box(path):
    """배경(모서리 색)과 다른 부분의 범위 (x0, y0, x1, y1), 사진 크기"""
    im = Image.open(path).convert('L')
    w, h = im.size
    bg = sorted(im.getpixel(p) for p in [(2, 2), (w - 3, 2), (2, h - 3), (w - 3, h - 3)])[1]
    diff = ImageChops.difference(im, Image.new('L', im.size, bg)).point(lambda v: 255 if v > 28 else 0).filter(ImageFilter.MinFilter(5))
    return diff.getbbox(), (w, h)


def is_product(path):
    b, (w, h) = content_box(path)
    if not b: return False
    return b[0] > w * 0.015 and b[2] < w * 0.985 and b[1] >= h * 0.09 and b[3] <= h * 0.91


def product_cut(paths, large):
    """마우스를 올렸을 때 보일 제품 컷 하나. 옷·신발·액세서리는 마지막 후보(시안 사진은 제품 컷이 끝), 가방은 첫 사진(썸네일 원본) 다음 후보.
    시안에 제품 컷이 없는 상품(뒷모습·확대 컷만 있음)은 두 번째 사진(다른 각도 전신)"""
    cand = [p for p in paths if is_product(p) and p != paths[0]] or [p for p in paths if is_product(p)]
    if not cand: return paths[1] if len(paths) > 1 else paths[0]
    return cand[0] if large == 'BAG' else cand[-1]


def thumb_box(path, large):
    """정사각형 썸네일 자르기 영역. 첫 사진이 제품 컷이면 그 범위를 가운데로, 아니면 대분류별 영역"""
    b, (w, h) = content_box(path)
    if is_product(path):
        s = int(min(max(b[2] - b[0], b[3] - b[1]) * 1.18, w, h))
        cx, cy = (b[0] + b[2]) / 2, (b[1] + b[3]) / 2
        x, y = int(min(max(cx - s / 2, 0), w - s)), int(min(max(cy - s / 2, 0), h - s))
        return (x, y, x + s, y + s)
    cx, top, side = CROP[large]
    s = int(w * side)
    y = int(h * top) if top is not None else int(h * 0.985) - s
    x = int(w * cx - s / 2)
    y = min(max(y, 0), h - s)
    return (x, y, x + s, y + s)


def make_thumb(src, dst, large, size=750):
    im = Image.open(src).convert('RGB')
    im.crop(thumb_box(src, large)).resize((size, size), Image.LANCZOS).save(dst, 'WEBP', quality=86)
