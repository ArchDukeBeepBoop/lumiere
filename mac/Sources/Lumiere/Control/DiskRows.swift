import ControlCore

extension MediaDisk {
    var word: String {
        switch state {
        case .awake: "Awake"
        case .asleep: "Asleep"
        case .connected: "Connected"
        case .missing: "Not connected"
        }
    }
}
