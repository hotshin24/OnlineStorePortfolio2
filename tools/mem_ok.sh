#!/bin/bash
# 무거운 일을 시작해도 되는지: 10초 동안 새로 밀려난 메모리(swapout)와 여유, 내장 디스크 여유로 본다. 0이면 시작해도 됨
a=$(vm_stat | awk '/Swapouts/{gsub("\\.","");print $2}'); sleep 10; b=$(vm_stat | awk '/Swapouts/{gsub("\\.","");print $2}')
f=$(memory_pressure | awk '/free percentage/{gsub("%","");print $NF}'); d=$(df -g /System/Volumes/Data | awk 'END{print $4}')
mb=$(( (b-a)*16/1024 )); echo "10초 동안 밀려난 메모리 ${mb}MB, 여유 ${f}%, 내장 디스크 ${d}GB"
if [ $mb -lt 50 ] && [ $f -ge 30 ] && [ $d -ge 20 ]; then echo "시작해도 됨"; else echo "기다림"; exit 1; fi
