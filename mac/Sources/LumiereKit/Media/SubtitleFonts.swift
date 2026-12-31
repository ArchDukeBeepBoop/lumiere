import Foundation
import CoreText

/// Fonts the user has added for subtitles, and where they live.
///
/// The presets in `SubtitleStyle` name faces that ship in the bundle, chosen
/// to sit near the house styles people recognise. That covers the common case and
/// nothing else: a fansub script asks for whatever the group typeset it in, and a
/// subtitle rendered in a substituted face is not the subtitle that was written —
/// spacing, weight and line breaks all move. libass will use any font it is
/// pointed at, so the only thing missing was somewhere to put them.
///
/// Application Support rather than Caches: these are the user's files, added
/// deliberately, and the system may empty Caches whenever it likes.
public enum SubtitleFonts {

    /// Extensions libass can actually load. Anything else is refused at import
    /// rather than copied in and silently ignored — a font that does not work
    /// looks identical to a setting that does not work.
    public static let allowedExtensions: Set<String> = [
        "ttf", "otf", "ttc", "otc", "pfb", "dfont"
    ]

    public static var directory: URL {
        let base = FileManager.default.urls(
            for: .applicationSupportDirectory, in: .userDomainMask
        )[0].appendingPathComponent("Lumiere/Fonts", isDirectory: true)
        try? FileManager.default.createDirectory(
            at: base, withIntermediateDirectories: true
        )
        return base
    }

    /// The faces that came with the app before the marker listed any names.
    public static let first = ["AsapCondensed-Bold.ttf", "Fontnimation-MjYr.ttf", "NetflixSans-Bold.otf"]

    /// Copies each bundled face in once, so the one folder mpv reads holds everything. The marker lists those
    /// already brought: a face new to the app still arrives, and one the user deleted stays deleted.
    public static func seed(from bundle: Bundle = .main) {
        guard let source = bundle.resourceURL?.appendingPathComponent("Fonts", isDirectory: true) else { return }
        seed(from: source, into: directory)
    }

    public static func seed(from source: URL, into directory: URL) {
        let files = FileManager.default
        guard let bundled = try? files.contentsOfDirectory(at: source, includingPropertiesForKeys: nil) else { return }
        let marker = directory.appendingPathComponent(".seeded", isDirectory: false)
        let listed = try? String(contentsOf: marker, encoding: .utf8).split(separator: "\n").map(String.init)
        var brought = Set(listed.map { $0.isEmpty ? first : $0 } ?? [])
        let before = brought
        for file in bundled where allowedExtensions.contains(file.pathExtension.lowercased()) {
            let name = file.lastPathComponent
            guard !brought.contains(name) else { continue }
            let destination = directory.appendingPathComponent(name, isDirectory: false)
            // One that couldn't be copied is tried again next time.
            guard files.fileExists(atPath: destination.path)
                || (try? files.copyItem(at: file, to: destination)) != nil else { continue }
            brought.insert(name)
        }
        guard brought != before || listed?.isEmpty != false else { return }
        try? brought.sorted().joined(separator: "\n").write(to: marker, atomically: true, encoding: .utf8)
    }

    /// Every font file added, by filename.
    public static func installed() -> [URL] {
        let files = (try? FileManager.default.contentsOfDirectory(
            at: directory, includingPropertiesForKeys: nil
        )) ?? []
        return files
            .filter { allowedExtensions.contains($0.pathExtension.lowercased()) }
            .sorted { $0.lastPathComponent.localizedStandardCompare($1.lastPathComponent)
                == .orderedAscending }
    }

    /// Copies a font in, returning where it landed.
    ///
    /// A copy, not a reference. A font chosen from a Downloads folder that is later
    /// tidied away would otherwise take the subtitle styling with it, weeks after
    /// the choice was made and with nothing connecting the two.
    @discardableResult
    public static func install(from source: URL) throws -> URL {
        guard allowedExtensions.contains(source.pathExtension.lowercased()) else {
            throw SubtitleFontError.unsupported(source.lastPathComponent)
        }
        let destination = directory.appendingPathComponent(source.lastPathComponent)
        if FileManager.default.fileExists(atPath: destination.path) {
            try FileManager.default.removeItem(at: destination)
        }
        try FileManager.default.copyItem(at: source, to: destination)
        return destination
    }

    public static func remove(_ url: URL) throws {
        try FileManager.default.removeItem(at: url)
    }

    /// The family names inside a font file, which is what libass is asked for.
    ///
    /// Read from the file rather than guessed from its name, because the two often
    /// disagree — `NotoSansJP-Regular.otf` is the family "Noto Sans JP", and asking
    /// for the filename gets a silent fallback to the default face, which is the
    /// failure this whole feature exists to remove.
    public static func familyNames(in url: URL) -> [String] { names(kCTFontFamilyNameAttribute, in: url) }

    /// "Source Sans Pro SemiBold Italic", for one face of a family.
    public static func fullNames(in url: URL) -> [String] { names(kCTFontDisplayNameAttribute, in: url) }

    private static func names(_ attribute: CFString, in url: URL) -> [String] {
        guard let descriptors = CTFontManagerCreateFontDescriptorsFromURL(url as CFURL)
            as? [CTFontDescriptor] else { return [] }
        var names: [String] = []
        for descriptor in descriptors {
            let value = CTFontDescriptorCopyAttribute(descriptor, attribute)
            if let name = value as? String, !names.contains(name) { names.append(name) }
        }
        return names
    }

    /// Every family available to pick, bundled and added, without duplicates.
    /// A style may ask for a face by its full name; its family would then be the same font a second time.
    public static func availableFamilies(bundled: [String]) -> [String] {
        var families = bundled
        for url in installed() where !fullNames(in: url).contains(where: bundled.contains) {
            for name in familyNames(in: url) where !families.contains(name) {
                families.append(name)
            }
        }
        return families
    }
}

public enum SubtitleFontError: LocalizedError {
    case unsupported(String)

    public var errorDescription: String? {
        switch self {
        case .unsupported(let name):
            return "\(name) is not a font file Lumiere can use. "
                 + "TrueType and OpenType fonts (.ttf, .otf, .ttc) work."
        }
    }
}
