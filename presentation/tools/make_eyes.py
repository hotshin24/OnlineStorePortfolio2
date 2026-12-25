"""오프닝 그림: 옷 사진 한 장을 네 가지 눈으로 바꾼다.
쓰는 법: python3 make_eyes.py <사진> <나갈 폴더> <저장소 루트> [왼,위,오른 (0~1)]   (Pillow, numpy가 있어야 함)
자를 자리를 주지 않으면 가운데를 16:9로 자른다.
나오는 것: eye_photo, eye_data(테이블 이름으로 짠 옷), eye_net(점과 선), eye_diff(고친 줄). 사진에서 나온 그림이라 저장소에 올리지 않는다.
"""
import glob, random, re, subprocess, sys
import numpy as np
from PIL import Image, ImageDraw, ImageEnhance, ImageFilter, ImageFont

args = sys.argv[1:]
src, out, root = args[:3]
W, H = 1920, 1080
im = Image.open(src).convert('RGB')
w, h = im.size
if len(args) > 3:   # 옷이 화면을 채우게 자를 자리
    a, b, c = map(float, args[3].split(','))
    x0, y0, x1 = a * w, b * h, c * w
else:
    cw_ = min(w, h * W / H)
    x0, x1 = (w - cw_) / 2, (w + cw_) / 2
    y0 = (h - cw_ * H / W) / 2
ch = (x1 - x0) * H / W
photo = im.crop((int(x0), int(y0), int(x1), int(min(h, y0 + ch)))).resize((W, H), Image.LANCZOS).filter(ImageFilter.UnsharpMask(3, 90, 2))
photo.save(f'{out}/eye_photo.jpg', quality=90)
rgb = np.asarray(photo.filter(ImageFilter.GaussianBlur(3)), dtype=float)
lum = rgb @ [0.3, 0.59, 0.11] / 255
lo, hi = np.percentile(lum, (2, 98))
if hi < .72:   # 옷감만 있는 사진은 밝기의 차이가 작아 늘린다
    k_ = np.clip((lum - lo) / (hi - lo), 0, 1) * .85
    rgb = np.clip(rgb * (k_ / np.maximum(lum, .02))[..., None], 0, 255)
    lum = k_
random.seed(7)

# 02 시스템의 눈: DB의 테이블 이름을 이어 쓴 글자로 옷을 짠다
names = sorted({n for f in glob.glob(f'{root}/db/migration/V*.sql') for n in re.findall(r'CREATE TABLE (\w+)', open(f, encoding='utf-8').read())})
random.shuffle(names)
text = ' '.join(names)
font = ImageFont.truetype('/System/Library/Fonts/Menlo.ttc', 17, index=1)
cw, rh = font.getlength('A'), 19
data = Image.new('RGB', (W, H), '#171412')
d = ImageDraw.Draw(data)
k = 0
for r in range(H // rh + 1):
    for c in range(int(W / cw) + 1):
        X, Y = min(W - 1, int((c + .5) * cw)), min(H - 1, int((r + .5) * rh))
        p = rgb[Y, X]
        bg = lum[Y, X] > .72 and p.max() - p.min() < 34
        col = tuple(int(min(255, 26 + v * .16 if bg else 44 + v * 2.1)) for v in p)
        d.text((c * cw, r * rh), text[k % len(text)], font=font, fill=col)
        k += 1
data.save(f'{out}/eye_data.jpg', quality=88)

# 03 AI의 눈: 어두운 곳일수록 촘촘한 점, 가까운 점끼리 이은 선
S = 2
net = Image.new('RGB', (W * S, H * S), '#ffff99')
d = ImageDraw.Draw(net)
pts, cell = [], 8
grid = {}
for _ in range(260000):
    x, y = random.uniform(0, W), random.uniform(0, H)
    L = lum[int(y), int(x)]
    gap = 7 + 46 * max(0, L - .08) ** 1.15
    g = (int(x // cell), int(y // cell)); n = int(gap // cell) + 1
    if any((x - a) ** 2 + (y - b) ** 2 < gap * gap for i in range(g[0] - n, g[0] + n + 1) for j in range(g[1] - n, g[1] + n + 1) for a, b in grid.get((i, j), ())):
        continue
    grid.setdefault(g, []).append((x, y)); pts.append((x, y, gap))
P = np.array(pts)
for x, y, gap in pts:
    q = (P[:, 0] - x) ** 2 + (P[:, 1] - y) ** 2
    for j in np.argsort(q)[1:4]:
        d.line((x * S, y * S, P[j, 0] * S, P[j, 1] * S), fill='#252525', width=2 if gap < 16 else 1)
for x, y, gap in pts:
    r = 2.6 if gap < 14 else 1.9
    p = rgb[int(y), int(x)]
    red = p[0] > 120 and p[0] - p[2] > 80 and p[0] - p[1] > 60
    d.ellipse(((x - r) * S, (y - r) * S, (x + r) * S, (y + r) * S), fill='#cd0000' if red else '#000000')
net.resize((W, H), Image.LANCZOS).save(f'{out}/eye_net.png')

# 04 만드는 과정의 눈: 지운 줄과 더한 줄
diff = Image.new('RGB', (W, H), '#f3ede3')
d = ImageDraw.Draw(diff)
rh = 13
for r in range(H // rh + 1):
    Y = min(H - 1, int((r + .5) * rh)); x = 0
    kind = random.choices('=+-', (5, 4, 2))[0]
    while x < W:
        n = random.randint(16, 74)
        L = lum[Y, x:min(W, x + n)].mean()
        if L < .62 and min(W, x + n) - 5 > x:
            t = 1 - L / .62
            base = {'=': (37, 37, 37), '+': (0, 112, 84), '-': (205, 0, 0)}[kind]
            mix = .30 + .70 * t
            d.rounded_rectangle((x, r * rh + 2, min(W, x + n) - 5, (r + 1) * rh - 2), 3, fill=tuple(int(243 + (b - 243) * mix) for b in base))
        x += n
diff.save(f'{out}/eye_diff.png')

# 04를 여는 그림: 날마다 남긴 커밋 제목을 차례로 이어 쓴 글자로 옷을 짠다. 커밋이 있는 하루가 같은 줄 수를 가진다
log = subprocess.run(['git', '-C', root, 'log', 'origin/main', '--no-merges', '--reverse', '--date=format:%m.%d', '--format=%ad\t%s'], capture_output=True, text=True, check=True).stdout
days = {}
for line in log.splitlines():
    day, title = line.split('\t', 1); title = re.sub(r'\(?(\w+ ?계정|nif|hotshin24|wyffashion|ddh096200|bellashoes24|reviewelio24|choineiu24)[^\s,)]*\)?', '', title); days.setdefault(day, []).append(title)
rows = max(1, round(H / len(days) / 17)); rh = H / len(days) / rows
kr = ImageFont.truetype('/System/Library/Fonts/AppleSDGothicNeo.ttc', int(rh * .94), index=6)
lapse = Image.new('RGB', (W, H), '#f3ede3'); d = ImageDraw.Draw(lapse)
for i, titles in enumerate(days.values()):
    text = '  '.join(titles); k = 0
    for r in range(rows):
        x, y = 0, (i * rows + r) * rh
        while x < W:
            c = text[k % len(text)]; k += 1; L = lum[min(H - 1, int(y + rh / 2)), min(W - 1, int(x + 6))]; p = rgb[min(H - 1, int(y + rh / 2)), min(W - 1, int(x + 6))]
            a = min(1, max(.10, 1.55 - L * 1.75)); d.text((x, y), c, font=kr, fill=tuple(int(243 + (v * .8 - 243) * a) for v in p)); x += kr.getlength(c)
lapse.save(f'{out}/eye_lapse.jpg', quality=90)
open(f'{out}/lapse.js', 'w').write('window.LAPSE = ' + repr(list(days)).replace("'", '"') + ';\n')
print(len(names), '테이블 이름,', len(pts), '점')
