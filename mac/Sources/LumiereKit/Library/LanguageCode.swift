import Foundation

/// One spelling per language, so a remembered choice matches whatever a file says.
///
/// Files and engines disagree about how to write a language: mpv reports "ja" for
/// one release and "jpn" for the next, Jellyfin stores ISO 639-2, and a muxer may
/// write "Japanese". Comparing the first two letters caught "en"/"eng" by luck and
/// missed "ja"/"jpn" — so a series remembered as "ja" fell through to the file's
/// default track on every episode tagged "jpn", which on an anime release is the
/// English dub. The same miss hit German (de/ger/deu), French (fr/fre/fra),
/// Chinese (zh/chi/zho) and every other language whose codes don't share a prefix.
///
/// Pure: no I/O, and `Locale` here is a lookup table, not a probe of the system.
public enum LanguageCode {

    /// The ISO 639-2/T code for any common spelling, lowercased; anything it cannot
    /// place comes back lowercased and trimmed, so two identical unknowns still match.
    public static func canonical(_ raw: String) -> String {
        let value = raw.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        // "en-US", "pt_BR": the language is what is remembered, not the region.
        let base = String(value.split(whereSeparator: { $0 == "-" || $0 == "_" }).first ?? "")
        if let known = bibliographic[base] { return known }
        if let named = names[base] { return named }
        if base.count == 2 || base.count == 3,
           let alpha3 = Locale.LanguageCode(base).identifier(.alpha3) {
            return alpha3.lowercased()
        }
        return base
    }

    /// Whether two spellings name the same language.
    public static func same(_ a: String?, _ b: String?) -> Bool {
        guard let a, let b, !a.isEmpty, !b.isEmpty else { return false }
        return canonical(a) == canonical(b)
    }

    /// ISO 639-2/B codes, which `Locale` does not read, mapped to their /T twins.
    private static let bibliographic: [String: String] = [
        "alb": "sqi", "arm": "hye", "baq": "eus", "bur": "mya", "chi": "zho",
        "cze": "ces", "dut": "nld", "fre": "fra", "geo": "kat", "ger": "deu",
        "gre": "ell", "ice": "isl", "mac": "mkd", "may": "msa", "mao": "mri",
        "per": "fas", "rum": "ron", "slo": "slk", "tib": "bod", "wel": "cym",
    ]

    /// Names muxers write in place of a code. The common ones only: anything else
    /// still matches itself.
    private static let names: [String: String] = [
        "english": "eng", "japanese": "jpn", "french": "fra", "german": "deu",
        "spanish": "spa", "italian": "ita", "portuguese": "por", "russian": "rus",
        "chinese": "zho", "korean": "kor", "arabic": "ara", "dutch": "nld",
        "polish": "pol", "swedish": "swe", "turkish": "tur", "hindi": "hin",
        "thai": "tha", "vietnamese": "vie", "indonesian": "ind",
    ]
}
