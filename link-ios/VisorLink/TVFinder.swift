import Foundation
import Network
import dnssd
import VisorCore

/// Looks for TVs that run Visor on this Wi-Fi (Bonjour type _visorlink._tcp).
@MainActor @Observable
final class TVFinder {
    struct Found: Identifiable, Equatable {
        let name: String
        let endpoint: NWEndpoint
        var id: String { name }
    }

    private(set) var found: [Found] = []
    /// iOS said no to the local network, or there is no network.
    private(set) var blocked = false
    private var browser: NWBrowser?

    func start() {
        guard browser == nil else { return }
        let p = NWParameters.tcp
        p.preferNoProxies = true
        let b = NWBrowser(for: .bonjour(type: "_visorlink._tcp", domain: nil), using: p)
        b.browseResultsChangedHandler = { [weak self] results, _ in
            let list = results.compactMap { r -> Found? in
                guard case .service(let name, _, _, _) = r.endpoint else { return nil }
                return Found(name: TVName.clean(name), endpoint: r.endpoint)
            }.sorted { $0.name < $1.name }
            MainActor.assumeIsolated { self?.found = list }
        }
        b.stateUpdateHandler = { [weak self] state in
            var no = false
            switch state {
            case .waiting, .failed: no = true
            default: break
            }
            MainActor.assumeIsolated { self?.blocked = no }
        }
        browser = b
        b.start(queue: .main)
    }

    func stop() {
        browser?.cancel()
        browser = nil
        found = []
        blocked = false
    }

    /// Turns a found TV into its IPv4 address and port. Asked from Bonjour itself, so a proxy in the Wi-Fi settings has no part in it.
    static func address(of endpoint: NWEndpoint) async -> TVAddress? {
        guard case .service(let name, let type, let domain, _) = endpoint else { return nil }
        // looking the name up after that has no limit of its own
        return try? await Limited.blocking(8, late: .closed) { Resolve.now(name, type, domain) }
    }

    /// The TV by its name, for when the router gave it a new address.
    static func address(named name: String) async -> TVAddress? {
        let f = TVFinder()
        f.start()
        defer { f.stop() }
        for _ in 0..<20 where !Task.isCancelled {
            if let hit = f.found.first(where: { $0.name == name }) { return await address(of: hit.endpoint) }
            try? await Task.sleep(for: .milliseconds(200))
        }
        return nil
    }
}

/// Bonjour's own C interface. Blocking, at most 5 seconds.
private nonisolated enum Resolve {
    private nonisolated final class Box {
        var host: String?
        var port = 0
    }

    static func now(_ name: String, _ type: String, _ domain: String) -> TVAddress? {
        let box = Box()
        var ref: DNSServiceRef?
        let heard: DNSServiceResolveReply = { _, _, _, error, _, host, port, _, _, context in
            guard error == 0, let host, let context else { return }
            let b = Unmanaged<Box>.fromOpaque(context).takeUnretainedValue()
            b.host = String(cString: host)
            b.port = Int(UInt16(bigEndian: port))
        }
        let asked = DNSServiceResolve(&ref, 0, 0, name, type, domain, heard, Unmanaged.passUnretained(box).toOpaque())
        guard asked == 0, let ref else { return nil }
        defer { DNSServiceRefDeallocate(ref) }
        let end = Date().addingTimeInterval(5)
        while box.host == nil {
            let left = end.timeIntervalSinceNow
            var p = pollfd(fd: DNSServiceRefSockFD(ref), events: Int16(POLLIN), revents: 0)
            guard left > 0, poll(&p, 1, Int32(left * 1000)) == 1, DNSServiceProcessResult(ref) == 0 else { break }
        }
        return box.host.flatMap { Wire.address(of: $0, port: box.port) }
    }
}
