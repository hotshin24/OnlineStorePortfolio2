#!/bin/sh
# 녹화, 사진, 시연 주소, 시험 결과, 인터넷이 하나도 없을 때도 끝까지 가는지. 뒷자리에서 작아 보일 글자도 적는다. sh tools/offline.sh [판]
D=$(cd "$(dirname "$0")/.." && pwd); T=$(mktemp -d)
cp "$D"/*.html "$D"/*.js "$D"/*.css "$D/tools/offline.js" "$T"; ln -s "$D/fonts" "$T/fonts"; mkdir "$T/media"
sed 's#</body>#<script src="offline.js"></script></body>#' "$D/index.html" > "$T/index.html"
perl -e 'alarm 150; exec @ARGV' "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome" --headless=new --disable-gpu --host-resolver-rules="MAP * ~NOTFOUND" --user-data-dir="$T/p" --window-size=1920,1080 --virtual-time-budget=60000 --dump-dom "file://$T/index.html?${1:-30}" 2>/dev/null | sed -n '/id="result"/,/<\/pre>/p' | sed 's/<[^>]*>//g'
rm -rf "$T"
