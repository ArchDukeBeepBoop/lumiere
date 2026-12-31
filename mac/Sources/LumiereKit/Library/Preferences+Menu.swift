/// What the menu behind Lumiere's icon shows. Each part is drawn by `MenuView`.
public extension Preference {
    static let menuShowsContinue = Key("menuShowsContinue", default: true)
    static let menuShowsWork = Key("menuShowsWork", default: true)
    static let menuShowsDisk = Key("menuShowsDisk", default: true)
    static let menuShowsSharing = Key("menuShowsSharing", default: true)
    static let menuShowsBackups = Key("menuShowsBackups", default: true)
}
