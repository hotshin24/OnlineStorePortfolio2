#!/usr/bin/env python3
"""DB 복사본의 크기와 마지막 복원 시험 결과를 관제가 읽을 JSON 하나로: status.py <보관 폴더> <출력.json>
파일만 읽는다. Docker와 DB를 부르지 않고 아무것도 지우지 않는다. 뜻은 docs/아키텍처고도화/저장용량_관제_과제.md 8장"""
import glob, json, os, sys, time


def iso(t): return time.strftime('%Y-%m-%dT%H:%M:%S+09:00', time.gmtime(t + 9 * 3600))


def restore(f):
    """복원 시험의 기록. 되살아났는가(result)와 그 안의 자료에서 찾은 것(ledgerMismatchRows)을 나눈다"""
    if not os.path.isfile(f): return dict(result='NOT_VERIFIED')
    try:
        d = json.load(open(f, encoding='utf-8')); bad = len(d['기동오류']) + len(d['읽기오류표']) + len(d['고아'])
        return dict(result='FAILED' if bad else 'PASSED', testedAt=iso(os.path.getmtime(f)), tableCnt=d['표'], rowCnt=d['행수합'], foreignKeyCnt=d['FK'], startErrorCnt=len(d['기동오류']), unreadableTableCnt=len(d['읽기오류표']),
                    orphanForeignKeyCnt=len(d['고아']), ledgerMismatchRows=d['재고≠원장'] if isinstance(d['재고≠원장'], int) else None, seconds=d['총초'])
    except (KeyError, TypeError, ValueError): return dict(result='UNREADABLE', testedAt=iso(os.path.getmtime(f)))


def status(d):
    if not os.path.isdir(d): return dict(version=1, collectedAt=iso(time.time()), available=False, copies=[])      # 외장이 빠짐. "백업 0개"와 다르다
    name = lambda f: os.path.basename(f)[:-4]; ok = lambda f: not os.path.basename(f).startswith('._')
    return dict(version=1, collectedAt=iso(time.time()), available=True, unfinishedCnt=sum(map(ok, glob.glob(glob.escape(d) + '/*.tar.part'))),
                copies=[dict(name=name(f), copiedAt=iso(os.path.getmtime(f)), bytes=os.path.getsize(f), checksumSaved=os.path.isfile(f + '.sha256'), restore=restore(f'{d}/verify_{name(f)}.json')) for f in sorted(glob.glob(glob.escape(d) + '/*.tar')) if ok(f)])


if __name__ == '__main__':
    out = sys.argv[2]; tmp = out + '.part'; json.dump(status(sys.argv[1]), open(tmp, 'w', encoding='utf-8'), ensure_ascii=False, indent=1); os.replace(tmp, out)      # 읽는 쪽이 반만 쓰인 파일을 보지 않게
