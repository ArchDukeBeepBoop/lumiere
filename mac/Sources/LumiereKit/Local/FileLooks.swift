import Foundation
import CoreGraphics
import ImageIO

/// Looks inside files with the ffprobe and ffmpeg Lumiere carries, two at a
/// time. Nothing it makes is written to disk.
public actor FileLooks {
    public static let shared = FileLooks()

    private var known: [String: FileLook] = [:]
    private var running = 0
    private var waiting: [CheckedContinuation<Void, Never>] = []

    /// A tool in the app, or the build's own when run from a checkout.
    static func tool(_ name: String) -> URL? {
        [Bundle.main.bundleURL.appendingPathComponent("Contents/Helpers/\(name)"),
         FileManager.default.homeDirectoryForCurrentUser.appendingPathComponent(".lumiere/media/current/bin/\(name)")]
            .first { FileManager.default.isExecutableFile(atPath: $0.path) }
    }

    /// The file is named after `-i file:`, so no name can be read as an option
    /// or an address, and only files may be opened, whatever is inside one.
    static let only = ["-protocol_whitelist", "file"]

    static func probeArguments(_ url: URL) -> [String] {
        ["-v", "error"] + only + [
            "-show_entries",
            "format=duration:stream=codec_type,codec_name,width,height,color_transfer:stream_tags=language:stream_disposition=attached_pic",
            "-of", "json", "-i", "file:" + url.path]
    }

    static func stillArguments(_ url: URL, at seconds: Double, width: Int = 480) -> [String] {
        ["-nostdin", "-loglevel", "error"] + only + [
            "-noaccurate_seek", "-ss", String(format: "%.2f", seconds), "-i", "file:" + url.path,
            "-map", "0:V:0", "-frames:v", "1", "-vf", "scale=\(width):-2", "-c:v", "mjpeg",
            "-f", "image2pipe", "-protocol_whitelist", "pipe", "pipe:1"]
    }

    /// Nil when it could not be read. That is not remembered, so a drive that
    /// was asleep is asked again.
    public func look(at item: BrowseItem) async -> FileLook? {
        guard item.url.isFileURL, !item.isFolder else { return nil }
        let key = "\(item.url.path)|\(item.size)|\(item.date.timeIntervalSince1970)"
        if let hit = known[key] { return hit }
        guard let data = await run("ffprobe", Self.probeArguments(item.url)),
              let look = FileLook(probe: data) else { return nil }
        if known.count > 4_000 { known.removeAll() }
        known[key] = look
        return look
    }

    public func still(of url: URL, at seconds: Double, width: Int = 480) async -> CGImage? {
        guard url.isFileURL, let data = await run("ffmpeg", Self.stillArguments(url, at: seconds, width: width)),
              let source = CGImageSourceCreateWithData(data as CFData, nil) else { return nil }
        return CGImageSourceCreateThumbnailAtIndex(source, 0, [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceThumbnailMaxPixelSize: width,
        ] as CFDictionary)
    }

    private func run(_ name: String, _ arguments: [String]) async -> Data? {
        guard let tool = Self.tool(name) else { return nil }
        if running >= 2 { await withCheckedContinuation { waiting.append($0) } } else { running += 1 }
        defer { if waiting.isEmpty { running -= 1 } else { waiting.removeFirst().resume() } }
        guard !Task.isCancelled else { return nil }
        return await ToolRun(tool, arguments).output(within: 15)
    }
}

/// One run of a tool: no shell, nothing on its input, ended when it takes too
/// long or nobody wants the answer any more.
struct ToolRun: Sendable {
    private let process: Process

    init(_ tool: URL, _ arguments: [String]) {
        process = Process()
        process.executableURL = tool
        process.arguments = arguments
        process.qualityOfService = .utility
        process.standardInput = FileHandle.nullDevice
        process.standardError = FileHandle.nullDevice
    }

    /// What it wrote, or nil where it failed or wrote nothing.
    func output(within seconds: Double) async -> Data? {
        let pipe = Pipe()
        process.standardOutput = pipe
        do { try process.run() } catch { return nil }
        let process = process
        return await withTaskCancellationHandler {
            await withCheckedContinuation { continuation in
                DispatchQueue.global(qos: .utility).asyncAfter(deadline: .now() + seconds) {
                    if process.isRunning { process.terminate() }
                }
                DispatchQueue.global(qos: .utility).async {
                    let data = pipe.fileHandleForReading.readDataToEndOfFile()
                    process.waitUntilExit()
                    continuation.resume(returning: process.terminationStatus == 0 && !data.isEmpty ? data : nil)
                }
            }
        } onCancel: {
            if process.isRunning { process.terminate() }
        }
    }
}
