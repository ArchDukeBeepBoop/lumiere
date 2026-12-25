// swift-tools-version: 6.0
import Foundation
import PackageDescription

// Built with SwiftPM; `Scripts/bundle.sh` assembles the executable into an .app.
//
// libmpv is Lumiere's own build (Scripts/media/build.sh), or Homebrew's on a Mac
// that has not made one. Scripts/lib/media.sh chooses the same way.
let mpvPrefix = [
    NSHomeDirectory() + "/.lumiere/media/current", "/opt/homebrew/opt/mpv", "/usr/local/opt/mpv",
].first { FileManager.default.fileExists(atPath: $0 + "/lib/libmpv.dylib") } ?? "/usr/local/opt/mpv"

let package = Package(
    name: "Lumiere",
    // macOS 15, because that is what the app already required.
    //
    // Homebrew rebuilt mpv against 15.0 and the linker warned that we were claiming
    // 14 — which the build gate rightly treats as a failure. Raising it is not a
    // concession to that warning: several dylibs already vendored into the bundle
    // (libcrypto, liblzma, libpcre2, libmujs) carry `minos 15.0` too, so a copy of
    // this app has not been launchable on macOS 14 for some time. The manifest was
    // promising something the artifact could not deliver.
    platforms: [.macOS(.v15)],
    products: [
        .executable(name: "Lumiere", targets: ["Lumiere"]),
        .executable(name: "LumiereTests", targets: ["LumiereTests"]),
        .library(name: "LumiereKit", targets: ["LumiereKit"]),
        .library(name: "LumierePlayer", targets: ["LumierePlayer"]),
    ],
    dependencies: [
        .package(url: "https://github.com/groue/GRDB.swift.git", from: "7.0.0"),
    ],
    targets: [
        .systemLibrary(name: "CMPV", path: "Sources/CMPV"),

        .target(
            name: "LumiereKit",
            dependencies: [.product(name: "GRDB", package: "GRDB.swift")],
            path: "Sources/LumiereKit",
            swiftSettings: [.swiftLanguageMode(.v6)]
        ),

        .target(
            name: "LumierePlayer",
            dependencies: ["LumiereKit", "CMPV"],
            path: "Sources/LumierePlayer",
            swiftSettings: [.swiftLanguageMode(.v6)],
            linkerSettings: [
                .unsafeFlags(["-L\(mpvPrefix)/lib", "-lmpv"])
            ]
        ),

        .executableTarget(
            name: "Lumiere",
            dependencies: ["LumiereKit", "LumierePlayer", "ControlCore"],
            path: "Sources/Lumiere",
            swiftSettings: [.swiftLanguageMode(.v6)]
        ),

        // XCTest and swift-testing both live inside Xcode, which this machine does
        // not have, so `swift test` is unavailable. The suite is an executable
        // instead: `swift run LumiereTests`. See Sources/TestKit.
        .target(
            name: "TestKit",
            path: "Sources/TestKit",
            swiftSettings: [.swiftLanguageMode(.v6)]
        ),

        // The server's switch, folded in from LumiereControl on 2026-11-23: the
        // parts that touch the server's files and launchd, apart so they can be
        // tested. `swift run ControlTests` (Swift 5 mode, as it was there).
        .target(
            name: "ControlCore",
            path: "Sources/ControlCore",
            swiftSettings: [.swiftLanguageMode(.v6)]
        ),
        .executableTarget(
            name: "ControlTests",
            dependencies: ["ControlCore"],
            path: "Sources/ControlTests",
            swiftSettings: [.swiftLanguageMode(.v5)]
        ),

        .executableTarget(
            name: "LumiereTests",
            dependencies: ["TestKit", "LumiereKit"],
            path: "Tests/LumiereTests",
            swiftSettings: [.swiftLanguageMode(.v6)]
        ),
    ]
)
