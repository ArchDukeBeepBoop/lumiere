import Foundation

/// mpv's video output options, Metal or OpenGL. Pure, so the choice is tested
/// without a window. See `MPVHostView`.
public enum MPVVideoOutput {
    public static func options(metal: Bool, windowID: String) -> [(String, String)] {
        guard metal else { return [("vo", "libmpv")] }
        // gpu-next through Vulkan on Metal (MoltenVK); the only GPU context this
        // Mac's mpv lists besides a bare display ("macvk", "displayvk").
        return [("wid", windowID), ("vo", "gpu-next"), ("gpu-api", "vulkan"), ("gpu-context", "macvk")]
    }
}
