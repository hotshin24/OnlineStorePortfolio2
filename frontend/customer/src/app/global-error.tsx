"use client";

// 고객 12 전체 오류 (IM-750 B): 루트 레이아웃까지 그리지 못한 경우. 자기 html·body를 두고 전역 CSS를 읽지 않으므로
// 토큰을 쓸 수 없어 글자 모양만 최소로 적는다 (색은 tokens.css의 --be01·--gs05 값).
export default function GlobalError({ retry }: { error: unknown; retry: () => void }) {
  return (
    <html lang="en">
      <body
        style={{
          margin: 0,
          minHeight: "100dvh",
          display: "grid",
          placeContent: "center",
          gap: 16,
          padding: 20,
          textAlign: "center",
          background: "#f3ede3",
          color: "#333",
          fontFamily: "Roboto, sans-serif",
        }}
      >
        <p style={{ margin: 0, fontSize: 13, letterSpacing: "0.08em" }}>MONOWAVE</p>
        <h1 style={{ margin: 0, fontSize: 28, fontWeight: 400 }}>Something went wrong</h1>
        <p style={{ margin: 0, fontSize: 14 }}>We couldn&apos;t load the site. Please try again in a moment.</p>
        <button
          type="button"
          onClick={() => retry()}
          style={{ height: 50, padding: "0 20px", font: "inherit", color: "#f3ede3", background: "#333", border: 0, cursor: "pointer" }}
        >
          Try again
        </button>
      </body>
    </html>
  );
}
