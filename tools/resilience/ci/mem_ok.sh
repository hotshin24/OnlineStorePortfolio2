#!/bin/bash
# 리눅스(GitHub)의 자원 확인. mem_ok.sh와 같은 뜻: 여유 메모리 30% 이상, 디스크 20GB 이상
m=$(awk '/MemTotal/{t=$2} /MemAvailable/{a=$2} END{print int(a*100/t)}' /proc/meminfo); d=$(df -k "$HOME" | awk 'END{print int($4/1048576)}')
echo "여유 메모리 ${m}%, 디스크 ${d}GB"; [ "$m" -ge 30 ] && [ "$d" -ge 20 ]
