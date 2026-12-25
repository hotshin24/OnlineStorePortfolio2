# PDF를 쪽 그림으로 바꾸는 격리 컨테이너 (CL-225 B). 띄우는 법과 막는 것은 README.md
FROM python:3.13-slim-trixie
RUN apt-get update && apt-get install -y --no-install-recommends poppler-utils qpdf fonts-nanum && rm -rf /var/lib/apt/lists/*
COPY server.py /srv/server.py
USER 65534:65534
EXPOSE 8080
ENTRYPOINT ["python3", "-I", "/srv/server.py"]
