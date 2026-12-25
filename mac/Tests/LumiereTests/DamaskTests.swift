import Foundation
import LumiereKit
import TestKit

/// The private room's damask background (2026-12-25).
@MainActor
func registerDamaskTests(_ t: TestRunner) {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent("Sources/Lumiere/\(path).swift"), encoding: .utf8)) ?? ""
    }
    t.suite("Damask") { t in
        t.test("the tile repeats without a seam") {
            let w = Double(DamaskPattern.width), h = Double(DamaskPattern.height)
            var worst = 0.0
            for step in stride(from: 0.5, to: h, by: 1) {
                worst = max(worst, abs(DamaskPattern.thread(x: 0, y: step) - DamaskPattern.thread(x: w, y: step)))
            }
            for step in stride(from: 0.5, to: w, by: 1) {
                worst = max(worst, abs(DamaskPattern.thread(x: step, y: 0) - DamaskPattern.thread(x: step, y: h)))
            }
            t.expect(worst < 0.01, "the edges differ by \(worst)")
        }
        t.test("it is a pattern: some thread, mostly ground") {
            let pixels = DamaskPattern.pixels(scale: 1)
            let alpha = stride(from: 1, to: pixels.count, by: 2).map { pixels[$0] }
            let covered = Double(alpha.filter { $0 > 127 }.count) / Double(alpha.count)
            t.expect(covered > 0.1 && covered < 0.6, "thread covers \(covered)")
        }
        t.test("only the private room has it, on every page, and it can be turned off") {
            let layer = source("Design/Damask")
            t.expect(layer.contains("isOn && app?.isShowingPrivateLibraries == true"), "the room only")
            t.expect(source("RootView").contains("DamaskLayer()"), "behind every page")
            for page in ["Library/FolderBrowserView", "Library/ServerBrowserView"] {
                t.expect(source(page).contains(".background { PageGround() }"), "\(page) paints its own ground")
            }
            t.expect(source("Settings/RoomSettings").contains("Preference.roomDamask"), "a setting")
        }
        t.test("the room's backdrop is 60% as tall, and the regular Home's is unchanged") {
            func height(_ percent: Int, _ width: Double) -> Double {
                HeroSize(percent: percent, aspect: 16.0 / 9, floor: 460, cap: 820).height(width: width)
            }
            for width in [1100.0, 1400, 2400] {
                t.expect(abs(height(60, width) - height(100, width) * 0.6) < 0.01, "at \(width)")
            }
            t.expectEqual(height(100, 700), 460)
            t.expectEqual(height(100, 2400), 820)
            t.expectEqual(height(60, 700), HeroSize.least)
            t.expectEqual(Preference.roomBackdropPercent.defaultValue, 60)
            t.expect(source("Home/HeroBackdropFrame").contains("isShowingPrivateLibraries == true ? roomPercent : 100"), "the room only")
        }
    }
}
