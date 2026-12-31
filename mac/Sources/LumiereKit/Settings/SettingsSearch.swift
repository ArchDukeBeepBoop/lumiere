import Foundation

/// Finding a setting by any word a person might use for it. The answers are the
/// settings themselves, to be changed where they are found.
public enum SettingsSearch {
    public enum Result: Identifiable, Sendable {
        case setting(Setting)
        case page(SettingsPage)
        /// Something Library Health looks for, opened there.
        case health(HealthKind)

        public var id: String {
            switch self {
            case .setting(let setting): setting.key
            case .page(let page): "page:" + page.rawValue
            case .health(let kind): "health:" + kind.id
            }
        }
    }

    /// Every word typed must begin a word of the answer, so typing more narrows. A
    /// word in the name counts for more than one in the explanation.
    public static func matches(_ query: String, limit: Int = 24) -> [Result] {
        let typed = words(query)
        guard !typed.isEmpty else { return [] }
        var found: [(score: Int, result: Result)] = []
        for item in index {
            var score = 0
            for word in typed {
                if item.name.contains(where: { $0.hasPrefix(word) }) { score += 4 } else if item.near.contains(where: { $0.hasPrefix(word) }) { score += 2 } else if item.far.contains(where: { $0.hasPrefix(word) }) { score += 1 } else { score = -1; break }
            }
            if score > 0 { found.append((score, item.result)) }
        }
        // `sorted` is stable, so equals keep the order of the pages.
        return found.sorted { $0.score > $1.score }.prefix(limit).map(\.result)
    }

    private struct Item: Sendable {
        let name, near, far: [String]
        let result: Result
    }

    private static let index: [Item] = SettingsPane.allCases.flatMap { pane in
        pane.groups.flatMap { group in
            group.settings.map { setting in
                var choices = ""
                if case .choices(let all) = setting.control { choices = all.map(\.title).joined(separator: " ") }
                return Item(name: words(setting.label), near: words(setting.words + " " + choices),
                            far: words("\(setting.help) \(group.title) \(pane.title)"), result: .setting(setting))
            }
        } + pane.pages.map { page in
            Item(name: words(page.title), near: words(page.words), far: words("\(page.subtitle) \(pane.title)"), result: .page(page))
        }
    } + HealthKind.all.filter { !$0.isToldOnlyWhenFound }.map { kind in
        Item(name: words(kind.title), near: words(kind.words), far: words(kind.meaning + " Library Health"), result: .health(kind))
    }

    static func words(_ text: String) -> [String] {
        text.folding(options: [.diacriticInsensitive, .caseInsensitive], locale: nil).lowercased()
            .split { !$0.isLetter && !$0.isNumber }.map(String.init)
    }
}
