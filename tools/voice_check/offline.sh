#!/bin/bash
# 와이파이를 끄지 않고 "기기 안에서만 처리되는지" 본다: 이 시험만 쓰는 Chrome 창을 바깥 연결이 모두 막힌 채로 연다.
# 평소 쓰는 Chrome은 건드리지 않는다. 사용: offline.sh prepare(언어 자료, 바깥 연결 있음) → offline.sh open(막힌 창) → offline.sh result
P="${VOICE_PROFILE:-$HOME/OnlineStorePortfolio2-data/s6/voice_profile}"; U=http://127.0.0.1:4600/; C="/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"
A=(--user-data-dir="$P" --no-first-run --no-default-browser-check --lang=ko)
case "$1" in
  prepare) exec "$C" "${A[@]}" --remote-debugging-port=9334 "$U" ;;
  open) rm -f "$P/net.json"
    # 이름 찾기를 모두 실패시키고, 남은 연결은 아무도 듣지 않는 프록시로 보낸다. 시험 쪽(127.0.0.1)만 열린다
    exec "$C" "${A[@]}" --host-resolver-rules="MAP * ~NOTFOUND, EXCLUDE 127.0.0.1" --proxy-server=127.0.0.1:9 --proxy-bypass-list=127.0.0.1 --disable-quic --log-net-log="$P/net.json" "$U" ;;
  result) python3 - "$P/net.json" <<'PY'
import json,sys
t=open(sys.argv[1],errors='ignore').read(); inv={v:k for k,v in json.loads(t.split('\n"events"')[0].rstrip(',\n')+'}')['constants']['logEventTypes'].items()}
tried,ok,sent={},{},0
for l in t.split('\n'):
    try: e=json.loads(l.rstrip(','))
    except ValueError: continue
    if not isinstance(e,dict) or 'source' not in e: continue
    k,p,i=inv.get(e['type'],''),e.get('params') or {},e['source']['id']
    a=p.get('address') or p.get('remote_address')
    if k in('UDP_CONNECT','TCP_CONNECT_ATTEMPT','TCP_CONNECT','SOCKET_CONNECT') and a and not a.startswith(('127.','[::1]')): tried[i]=a
    if i in tried and (k in('UDP_CONNECT','TCP_CONNECT_ATTEMPT','TCP_CONNECT') and e.get('phase')==2): ok[i]='net_error' not in p and 'os_error' not in p
    if i in tried and k in('UDP_BYTES_SENT','SOCKET_BYTES_SENT'): sent+=p.get('byte_count',0)
print('바깥 주소로 연결을 시도한 수:',len(tried),sorted(set(tried.values()))); print('그 가운데 이어진 수:',sum(ok.values())); print('바깥으로 보낸 바이트:',sent)
PY
  ;;
  *) echo "prepare | open | result"; exit 1 ;;
esac
