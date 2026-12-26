"""완료된 XML만 집계한다. XML 없는 클래스는 미확인(시작 후 중단 포함)이다."""
import sys
from pathlib import Path
import xml.etree.ElementTree as ET


def summarize(plan_path, result_dir):
    planned = set(Path(plan_path).read_text().split())
    outcomes = {}
    tests = failures = skipped = 0
    broken = []
    for path in sorted(Path(result_dir).glob('*.xml')):
        try:
            root = ET.parse(path).getroot()
            count = int(root.attrib['tests'])
            failed = int(root.get('failures', 0)) + int(root.get('errors', 0))
            skip = int(root.get('skipped', 0))
        except (ET.ParseError, KeyError, ValueError) as error:
            broken.append(f'{path.name}: {error}')
            continue
        tests += count
        failures += failed
        skipped += skip
        for case in root.iter('testcase'):
            name = case.get('classname', root.get('name', '')).split('$')[0]
            state = outcomes.setdefault(name, [0, 0, 0])
            state[0] += 1
            state[1] += case.find('failure') is not None or case.find('error') is not None
            state[2] += case.find('skipped') is not None
    seen = planned & outcomes.keys()
    failed_classes = {name for name in seen if outcomes[name][1]}
    passed_classes = {name for name in seen if not outcomes[name][1] and not outcomes[name][2]}
    print(f'클래스: 예정 {len(planned)}, 실행 확인(XML) {len(seen)}, 통과 {len(passed_classes)}, 실패 {len(failed_classes)}, 건너뜀 포함 {len(seen - failed_classes - passed_classes)}')
    print(f'미실행 여부 미확인(XML 없음·중도 종료 포함): {len(planned - seen)}')
    for name in sorted(planned - seen):
        print('미확인:', name)
    print(f'시험 사례(XML): 실행 {tests}, 통과 {tests - failures - skipped}, 실패 {failures}, 건너뜀 {skipped}')
    print('시험 사례 예정·미실행 수: 동적/매개변수 시험이 있어 사전 확정 불가')
    for message in broken:
        print('부분/손상 XML 집계 제외:', message)


if __name__ == '__main__':
    summarize(*sys.argv[1:])
