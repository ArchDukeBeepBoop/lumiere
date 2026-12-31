import AppKit
import SwiftUI
import LumiereKit

/// Every page's place, for this run of the app. Never written to disk: the
/// keys name folders and genres, and the private room's must leave no trace.
@MainActor
enum PagePlace {
    static var memory = FolderPlaceMemory()

    static func key(_ page: String, inRoom: Bool) -> String { (inRoom ? "room\u{1}" : "library\u{1}") + page }
}

extension View {
    /// Remembers how far this scroll view was scrolled and puts it back: after
    /// the page is redrawn, after a video, and on coming back to it. Directly on
    /// the scroll view, list or table. Each room has its own places.
    ///
    /// - `key`: the page. Without one the place lasts as long as the page is
    ///   open, for a title's own page, which should open at its top.
    /// - `order`: how the list is sorted or filtered. A change starts at the top;
    ///   nil while it is not known yet.
    /// - `recording`: off while searching, whose offset is not the page's.
    func keepsPlace(_ key: String? = nil, order: String? = nil, axis: Axis = .vertical,
                    recording: Bool = true) -> some View {
        modifier(KeepsPlace(key: key, order: order, axis: axis, recording: recording))
    }
}

private struct KeepsPlace: ViewModifier {
    let key: String?
    let order: String?
    let axis: Axis
    let recording: Bool

    @Environment(AppModel.self) private var app: AppModel?
    @State private var own = UUID().uuidString

    func body(content: Content) -> some View {
        content.background {
            PlaceProbe(asked: .init(
                key: PagePlace.key(key ?? own, inRoom: app?.isShowingPrivateLibraries == true),
                order: order, recording: recording), axis: axis)
        }
    }
}

/// Finds the scroll view it sits behind and holds its place. AppKit, not
/// `ScrollPosition`: that one does nothing on a List, and the height SwiftUI
/// reports for a lazy grid is an old one.
private struct PlaceProbe: NSViewRepresentable {
    struct Asked: Equatable { let key: String, order: String?, recording: Bool }
    let asked: Asked
    let axis: Axis

    func makeNSView(context: Context) -> PlaceProbeView { PlaceProbeView(asked: asked, axis: axis) }
    func updateNSView(_ view: PlaceProbeView, context: Context) { view.ask(asked) }
}

@MainActor
private final class PlaceProbeView: NSView {
    private var asked: PlaceProbe.Asked
    private let axis: Axis
    private var keeper = PlaceKeeper()
    private weak var scroll: NSScrollView?
    private var isLooking = false

    init(asked: PlaceProbe.Asked, axis: Axis) {
        self.asked = asked
        self.axis = axis
        super.init(frame: .zero)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("not made from a nib") }

    override func hitTest(_ point: NSPoint) -> NSView? { nil }

    func ask(_ new: PlaceProbe.Asked) {
        guard new != asked else { return }
        if let was = asked.order, let now = new.order, was != now { PagePlace.memory.forget(new.key) }
        asked = new
        if scroll != nil { begin() }
    }

    override func viewDidMoveToWindow() {
        super.viewDidMoveToWindow()
        if window == nil { letGo() } else { look() }
    }

    override func setFrameSize(_ size: NSSize) {
        super.setFrameSize(size)
        if window != nil, scroll?.window == nil { look() }
    }

    /// After this layout pass, when the scroll view is in the window too.
    private func look(_ tries: Int = 10) {
        guard !isLooking else { return }
        isLooking = true
        DispatchQueue.main.async { [weak self] in
            guard let self else { return }
            isLooking = false
            guard window != nil, scroll?.window == nil else { return }
            if let found = nearest() { hold(found) } else if tries > 0 { look(tries - 1) }
        }
    }

    /// The outermost scroll view covering the same place in the window.
    private func nearest() -> NSScrollView? {
        let here = convert(bounds, to: nil)
        guard here.width > 1, here.height > 1 else { return nil }
        var above = superview
        while let parent = above {
            var queue = parent.subviews
            while !queue.isEmpty {
                let view = queue.removeFirst()
                if let found = view as? NSScrollView {
                    let shared = found.convert(found.bounds, to: nil).intersection(here)
                    if shared.width >= here.width * 0.8, shared.height >= here.height * 0.8 { return found }
                } else {
                    queue += view.subviews
                }
            }
            above = parent.superview
        }
        return nil
    }

    private func hold(_ found: NSScrollView) {
        letGo()
        scroll = found
        let center = NotificationCenter.default
        found.contentView.postsBoundsChangedNotifications = true
        center.addObserver(self, selector: #selector(moved), name: NSView.boundsDidChangeNotification,
                           object: found.contentView)
        for view in [found.contentView, found.documentView].compactMap({ $0 }) {
            view.postsFrameChangedNotifications = true
            center.addObserver(self, selector: #selector(moved), name: NSView.frameDidChangeNotification, object: view)
        }
        begin()
        moved()
    }

    private func letGo() {
        NotificationCenter.default.removeObserver(self)
        keeper.end()
        scroll = nil
    }

    private func begin() { follow(keeper.begin(at: PagePlace.memory.offset(asked.key))) }

    @objc private func moved() {
        guard let scroll, scroll.window != nil, let content = scroll.documentView else { return }
        let clip = scroll.contentView.bounds, inset = scroll.contentInsets
        follow(axis == .vertical
            ? keeper.moved(to: Double(clip.minY + inset.top),
                           reach: Double(content.frame.height + inset.top + inset.bottom - clip.height))
            : keeper.moved(to: Double(clip.minX + inset.left),
                           reach: Double(content.frame.width + inset.left + inset.right - clip.width)))
    }

    private func follow(_ step: PlaceKeeper.Step) {
        switch step {
        case .none: break
        case .record(let offset):
            if asked.recording { PagePlace.memory.remember(offset: offset, for: asked.key) }
        case .jump(let offset):
            // Not inside the layout pass that reported the height.
            DispatchQueue.main.async { [weak self] in
                guard let self, let scroll, keeper.target != nil else { return }
                var point = scroll.contentView.bounds.origin
                if axis == .vertical { point.y = CGFloat(offset) - scroll.contentInsets.top }
                else { point.x = CGFloat(offset) - scroll.contentInsets.left }
                scroll.contentView.scroll(to: point)
                scroll.reflectScrolledClipView(scroll.contentView)
            }
        }
    }
}
