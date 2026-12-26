"""승인 전 발표용 실행 명세만 출력. DB/네트워크 접근 없음."""
import datetime as dt
import importlib.util
import json
from pathlib import Path


def manifest():
    spec = importlib.util.spec_from_file_location('expo_draft', Path(__file__).with_name('expo_draft.py'))
    draft = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(draft)
    rows = []
    for index, count in enumerate([2400, 2000, 2000, 2000, 2000, 2000, 2596]):
        day = {'day': str(dt.date(2026, 12, 20) + dt.timedelta(days=index)), 'orders': count}
        for sequence in range(day['orders']):
            rows.append(dict(day=day['day'], sequence=sequence,
                             key=draft.request_key(day['day'], sequence).replace(':', '_'),
                             outcome='CANCELED' if sequence % 20 == 0 else
                             'RETURNED' if sequence % 20 == 1 else 'DELIVERED'))
    return rows


if __name__ == '__main__':
    print(json.dumps(manifest(), ensure_ascii=False, indent=2))
