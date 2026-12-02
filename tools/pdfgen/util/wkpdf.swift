// HTML → PDF를 macOS WebKit(Safari 엔진)으로 출력한다.
// 사용: swift tools/pdfgen/util/wkpdf.swift <입력.html> <출력.pdf> [landscape|portrait] [위아래 여백 mm] [좌우 여백 mm]
// 기본값은 A4 가로, 여백 12mm·10mm (재고 정의서의 @page와 같음).
// 왜: Chrome headless로 만든 PDF는 AppleGothic의 "ㅗ" 모음 글자(고·보·오·코·소·로) 뒤 공백을 PDFKit(미리보기)이
// 줄바꿈으로 읽어 "입고 예정", "재고 수량" 같은 검색이 거의 안 된다(글꼴·CSS를 바꿔도 같음, 2026-12-02 확인).
// WebKit 출력은 같은 HTML에서 검색이 모두 된다. 배경색은 shouldPrintBackgrounds로 켠다.
import WebKit
import AppKit

let args = CommandLine.arguments
let inURL = URL(fileURLWithPath: args[1]); let outURL = URL(fileURLWithPath: args[2])
let landscape = args.count > 3 ? args[3] != "portrait" : true
let mm: (String) -> CGFloat = { CGFloat(Double($0)!) * 72 / 25.4 }
let mv = args.count > 4 ? mm(args[4]) : mm("12"), mh = args.count > 5 ? mm(args[5]) : mm("10")
let pw: CGFloat = landscape ? 842 : 595, ph: CGFloat = landscape ? 595 : 842

class Delegate: NSObject, WKNavigationDelegate {
    func webView(_ w: WKWebView, didFinish n: WKNavigation!) {
        let info = NSPrintInfo(dictionary: [.jobSavingURL: outURL])
        info.paperSize = NSSize(width: pw, height: ph); info.orientation = landscape ? .landscape : .portrait
        info.jobDisposition = .save
        info.topMargin = mv; info.bottomMargin = mv; info.leftMargin = mh; info.rightMargin = mh
        info.horizontalPagination = .fit; info.verticalPagination = .automatic
        info.isHorizontallyCentered = false; info.isVerticallyCentered = false
        info.printSettings["NSPrintBackgroundColor"] = true
        let op = w.printOperation(with: info); op.showsPrintPanel = false; op.showsProgressPanel = false
        op.view?.frame = NSRect(x: 0, y: 0, width: pw - 2 * mh, height: ph - 2 * mv)
        op.runModal(for: NSWindow(), delegate: nil, didRun: nil, contextInfo: nil)
        DispatchQueue.main.asyncAfter(deadline: .now() + 5) { exit(FileManager.default.fileExists(atPath: outURL.path) ? 0 : 2) }
    }
}
let app = NSApplication.shared
let cfg = WKWebViewConfiguration(); cfg.preferences.setValue(true, forKey: "shouldPrintBackgrounds")
let web = WKWebView(frame: NSRect(x: 0, y: 0, width: 1123, height: 794), configuration: cfg)
let delegate = Delegate(); web.navigationDelegate = delegate
web.loadFileURL(inURL, allowingReadAccessTo: inURL.deletingLastPathComponent())
DispatchQueue.main.asyncAfter(deadline: .now() + 300) { exit(1) }
app.run()
