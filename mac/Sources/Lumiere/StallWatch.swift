import AppKit
import LumiereKit

/// Logs every stall of the main thread. See `StallMeter`; `Scripts/report.sh`
/// counts them. Two readings of the clock for each event, and nothing else.
@MainActor
enum StallWatch {
    private static var meter = StallMeter()
    private static var observer: CFRunLoopObserver?

    static func start() {
        guard observer == nil else { return }
        let moments: CFRunLoopActivity = [.afterWaiting, .beforeWaiting]
        observer = CFRunLoopObserverCreateWithHandler(nil, moments.rawValue, true, 0) { _, moment in
            if moment == .afterWaiting {
                meter.wakes(clock: seconds(CLOCK_UPTIME_RAW), work: seconds(CLOCK_THREAD_CPUTIME_ID))
            } else if let line = meter.rests(
                clock: seconds(CLOCK_UPTIME_RAW), work: seconds(CLOCK_THREAD_CPUTIME_ID)) {
                Diagnostics.log(line + (NSApp.isActive ? "" : ", behind another app"))
            }
        }
        // The common modes: menus, dragging and resizing run loops of their own.
        CFRunLoopAddObserver(CFRunLoopGetMain(), observer, .commonModes)
    }

    private static func seconds(_ clock: clockid_t) -> TimeInterval {
        TimeInterval(clock_gettime_nsec_np(clock)) / 1e9
    }
}
