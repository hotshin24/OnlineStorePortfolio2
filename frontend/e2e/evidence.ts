// 근거: C34-050 — 정상 업로드는 실제 쪽·본문·교차 참조가 있는 PDF를 쓴다.
// backend EvidencePdfTestConfiguration.document()와 같은 한 쪽짜리 합성 문서다.
export function evidencePdf(): Buffer {
  let body = "%PDF-1.4\n";
  const offsets: number[] = [];
  const stream = "0 0 0 rg 0 0 36 36 re f\n";
  const objects = ["<< /Type /Catalog /Pages 2 0 R >>",
    "<< /Type /Pages /Count 1 /Kids [3 0 R] >>",
    "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 72 72] /Contents 4 0 R >>",
    `<< /Length ${Buffer.byteLength(stream)} >>\nstream\n${stream}\nendstream`];
  for (const object of objects) {
    offsets.push(Buffer.byteLength(body));
    body += `${offsets.length} 0 obj\n${object}\nendobj\n`;
  }
  const xref = Buffer.byteLength(body);
  body += "xref\n0 5\n0000000000 65535 f \n";
  for (const offset of offsets) body += `${String(offset).padStart(10, "0")} 00000 n \n`;
  return Buffer.from(`${body}trailer\n<< /Size 5 /Root 1 0 R >>\nstartxref\n${xref}\n%%EOF\n`, "ascii");
}
// 근거: PM-412 A·PM-418 A — 사진 정상 입력은 디코딩 가능한 PNG다.
export function evidencePhoto(): Buffer {
  return Buffer.from("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGNgYGAAAAAEAAH2FzhVAAAAAElFTkSuQmCC", "base64");
}
