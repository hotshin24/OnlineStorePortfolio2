# 자기 작업 트리로 들어가고, 아니면 멈춘다: . here.sh <작업 트리> [가지]   (zsh, bash)
# 폴더가 없거나 공용 폴더이거나 가지가 다르면 뒤 명령이 돌지 않게 셸을 끝낸다
_w="$1"; _b="$2"
cd "$_w" 2>/dev/null || { echo "멈춤: 폴더가 없음 $_w" >&2; exit 1; }
_t=$(git rev-parse --show-toplevel 2>/dev/null) || { echo "멈춤: git 작업 트리가 아님" >&2; exit 1; }
[ "$_t" = "/Volumes/Extreme SSD/fastcampus/OnlineStorePortfolio2" ] && { echo "멈춤: 공용 폴더에서는 하지 않음" >&2; exit 1; }
if [ -n "$_b" ] && [ "$(git branch --show-current)" != "$_b" ]; then echo "멈춤: 가지가 $(git branch --show-current) (바란 것 $_b)" >&2; exit 1; fi
echo "여기: $_t ($(git branch --show-current || true))"
