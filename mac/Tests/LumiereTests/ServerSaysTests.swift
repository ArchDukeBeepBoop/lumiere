import Foundation
import ImageIO
import TestKit
import UniformTypeIdentifiers
import LumiereKit

/// What the server refuses is said in its words, and what was picked by hand is kept.
@MainActor
func registerServerSaysTests(_ t: TestRunner) {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent("Sources/Lumiere/\(path)"), encoding: .utf8)) ?? ""
    }

    t.suite("What the server says") { t in
        // regression: a refused refresh was told as "updated", other refusals as raw JSON.
        t.test("regression: a refusal is the server's own sentence, and anything else keeps its number") {
            func said(_ body: String?, status: Int = 409) -> String? {
                JellyfinError.httpError(status: status, body: body).errorDescription
            }
            t.expectEqual(said(#"{"Message":"this title has no match yet"}"#), "This title has no match yet.")
            t.expectEqual(said(#"{"Message":"Is the drive connected?"}"#), "Is the drive connected?")
            t.expectEqual(said("a proxy's own page", status: 502), "Server returned 502: a proxy's own page")
            t.expect(said(#"{"Message":""}"#)?.contains("409") == true, "nothing said is not a sentence")
            t.expect(said(nil)?.contains("409") == true)
        }
        t.test("a refresh says why it was refused, and only a real one says updated") {
            let refresh = source("AppModel+Artwork.swift").components(separatedBy: "func refreshMetadata(").last ?? ""
            guard let why = refresh.range(of: "if let refusal { return report("), let done = refresh.range(of: "updated\")") else {
                t.expect(false, "the refusal is not told"); return
            }
            t.expect(why.lowerBound < done.lowerBound)
        }
        // regression: after Identify or a picked picture the page asked for a whole refresh, which
        // looks the title up again and could put another picture over the one just picked.
        t.test("regression: a title is read back after Identify or a picked picture, not refreshed") {
            for file in ["Home/HomeIdentify.swift", "Design/EntryActions+Sheets.swift", "Detail/DetailView+Modals.swift"] {
                t.expect(source(file).contains("reread("), file)
                t.expect(!source(file).contains("refreshMetadata("), file)
            }
            let browser = source("Library/ServerBrowserView.swift")
            t.expect(browser.contains("reread(target.id, after: \"after a picture was chosen\")"))
        }
        // regression: with the drive away, Undo failed once and was gone.
        t.test("regression: Undo stays while the server still knows, and ends when it is too late") {
            let undo = source("AppModel+Trash.swift").components(separatedBy: "private func undoTrash").last ?? ""
            let late = undo.components(separatedBy: "status: 410").last?.components(separatedBy: "} catch {") ?? []
            t.expectEqual(late.count, 2)
            t.expect(!(late.first ?? "undoTrash").contains("undoTrash"), "offered when nothing can come back")
            t.expect((late.last ?? "").contains("await self?.undoTrash(name)"), "no second try")
        }
    }

    t.suite("A picture from this Mac") { t in
        let space = CGColorSpaceCreateDeviceRGB()
        func picture(_ kind: UTType, width: Int = 40, height: Int = 20) -> Data? {
            let out = NSMutableData()
            guard let canvas = CGContext(data: nil, width: width, height: height, bitsPerComponent: 8, bytesPerRow: 0,
                                         space: space, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue),
                  let image = canvas.makeImage(),
                  let file = CGImageDestinationCreateWithData(out, kind.identifier as CFString, 1, nil) else { return nil }
            CGImageDestinationAddImage(file, image, nil)
            return CGImageDestinationFinalize(file) ? out as Data : nil
        }
        func size(_ data: Data) -> [Int] {
            guard let source = CGImageSourceCreateWithData(data as CFData, nil),
                  let image = CGImageSourceCreateImageAtIndex(source, 0, nil) else { return [] }
            return [image.width, image.height]
        }
        // regression: a photo from a phone (HEIC) was sent as it was, and refused.
        t.test("regression: a photo from a phone or a scan goes as a JPEG, the usual kinds as they are") {
            for kind in [UTType.jpeg, .png] {
                guard let data = picture(kind) else { t.expect(false, "no test picture"); continue }
                let ready = UploadPicture.prepared(data)
                t.expectEqual(ready?.data, data)
                t.expectEqual(ready?.mimeType, kind.preferredMIMEType)
            }
            for kind in [UTType.tiff, .heic] {
                // Not every Mac can write HEIC; every one can write TIFF.
                guard let data = picture(kind) else { t.expect(kind == .heic, "no test picture"); continue }
                let ready = UploadPicture.prepared(data)
                t.expectEqual(ready?.mimeType, "image/jpeg")
                t.expectEqual(size(ready?.data ?? Data()), [40, 20])
            }
        }
        t.test("one too large for the server is made smaller, and a file without a picture is refused here") {
            guard let data = picture(.jpeg, width: 5000, height: 100) else { t.expect(false, "no test picture"); return }
            let ready = UploadPicture.prepared(data + Data(count: 33 << 20))
            t.expectEqual(ready?.mimeType, "image/jpeg")
            t.expectEqual(size(ready?.data ?? Data()).first, 3840)
            t.expect(UploadPicture.prepared(Data("not a picture".utf8)) == nil)
            t.expect(UploadPicture.prepared(Data()) == nil)
        }
        t.test("the sheet closes only when the picture is also frozen, if that was asked for") {
            let sheet = source("Library/ArtworkPickerSheet.swift")
            t.expect(sheet.contains("UploadPicture.prepared("))
            t.expectEqual(sheet.components(separatedBy: "await lockIfRequested()").count,
                          sheet.components(separatedBy: "if await lockIfRequested() { onDone(true) }").count)
        }
    }
}
