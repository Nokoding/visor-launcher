import UIKit
import VisorCore

/// Requests to the TV, over plain HTTP inside the home network and never through a proxy (see Wire). Nothing is cached or stored.
enum TVClient {
    typealias Reply = Wire.Reply

    static func pair(address: TVAddress, code: String) async -> (TVResult, String?) {
        guard let body = try? Messages.pair(code: code, device: UIDevice.current.name),
              let r = await call(address, "POST", "/pair", body: body, token: nil) else { return (.notFound, nil) }
        let result = TVResult.forPairing(status: r.status)
        guard result == .ok else { return (result, nil) }
        guard let token = Messages.token(from: r.data) else { return (.badAnswer, nil) }
        return (.ok, token)
    }

    /// Nil when the TV did not answer.
    static func call(_ address: TVAddress, _ method: String, _ path: String, body: Data? = nil, token: String?, headers: [String: String] = [:], timeout: Double = 8) async -> Reply? {
        var h = headers
        if body != nil, h["Content-Type"] == nil { h["Content-Type"] = "application/json; charset=utf-8" }
        return await run(address, method, path, headers: with(token, h), body: body.map { .data($0) } ?? .none, timeout: timeout)
    }

    /// An empty body, and room for a bigger or slower answer.
    static func call(_ address: TVAddress, _ method: String, _ path: String, token: String, timeout: Double, most: Int) async -> Reply? {
        await run(address, method, path, headers: with(token, [:]), body: .none, timeout: timeout, most: most)
    }

    /// A request whose body is put together on the connection that sends it: it holds this device's own address.
    static func call(_ address: TVAddress, _ method: String, _ path: String, token: String, made: @escaping @Sendable (String, String) -> Data?) async -> Reply? {
        await run(address, method, path, headers: with(token, ["Content-Type": "application/json; charset=utf-8"]), body: .made(made), timeout: 8)
    }

    /// A big file takes its time on the way, and the TV unpacks a zip before it answers.
    static func send(file: URL, to address: TVAddress, _ path: String, token: String, headers: [String: String], progress: @escaping @Sendable (Double) -> Void) async -> Reply? {
        await run(address, "PUT", path, headers: with(token, headers), body: .file(file), timeout: 120, progress: progress)
    }

    private static func with(_ token: String?, _ headers: [String: String]) -> [String: String] {
        guard let token else { return headers }
        return headers.merging([PairToken.header: token]) { _, new in new }
    }

    private static func run(_ address: TVAddress, _ method: String, _ path: String, headers: [String: String], body: Wire.Body, timeout: Double,
                            most: Int = Wire.mostAnswer, progress: (@Sendable (Double) -> Void)? = nil) async -> Reply? {
        let stop = Wire.Stop()
        return await withTaskCancellationHandler {
            await withCheckedContinuation { done in
                DispatchQueue.global(qos: .userInitiated).async {
                    done.resume(returning: Wire.send(address, method, path, headers: headers, body: body, timeout: timeout, most: most, stop: stop, progress: progress))
                }
            }
        } onCancel: {
            stop.now()
        }
    }
}
