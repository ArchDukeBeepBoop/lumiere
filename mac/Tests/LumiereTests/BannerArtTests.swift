import Foundation
import TestKit
import LumiereKit

/// The Continue banner's picture.
@MainActor
func registerBannerArtTests(_ t: TestRunner) {
    t.suite("Continue banner art") { t in
        t.test("regression: the next title's still, not a collection backdrop with text baked in") {
            // A theme collection's designed backdrop ("COLLECTION Another World") was
            // cropped under the banner's own labels, its title cut off.
            t.expectEqual(BannerArt.choose(nextHasBackdrop: true, collectionHasBackdrop: true), .next)
        }
        t.test("the collection's art when the title has none, so the banner is never bare") {
            t.expectEqual(BannerArt.choose(nextHasBackdrop: false, collectionHasBackdrop: true), .collection)
            t.expectNil(BannerArt.choose(nextHasBackdrop: false, collectionHasBackdrop: false))
        }
    }
}
