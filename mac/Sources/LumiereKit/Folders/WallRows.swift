import CoreGraphics

/// Tiles of different widths and one height, in rows that fill the page. Pure.
///
/// A tile is as wide as `aspect` times the picture's height, plus `fixed`. Each row takes the height that makes it as wide
/// as the page, and the rows are chosen together, so that no tile is left alone at the end while another arrangement avoids it.
public enum WallRows {
    public struct Tile: Sendable, Equatable {
        public let aspect: CGFloat, fixed: CGFloat
        public init(aspect: CGFloat, fixed: CGFloat = 0) { (self.aspect, self.fixed) = (aspect, fixed) }
        public func width(_ height: CGFloat) -> CGFloat { aspect * height + fixed }
    }

    public struct Row: Sendable, Equatable {
        public let tiles: Range<Int>
        /// Of the picture in each of its tiles.
        public let height: CGFloat
    }

    /// The pictures are 640 pixels wide: much larger, they only blur.
    public static let most: CGFloat = 1.35

    public static func rows(_ tiles: [Tile], height: CGFloat, gap: CGFloat, available: CGFloat, most: CGFloat = most) -> [Row] {
        guard !tiles.isEmpty, height > 0, available > 0 else { return [] }
        // best[i]: the least cost of laying out the tiles from i on, and where its first row ends.
        var best = [(cost: CGFloat, end: Int)](repeating: (.infinity, 0), count: tiles.count + 1)
        best[tiles.count] = (0, tiles.count)
        for first in tiles.indices.reversed() {
            var aspect: CGFloat = 0, fixed: CGFloat = 0
            for last in first..<tiles.count {
                aspect += tiles[last].aspect
                fixed += tiles[last].fixed + (last > first ? gap : 0)
                let fits = (available - fixed) / aspect
                // Too narrow for another; one tile alone is always allowed.
                if fits < height * 0.8, last > first { break }
                let taken = min(max(fits, 1), height * most)
                let change = taken / height - 1, empty = max(0, 1 - (aspect * taken + fixed) / available)
                let cost = change * change + empty * empty + best[last + 1].cost
                if cost < best[first].cost { best[first] = (cost, last + 1) }
            }
        }
        var out: [Row] = [], at = 0
        while at < tiles.count {
            let row = at..<best[at].end
            let aspect = tiles[row].reduce(0) { $0 + $1.aspect }
            let fixed = tiles[row].reduce(0) { $0 + $1.fixed } + gap * CGFloat(row.count - 1)
            out.append(Row(tiles: row, height: min(max((available - fixed) / aspect, 1), height * most).rounded(.down)))
            at = row.upperBound
        }
        return out
    }
}
