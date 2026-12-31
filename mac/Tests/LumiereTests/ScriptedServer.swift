import Foundation

/// A server in the test process whose answers are worked out per request.
/// `RefusingServer` is the simpler one: the same answer to everything.
final class ScriptedServer: @unchecked Sendable {
    struct Answer {
        var status = "200 OK"
        var headers: [String: String] = [:]
        var body = ""
    }

    private let lock = NSLock()
    private var asked: [String] = []
    private var socketFD: Int32 = -1
    private(set) var port: UInt16 = 0

    /// Every request so far, headers and all.
    var requests: [String] { lock.withLock { asked } }

    init(_ answer: @escaping @Sendable (String) -> Answer) {
        let fd = socket(AF_INET, SOCK_STREAM, 0)
        socketFD = fd
        var yes: Int32 = 1
        setsockopt(fd, SOL_SOCKET, SO_REUSEADDR, &yes, socklen_t(MemoryLayout<Int32>.size))
        var address = sockaddr_in()
        address.sin_family = sa_family_t(AF_INET)
        address.sin_addr.s_addr = inet_addr("127.0.0.1")
        withUnsafePointer(to: &address) {
            $0.withMemoryRebound(to: sockaddr.self, capacity: 1) {
                _ = bind(fd, $0, socklen_t(MemoryLayout<sockaddr_in>.size))
            }
        }
        listen(fd, 16)
        var bound = sockaddr_in()
        var length = socklen_t(MemoryLayout<sockaddr_in>.size)
        withUnsafeMutablePointer(to: &bound) {
            $0.withMemoryRebound(to: sockaddr.self, capacity: 1) { _ = getsockname(fd, $0, &length) }
        }
        port = UInt16(bigEndian: bound.sin_port)
        Thread.detachNewThread { [weak self] in
            while true {
                let client = accept(fd, nil, nil)
                if client < 0 { return }
                var buffer = [UInt8](repeating: 0, count: 16_384)
                let count = read(client, &buffer, buffer.count)
                let request = String(decoding: buffer.prefix(max(0, count)), as: UTF8.self)
                if let self { self.lock.withLock { self.asked.append(request) } }
                let reply = answer(request)
                let headers = reply.headers.map { "\($0.key): \($0.value)\r\n" }.joined()
                let bytes = Array(("HTTP/1.1 \(reply.status)\r\nContent-Type: application/json\r\n\(headers)"
                    + "Content-Length: \(reply.body.utf8.count)\r\nConnection: close\r\n\r\n\(reply.body)").utf8)
                var sent = 0
                while sent < bytes.count {
                    let wrote = bytes[sent...].withUnsafeBytes { write(client, $0.baseAddress, $0.count) }
                    if wrote <= 0 { break }
                    sent += wrote
                }
                close(client)
            }
        }
    }

    var url: URL { URL(string: "http://127.0.0.1:\(port)")! }

    deinit { close(socketFD) }
}
