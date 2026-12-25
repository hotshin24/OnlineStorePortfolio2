"""PDF 1개를 받아 쪽마다 JPEG로 돌려준다 (CL-225 B). 파일을 쓰지 않고 표준 입출력만 쓴다. 내용과 이름을 로그에 남기지 않는다.

POST /render  본문 = PDF
  200  쪽 수(4바이트, 큰 끝 먼저) 다음에 쪽마다 길이(4바이트) + JPEG
  422  본문에 까닭 한 낱말: ENCRYPTED, TOO_MANY_PAGES, BROKEN, TOO_COMPLEX
  413  너무 큼   503  이미 다른 PDF를 바꾸는 중
"""
import os
import re
import resource
import struct
import subprocess
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

MAX_BYTES = 10 * 1024 * 1024
MAX_PAGES = 20
MAX_JPEG = 10 * 1024 * 1024
LONG_SIDE = 2000          # 쪽 크기를 얼마로 적었든 긴 쪽을 이 픽셀로 맞춘다
CPU_SECONDS = 10          # 프로세스 하나
MEMORY = 512 * 1024 * 1024
TOTAL_SECONDS = 40        # PDF 하나 전체
busy = threading.Lock()


class Refused(Exception):
    pass


def limits():
    resource.setrlimit(resource.RLIMIT_CPU, (CPU_SECONDS, CPU_SECONDS))
    resource.setrlimit(resource.RLIMIT_AS, (MEMORY, MEMORY))
    resource.setrlimit(resource.RLIMIT_FSIZE, (0, 0))
    resource.setrlimit(resource.RLIMIT_CORE, (0, 0))


def run(args, pdf, until, fds=()):
    left = until - time.monotonic()
    if left <= 0:
        raise Refused("TOO_COMPLEX")
    try:
        p = subprocess.run(args, input=pdf, stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=left, preexec_fn=limits, pass_fds=fds, env={"PATH": "/usr/bin", "LC_ALL": "C.UTF-8"})
    except subprocess.TimeoutExpired:
        raise Refused("TOO_COMPLEX")
    if p.returncode < 0:      # 시간이나 메모리 한도로 멈춤
        raise Refused("TOO_COMPLEX")
    return p


def real_pages(pdf, until):
    """쪽 나무를 끝까지 따라가 센 수. pdfinfo는 문서에 적힌 수를 믿어서, 적게 적으면 뒤쪽이 소리 없이 빠진다"""
    fd = os.memfd_create("pdf")      # qpdf는 앞뒤로 읽을 수 있는 파일이 필요하다. 이름 없는 메모리라 디스크에 남지 않는다
    try:
        with os.fdopen(os.dup(fd), "wb") as f:
            f.write(pdf)
        p = run(["qpdf", "--show-pages", "/proc/self/fd/%d" % fd], b"", until, (fd,))
        if p.returncode not in (0, 3):   # 3은 고쳐 읽은 것
            raise Refused("BROKEN")
        return len(re.findall(rb"^page \d+:", p.stdout, re.M))
    finally:
        os.close(fd)


def render(pdf):
    until = time.monotonic() + TOTAL_SECONDS
    info = run(["pdfinfo", "-"], pdf, until)
    if info.returncode != 0:
        raise Refused("ENCRYPTED" if b"assword" in info.stderr else "BROKEN")
    m = re.search(rb"^Pages:\s+(\d+)", info.stdout, re.M)
    pages = int(m[1]) if m else 0
    if pages < 1:
        raise Refused("BROKEN")
    if pages > MAX_PAGES:
        raise Refused("TOO_MANY_PAGES")
    if real_pages(pdf, until) != pages:
        raise Refused("BROKEN")
    out = []
    for n in range(1, pages + 1):
        p = run(["pdftoppm", "-f", str(n), "-l", str(n), "-singlefile", "-jpeg", "-scale-to", str(LONG_SIDE), "-"], pdf, until)
        if p.returncode != 0 or not p.stdout.startswith(b"\xff\xd8") or len(p.stdout) > MAX_JPEG:
            raise Refused("BROKEN")
        out.append(p.stdout)
    return out


class Handler(BaseHTTPRequestHandler):
    timeout = 20

    def do_POST(self):
        try:
            size = int(self.headers.get("Content-Length", ""))
        except ValueError:
            size = -1
        if self.path != "/render" or size < 0:
            return self.reply(404, b"")
        if size > MAX_BYTES:
            self.close_connection = True
            return self.reply(413, b"")
        pdf = self.rfile.read(size)
        if not busy.acquire(timeout=5):
            return self.reply(503, b"")
        try:
            pages = render(pdf)
        except Refused as e:
            return self.reply(422, str(e).encode())
        finally:
            busy.release()
        self.reply(200, struct.pack(">I", len(pages)) + b"".join(struct.pack(">I", len(p)) + p for p in pages))

    def reply(self, status, body):
        self.send_response(status)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, *args):
        pass


if __name__ == "__main__":
    print("ready", flush=True)
    ThreadingHTTPServer(("0.0.0.0", 8080), Handler).serve_forever()
