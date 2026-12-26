#!/usr/bin/env python3
"""격리 서버의 정상 API로 합성 자료 준비. 응답/자격은 로그에 쓰지 않는다."""
import base64
import http.cookiejar
import json
import os
import pathlib
import sys
import urllib.error
import urllib.parse
import urllib.request
import uuid


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        raise RuntimeError('리다이렉트 금지')


class Api:
    def __init__(self, base):
        self.base = base
        self.token = None
        self.cookie = None
        self.client = urllib.request.build_opener(NoRedirect(), urllib.request.ProxyHandler({}),
            urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))

    def call(self, method, path, body=None, multipart=False):
        if not path.startswith('/api/') or '?' in path or '#' in path or '..' in path:
            raise RuntimeError('API 경로 오류')
        headers = {'X-Sales-Channel': 'PC', 'Idempotency-Key': str(uuid.uuid4())}
        if self.token:
            headers['Authorization'] = 'Bearer ' + self.token
        if self.cookie:
            headers['Cookie'] = self.cookie
        data = None
        if multipart:
            boundary = 'fixture' + uuid.uuid4().hex
            data = b''
            for name, filename, kind, content in body:
                data += ('--' + boundary + '\r\nContent-Disposition: form-data; name="' + name + '"' +
                    ('; filename="' + filename + '"' if filename else '') + '\r\nContent-Type: ' + kind + '\r\n\r\n').encode() + content + b'\r\n'
            data += ('--' + boundary + '--\r\n').encode()
            headers['Content-Type'] = 'multipart/form-data; boundary=' + boundary
        elif body is not None:
            data = json.dumps(body).encode()
            headers['Content-Type'] = 'application/json'
        try:
            with self.client.open(urllib.request.Request(self.base + path, data=data, headers=headers, method=method), timeout=20) as r:
                raw = r.read()
                return json.loads(raw) if raw else None
        except urllib.error.HTTPError as e:
            raise RuntimeError('API 실패 HTTP ' + str(e.code)) from None
        except urllib.error.URLError:
            raise RuntimeError('API 연결 실패') from None


def gate(env):
    base = env['PREP_BASE_URL'].rstrip('/')
    u = urllib.parse.urlsplit(base)
    if (u.scheme != 'http' or u.hostname not in ('127.0.0.1', 'localhost') or u.port != 8401
            or u.path or u.query or u.fragment or u.username or u.password):
        raise RuntimeError('격리 로컬 8401만 허용')
    for key in ('PREP_ISOLATED_DB', 'PREP_EXTERNAL_BLOCKED'):
        if env.get(key) != 'YES':
            raise RuntimeError('격리/외부차단 확인 필요')
    for key in ('PREP_DB_RESTORE_POINT', 'PREP_FILES_RESTORE_POINT', 'PREP_SERVER_COMMIT', 'PREP_MEMBER_PASSWORD', 'PREP_SKU_ID', 'PREP_INQUIRY_TYPE'):
        if not env.get(key):
            raise RuntimeError('필수 환경 변수 누락: ' + key)
    int(env['PREP_SKU_ID'])
    return base


def member(api, password):
    tx = api.call('POST', '/api/members/identity-verifications', {'method': 'MOBILE_PHONE', 'purpose': 'JOIN'})['transactionNo']
    path = '/api/members/identity-verifications/' + urllib.parse.quote(tx, safe='')
    api.call('POST', path + '/demo-subject', {'subject': 'NEW_PERSON'})
    api.call('POST', path + '/complete')
    email = 'c36-' + uuid.uuid4().hex[:16] + '@monowave.test'
    required = {'TERMS_OF_SERVICE', 'PRIVACY_NOTICE', 'PRIVACY_USAGE_NOTICE'}
    names = list(sorted(required)) + ['ADVERTISING_SMS', 'ADVERTISING_EMAIL', 'ADVERTISING_PUSH', 'NIGHT_ADVERTISING',
        'MARKETING_PRIVACY_COLLECTION', 'BODY_INFORMATION', 'ADVERTISING_PLATFORM_SHARE', 'ANALYTICS_OVERSEAS_TRANSFER', 'REFUND_ACCOUNT_STORAGE']
    no = api.call('POST', '/api/members/signup', {'email': email, 'password': password, 'nickname': None,
        'consents': [{'item': x, 'agreed': x in required} for x in names]})['memberNo']
    api.token = api.call('POST', '/api/members/login', {'email': email, 'password': password, 'deviceIdentifier': str(uuid.uuid4())})['accessToken']
    return {'memberNo': no, 'email': email}


def order(api, sku, cancel=False):
    items = [{'skuId': sku, 'qty': 1}]
    quote = api.call('POST', '/api/members/orders/quote', {'orderEntryPath': 'CART', 'items': items})
    address = {'recipientNm': '시험고객', 'recipientPhone': '01012345678', 'postalCode': '06236',
        'roadAddr': '서울 강남구 테헤란로 152', 'lotNumberAddr': '서울 강남구 역삼동 737',
        'detailAddress': '시험 ' + uuid.uuid4().hex[:8], 'deliveryPlaceCd': 'DOOR',
        'entranceAccessMethodCd': 'FREE_ACCESS', 'legalDongCd': '1168010100'}
    no = api.call('POST', '/api/members/orders', {'orderEntryPath': 'CART', 'items': items, 'address': address,
        'expectedPaymentAmt': quote['paymentAmt'], 'appliedTermsVer': quote['appliedTermsVer']})['orderNo']
    p = api.call('POST', '/api/members/orders/' + no + '/payments', {'paymentMethodCd': 'CARD', 'easyPayProviderCd': None})
    api.call('POST', '/api/members/payments/' + p['paymentNo'] + '/confirm',
        {'paymentKey': 'DEMO-' + str(uuid.uuid4()), 'amount': p['requestAmt']})
    if cancel:
        api.call('POST', '/api/members/orders/' + no + '/cancel')
    return {'orderNo': no, 'paymentNo': p['paymentNo'], 'cancelRequested': cancel}


def save(path, manifest):
    # 처음에 배타 생성한 0600 파일만 덮어쓴다. 토큰·비밀번호·쿠키는 저장하지 않는다.
    with path.open('w', encoding='utf-8') as f:
        json.dump(manifest, f, ensure_ascii=False, indent=2)


def main():
    base = gate(os.environ)
    path = pathlib.Path(sys.argv[1])
    fd = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
    os.close(fd)
    manifest = {'schema': 'C36-025/1', 'runId': uuid.uuid4().hex, 'status': 'PREPARING',
        'serverCommit': os.environ['PREP_SERVER_COMMIT'], 'members': [], 'admins': [],
        'restore': {k: os.environ[k] for k in ('PREP_DB_RESTORE_POINT', 'PREP_FILES_RESTORE_POINT')},
        'blocked': ['guest', 'admin-login-activation', 'deposit-fixture', 'point-fixture', 'refund-completion-observation', 'C39-adapter']}
    save(path, manifest)
    try:
        for _ in range(2):
            api = Api(base)
            m = member(api, os.environ['PREP_MEMBER_PASSWORD'])
            manifest['members'].append(m)
            save(path, manifest)
            m['paidOrder'] = order(api, int(os.environ['PREP_SKU_ID']))
            save(path, manifest)
            m['refundOrder'] = order(api, int(os.environ['PREP_SKU_ID']), True)
            save(path, manifest)
            # 작은 합성 PNG. API가 허용하는 사진 형식인지 실제 실행 때 확인한다.
            png = base64.b64decode('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jRZkAAAAASUVORK5CYII=')
            inquiry = api.call('POST', '/api/members/me/inquiries', [
                ('inquiry', None, 'application/json', json.dumps({'type': os.environ['PREP_INQUIRY_TYPE'],
                    'title': '격리 시험 문의', 'body': '합성 자료 준비', 'orderNo': m['paidOrder']['orderNo']}).encode()),
                ('photos', 'fixture.png', 'image/png', png)], multipart=True)
            m['inquiryNo'] = inquiry['inquiryNo']
            m['attachmentIds'] = [x['attachmentId'] for msg in inquiry.get('messages', []) for x in msg.get('photos', [])]
            if not m['attachmentIds']:
                raise RuntimeError('첨부 번호 없음')
            save(path, manifest)
        # 역할·담당 범위 계약은 운영자가 options 응답에서 정한 JSON을 환경 변수로 공급한다.
        if os.environ.get('PREP_ADMIN_CREATE_BODIES'):
            api = Api(base)
            api.cookie = os.environ['PREP_ADMIN_COOKIE']
            for body in json.loads(os.environ['PREP_ADMIN_CREATE_BODIES']):
                created = api.call('POST', '/api/admin/admin-users', body)
                manifest['admins'].append({k: created[k] for k in ('adminUserId', 'loginId', 'adminUserRoleIds', 'adminUserScopeIds')})
                save(path, manifest)
        manifest['status'] = 'PARTIAL'
        save(path, manifest)
        print('정상 API 자료 준비 종료. 미연결 항목 있음. manifest는 비공개로 전달.')
        return 2
    except Exception:
        manifest['status'] = 'FAILED_RESTORE_REQUIRED'
        save(path, manifest)
        print('준비 중단. 응답/자격은 기록하지 않음. 준비 전 복원점으로 복구 필요.', file=sys.stderr)
        return 1


if __name__ == '__main__':
    try:
        sys.exit(main())
    except (KeyError, ValueError, RuntimeError, OSError, IndexError):
        print('입력/환경 오류. 사용법 확인 필요.', file=sys.stderr)
        sys.exit(1)
