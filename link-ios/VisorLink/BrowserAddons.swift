import Foundation
import Observation
import VisorCore
import WebKit

/// Web extensions the person imported, for this browser only. Experimental: nobody has proven that the big ones work
/// inside another app. Visor Link brings none with it.
struct BrowserAddon: Codable, Identifiable, Equatable {
    /// The name of its folder.
    let id: String
    /// The zip or folder inside it.
    var file: String
    var name, version: String
    /// What it asks for, in plain words.
    var wants: [String]
    var on = false
}

@MainActor @Observable
final class BrowserAddons: NSObject, WKWebExtensionControllerDelegate {
    private(set) var list: [BrowserAddon] = []
    private(set) var problem: String?
    private(set) var working = false
    /// Nil while no add-on is on, then the web view is made without one.
    @ObservationIgnored private(set) var controller: WKWebExtensionController?
    @ObservationIgnored let tab = BrowserTab()
    @ObservationIgnored private let window = BrowserWindow()

    private static let store = UUID(uuidString: "3B0E7C55-61A4-4E0B-8C1E-52B7D1A9F430")!

    override init() {
        super.init()
        window.tab = tab
        tab.owner = window
        list = (try? JSONDecoder().decode([BrowserAddon].self, from: Data(contentsOf: Self.index))) ?? []
    }

    private static var folder: URL { BrowserStore.folder().appending(path: "Addons", directoryHint: .isDirectory) }
    private static var index: URL { BrowserStore.folder().appending(path: "addons.json") }

    private func keep() { try? JSONEncoder().encode(list).write(to: Self.index, options: .atomic) }

    private static func address(_ a: BrowserAddon) -> URL { folder.appending(path: a.id).appending(path: a.file) }

    /// A zip or a folder from Files. It is copied and read, and stays off until the person turns it on.
    func add(_ picked: URL) async {
        problem = nil
        working = true
        defer { working = false }
        let id = UUID().uuidString
        let home = Self.folder.appending(path: id, directoryHint: .isDirectory)
        let inside = picked.startAccessingSecurityScopedResource()
        defer { if inside { picked.stopAccessingSecurityScopedResource() } }
        do {
            try FileManager.default.createDirectory(at: home, withIntermediateDirectories: true)
            let copy = home.appending(path: picked.lastPathComponent)
            try FileManager.default.copyItem(at: picked, to: copy)
            let found = try await WKWebExtension(resourceBaseURL: copy)
            var wants = Set(found.requestedPermissions.map { WebAddons.permission($0.rawValue) }).sorted()
            if let sites = WebAddons.sites(found.allRequestedMatchPatterns.map(\.string)) { wants.insert(sites, at: 0) }
            let name = PlayFile.plain(found.displayName ?? "")
            list.append(BrowserAddon(id: id, file: picked.lastPathComponent, name: name.isEmpty ? "Add-on" : name,
                                     version: PlayFile.plain(found.displayVersion ?? ""), wants: wants))
            keep()
        } catch {
            try? FileManager.default.removeItem(at: home)
            problem = "That is not a web extension this app can read."
        }
    }

    func turn(_ id: String, on: Bool) {
        guard let i = list.firstIndex(where: { $0.id == id }) else { return }
        list[i].on = on
        keep()
    }

    func remove(_ id: String) {
        list.removeAll { $0.id == id }
        keep()
        try? FileManager.default.removeItem(at: Self.folder.appending(path: id))
    }

    /// Makes the controller for the add-ons that are on. Call before the web view is made.
    func prepare(_ data: WKWebsiteDataStore) async {
        if let old = controller {
            for context in old.extensionContexts { try? old.unload(context) }
        }
        controller = nil
        let on = list.filter(\.on)
        guard !on.isEmpty else { return }
        let setup = WKWebExtensionController.Configuration(identifier: Self.store)
        setup.defaultWebsiteDataStore = data
        let made = WKWebExtensionController(configuration: setup)
        made.delegate = self
        for addon in on {
            do {
                let found = try await WKWebExtension(resourceBaseURL: Self.address(addon))
                let context = WKWebExtensionContext(for: found)
                context.uniqueIdentifier = addon.id
                // what was shown when it was turned on
                for permission in found.requestedPermissions { context.setPermissionStatus(.grantedExplicitly, for: permission) }
                for pattern in found.allRequestedMatchPatterns { context.setPermissionStatus(.grantedExplicitly, for: pattern) }
                try made.load(context)
            } catch {
                problem = "\(addon.name) did not start."
            }
        }
        controller = made
    }

    /// Tells the add-ons about the one tab, after the web view exists.
    func opened(_ web: WKWebView) {
        tab.web = web
        controller?.didOpenWindow(window)
        controller?.didOpenTab(tab)
    }

    func webExtensionController(_ controller: WKWebExtensionController, openWindowsFor extensionContext: WKWebExtensionContext) -> [any WKWebExtensionWindow] {
        [window]
    }

    func webExtensionController(_ controller: WKWebExtensionController, focusedWindowFor extensionContext: WKWebExtensionContext) -> (any WKWebExtensionWindow)? {
        window
    }
}

/// The browser has one window with one tab.
final class BrowserWindow: NSObject, WKWebExtensionWindow {
    weak var tab: BrowserTab?

    func tabs(for context: WKWebExtensionContext) -> [any WKWebExtensionTab] { tab.map { [$0] } ?? [] }
    func activeTab(for context: WKWebExtensionContext) -> (any WKWebExtensionTab)? { tab }
}

final class BrowserTab: NSObject, WKWebExtensionTab {
    weak var web: WKWebView?
    weak var owner: BrowserWindow?

    func webView(for context: WKWebExtensionContext) -> WKWebView? { web }
    func window(for context: WKWebExtensionContext) -> (any WKWebExtensionWindow)? { owner }
    func url(for context: WKWebExtensionContext) -> URL? { web?.url }
    func title(for context: WKWebExtensionContext) -> String? { web?.title }
}
