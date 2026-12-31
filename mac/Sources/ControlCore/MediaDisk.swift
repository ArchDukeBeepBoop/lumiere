import Foundation
import IOKit

/// The library's external disk as macOS already knows it. Nothing here asks the disk itself,
/// which would wake it.
public struct MediaDisk: Equatable, Sendable, Identifiable {
    public enum State: Equatable, Sendable { case awake, asleep, connected, missing }

    /// The volume's name.
    public let name: String
    public var state: State
    /// How often its connection has dropped and come back since the Mac started. Nil when macOS
    /// does not say: a disk that is not on USB, or not connected.
    public var drops: Int?

    public var id: String { name }

    public init(name: String, state: State, drops: Int? = nil) {
        (self.name, self.state, self.drops) = (name, state, drops)
    }

    public static func look(at volumes: [String]) -> [MediaDisk] {
        let devices = mounted()
        return volumes.map { name in
            guard let device = devices["/Volumes/" + name] else { return MediaDisk(name: name, state: .missing) }
            let above = climb(from: device)
            return MediaDisk(name: name, state: state(power: above.power), drops: above.usb.flatMap(drops))
        }
    }

    /// macOS's power states for a disk: 1 sleep, 2 standby, 3 idle, 4 active. Below idle, its
    /// platters have stopped.
    public static func state(power: Int?) -> State {
        power.map { $0 < 3 ? .asleep : .awake } ?? .connected
    }

    /// The external volumes of some folders, each once, in the order given.
    public static func volumes(of folders: [String]) -> [String] {
        var seen = Set<String>()
        return folders.compactMap { folder in
            let parts = folder.split(separator: "/")
            guard folder.hasPrefix("/Volumes/"), parts.count > 1 else { return nil }
            let name = String(parts[1])
            return seen.insert(name).inserted ? name : nil
        }
    }

    /// When the Mac started, from which macOS counts.
    public static func startOfMac() -> Date {
        var time = timeval()
        var size = MemoryLayout<timeval>.size
        sysctlbyname("kern.boottime", &time, &size, nil, 0)
        return Date(timeIntervalSince1970: TimeInterval(time.tv_sec))
    }

    // MARK: - macOS's registry

    /// Each mounted volume's device, without waiting for any disk (`MNT_NOWAIT`).
    private static func mounted() -> [String: String] {
        let count = getfsstat(nil, 0, MNT_NOWAIT)
        guard count > 0 else { return [:] }
        var all: [statfs] = Array(repeating: statfs(), count: Int(count) + 4)
        let got = getfsstat(&all, Int32(all.count * MemoryLayout<statfs>.stride), MNT_NOWAIT)
        guard got > 0 else { return [:] }
        func text<T>(_ field: T) -> String {
            withUnsafeBytes(of: field) { String(decoding: $0.prefix { $0 != 0 }, as: UTF8.self) }
        }
        return Dictionary(all.prefix(Int(got)).map { (text($0.f_mntonname), text($0.f_mntfromname)) },
                          uniquingKeysWith: { first, _ in first })
    }

    /// As macOS's own count names the disk: both or neither. The entries nearest the disk have
    /// the product alone, and with no maker beside it no count was ever found.
    public struct USBName: Equatable {
        public let maker: String, product: String

        public init?(_ property: (String) -> Any?) {
            guard let product = property("USB Product Name") as? String,
                  let maker = property("USB Vendor Name") as? String else { return nil }
            (self.maker, self.product) = (maker, product)
        }
    }

    /// The disk's power state and its USB name, found on the way up from the volume.
    private static func climb(from device: String) -> (power: Int?, usb: USBName?) {
        var found: (power: Int?, usb: USBName?) = (nil, nil)
        var entry = IOServiceGetMatchingService(
            kIOMainPortDefault, IOBSDNameMatching(kIOMainPortDefault, 0, (device as NSString).lastPathComponent))
        while entry != 0, found.usb == nil {
            if found.power == nil, IOObjectConformsTo(entry, "IOSCSIPeripheralDeviceType00") != 0 {
                found.power = (property(entry, "IOPowerManagement") as? [String: Any])?["CurrentPowerState"] as? Int
            }
            found.usb = USBName { property(entry, $0) }
            var parent: io_registry_entry_t = 0
            let next = IORegistryEntryGetParentEntry(entry, kIOServicePlane, &parent)
            IOObjectRelease(entry)
            entry = next == KERN_SUCCESS ? parent : 0
        }
        if entry != 0 { IOObjectRelease(entry) }
        return found
    }

    /// macOS keeps this for every USB disk it has seen since it started.
    private static func drops(of usb: USBName) -> Int? {
        let keeper = IOServiceGetMatchingService(kIOMainPortDefault, IOServiceMatching("IOUSBMassStorageResource"))
        guard keeper != 0 else { return nil }
        defer { IOObjectRelease(keeper) }
        return drops(of: usb, in: property(keeper, "Device Stats") as? [String: [String: Any]] ?? [:])
    }

    /// Every record of the disk together. macOS begins another when it meets the disk again, and a
    /// dictionary's first is a different one each time: the count went up and down by itself.
    public static func drops(of usb: USBName, in records: [String: [String: Any]]) -> Int? {
        let counts = records.values.filter {
            $0["USBProductString"] as? String == usb.product && $0["USBVendorString"] as? String == usb.maker
        }.compactMap { $0["Reattached"] as? Int }
        return counts.isEmpty ? nil : counts.reduce(0, +)
    }

    private static func property(_ entry: io_registry_entry_t, _ key: String) -> Any? {
        IORegistryEntryCreateCFProperty(entry, key as CFString, kCFAllocatorDefault, 0)?.takeRetainedValue()
    }
}
