#!/bin/sh
# 누르는 것, 글자 크기, 화면 밖 글자, 인터넷 주소를 네 가지 화면 크기와 세 판으로 본다. sh tools/check.sh
D=$(cd "$(dirname "$0")/.." && pwd); T=$(mktemp -d)
cp "$D"/*.html "$D"/*.js "$D"/*.css "$D"/tools/check.js "$T"; ln -s "$D/fonts" "$T/fonts"; ln -s "$(cd "$D/media" && pwd -P)" "$T/media"
sed 's#</body>#<script src="check.js"></script></body>#' "$D/index.html" > "$T/index.html"
for v in 30 18 8; do for s in 1920,1080 1440,900 1280,720 1024,768; do
  echo "== $v $s"
  "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome" --headless=new --disable-gpu --user-data-dir="$T/p" --window-size=$s --virtual-time-budget=60000 --dump-dom "file://$T/index.html?$v" 2>/dev/null | sed -n '/id="result"/,/<\/pre>/p' | sed 's/<[^>]*>//g'
done; done
rm -rf "$T"
echo "== 실제 관리자 화면과 같은 말인지"; git -C "$D" fetch -q origin s11-demo-ui:refs/remotes/origin/s11-demo-ui 2>/dev/null; node "$D/tools/words.js" 2>/dev/null
