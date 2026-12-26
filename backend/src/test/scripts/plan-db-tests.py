"""DB 시험을 정확한 전체 클래스 이름으로 나눈다. 저장소 루트에서 실행."""
import os
from pathlib import Path


def plan(root, requested, shard, shard_count=8):
    files = sorted(root.rglob('*Test.java'), key=lambda p: (p.name, str(p)))
    classes = [(p.stem, '.'.join(p.relative_to(root).with_suffix('').parts)) for p in files]
    if requested == 'all':
        if not 1 <= shard_count or not 0 <= shard < shard_count:
            raise ValueError('SHARD는 0 이상 SHARD_COUNT 미만이어야 합니다')
        return [full for i, (_, full) in enumerate(classes, 1) if i % shard_count == shard]
    chosen = []
    for name in requested.split():
        matches = [full for short, full in classes if name in (short, full)]
        if not matches:
            raise ValueError('없는 시험 클래스: ' + name)
        chosen.extend(matches)
    if not chosen:
        raise ValueError('시험 클래스가 비어 있습니다')
    return list(dict.fromkeys(chosen))


if __name__ == '__main__':
    try:
        print('\n'.join(plan(Path('backend/src/test/java'), os.environ['TESTS'], int(os.environ['SHARD']), int(os.environ.get('SHARD_COUNT', '8')))))
    except (KeyError, ValueError) as error:
        raise SystemExit(str(error)) from error
