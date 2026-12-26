import Network
import SwiftUI
import VisorCore
import WebKit

/// The browser: one web view with its own cookies, and the videos of the page on show. A page only ever reports addresses;
/// nothing it does can start Play on TV. Nothing about pages, titles or addresses is logged.
@MainActor @Observable
final class BrowserModel: NSObject, WKNavigationDelegate, WKUIDelegate, WKScriptMessageHandler {
    static let shared = BrowserModel()

    /// The browser is on screen.
    var shown = false
    private(set) var web: WKWebView?
    /// Grows with every new web view, so that the screen takes the new one.
    private(set) var generation = 0
    /// The address of the page, empty before the first one.
    private(set) var url = ""
    private(set) var title = ""
    private(set) var canGoBack = false
    private(set) var canGoForward = false
    private(set) var loading = false
    private(set) var progress = 0.0
    /// The start page is in front of the web view.
    private(set) var atStart = true
    private(set) var find = WebFind()
    private(set) var problem: String?
    /// A link to another app that waits for a yes.
    var outside: URL?
    private(set) var shelf = WebShelf()
    private(set) var proxy = WebProxy()
    let addons = BrowserAddons()

    @ObservationIgnored private let data = WKWebsiteDataStore(forIdentifier: UUID(uuidString: "7C1E5A52-2E0B-4D7B-9C55-7A3F0E8B1D21")!)
    @ObservationIgnored private var password = ""
    @ObservationIgnored private var rate = WebRate()
    @ObservationIgnored private var userAgent = ""
    /// Each page has its own number: a look that comes back late is dropped.
    @ObservationIgnored private var visit = 0
    @ObservationIgnored private var probing: Task<Void, Never>?
    @ObservationIgnored private var starting: Task<Void, Never>?
    /// A video that is the page itself, kept until the page is there.
    @ObservationIgnored private var arriving: (url: String, type: String)?
    @ObservationIgnored private var demo = false

    private static let world = WKContentWorld.world(name: "visorlink")

    // MARK: - Starting

    /// Once, before the screen is used.
    func start(demo: Bool) async {
        if let starting { return await starting.value }
        self.demo = demo
        if !demo {
            shelf = BrowserStore.shelf()
            proxy = BrowserStore.proxy()
            password = BrowserStore.password()
        }
        let task = Task { await make() }
        starting = task
        await task.value
    }

    private func make() async {
        applyProxy()
        await addons.prepare(data)
        let setup = WKWebViewConfiguration()
        setup.websiteDataStore = data
        setup.allowsInlineMediaPlayback = true
        // without this, sites do not take the web view for Safari
        setup.applicationNameForUserAgent = UIDevice.current.userInterfaceIdiom == .pad
            ? "Version/26.0 Safari/605.1.15" : "Version/26.0 Mobile/15E148 Safari/604.1"
        let content = setup.userContentController
        content.addUserScript(WKUserScript(source: WebScript.page, injectionTime: .atDocumentStart, forMainFrameOnly: false, in: .page))
        content.addUserScript(WKUserScript(source: WebScript.watch, injectionTime: .atDocumentStart, forMainFrameOnly: false, in: Self.world))
        content.add(self, contentWorld: Self.world, name: WebScript.handler)
        if let controller = addons.controller { setup.webExtensionController = controller }
        let view = WKWebView(frame: .zero, configuration: setup)
        view.navigationDelegate = self
        view.uiDelegate = self
        view.allowsBackForwardNavigationGestures = true
        await block(view)
        addons.opened(view)
        web = view
        generation += 1
    }

    /// A new web view on the same page, after add-ons or the proxy changed.
    func rebuild() async {
        await inTurn {
            let back = self.url, start = self.atStart
            self.drop()
            await self.make()
            guard !back.isEmpty else { return }
            self.load(back)
            self.atStart = start
        }
    }

    /// One web view is made at a time.
    private func inTurn(_ job: @escaping @MainActor () async -> Void) async {
        let before = starting
        let task = Task {
            await before?.value
            await job()
        }
        starting = task
        await task.value
    }

    private func drop() {
        web?.stopLoading()
        web?.configuration.userContentController.removeAllScriptMessageHandlers()
        web = nil
        newPage()
        canGoBack = false
        canGoForward = false
        loading = false
    }

    // MARK: - Going places

    /// What was typed into the box.
    func go(_ typed: String) {
        if let address = WebAddress.go(typed) { load(address) }
    }

    func load(_ address: String) {
        guard let target = URL(string: address) else {
            problem = "That address is not right."
            return
        }
        atStart = false
        problem = nil
        url = address
        web?.load(URLRequest(url: target))
    }

    func back() {
        atStart = false
        web?.goBack()
    }

    func forward() {
        atStart = false
        web?.goForward()
    }

    func reload() {
        problem = nil
        if web?.url == nil, !url.isEmpty { load(url) } else if loading { web?.stopLoading() } else { web?.reload() }
    }

    func showStart() {
        atStart = true
        problem = nil
        pause()
    }

    func leaveStart() { if !url.isEmpty { atStart = false } }

    /// Sound must not go on where nobody sees it.
    func pause() {
        guard let web else { return }
        Task { await web.pauseAllMediaPlayback() }
    }

    /// Runs while the screen is up. A site can change its page without loading, so the web view is asked.
    func watch() async {
        while !Task.isCancelled {
            sync()
            try? await Task.sleep(for: .milliseconds(500))
        }
    }

    private func sync() {
        guard !demo, let web else { return }
        if canGoBack != web.canGoBack { canGoBack = web.canGoBack }
        if canGoForward != web.canGoForward { canGoForward = web.canGoForward }
        if loading != web.isLoading { loading = web.isLoading }
        if progress != web.estimatedProgress { progress = web.estimatedProgress }
        let name = PlayFile.plain(web.title ?? "")
        if title != name { title = name }
        // while a page loads, the box keeps what was asked for
        guard !web.isLoading, let now = web.url?.absoluteString, WebURL.isWeb(now), now != url else { return }
        if now.prefix(while: { $0 != "#" }) != url.prefix(while: { $0 != "#" }) {
            // the new page may have asked for its video just before the address changed
            newPage(since: Self.now() - 3)
        }
        url = now
    }

    private func newPage(since: Double = .infinity) {
        visit += 1
        probing?.cancel()
        probing = nil
        rate = WebRate()
        find.clear(since: since)
        probe()
    }

    private static func now() -> Double { ProcessInfo.processInfo.systemUptime }

    // MARK: - Finding videos

    func userContentController(_ controller: WKUserContentController, didReceive message: WKScriptMessage) {
        guard message.name == WebScript.handler, let web, message.webView === web, let body = message.body as? String else { return }
        let from = message.frameInfo.securityOrigin
        guard from.protocol == "http" || from.protocol == "https", rate.allow(Self.now()) else { return }
        var page = (message.frameInfo.isMainFrame ? web.url : message.frameInfo.request.url)?.absoluteString ?? ""
        if !WebURL.isWeb(page) { page = "\(from.protocol)://\(from.host)\(from.port == 0 ? "" : ":\(from.port)")/" }
        find.report(body, page: page, userAgent: userAgent, now: Self.now())
        probe()
    }

    private func add(_ address: String, type: String) {
        let page = web?.url?.absoluteString ?? url
        find.add(address, contentType: type, referer: WebFind.referer(page: page, url: address), userAgent: userAgent, now: Self.now())
        probe()
    }

    /// The video whose look is missing next: first whether the best one plays without this device, then the others.
    private var toLook: (video: WebVideo, bare: Bool)? {
        if let first = find.best.first(where: \.probed), first.plain == nil { return (first, true) }
        if find.all.filter(\.probed).count < 16, let next = find.all.first(where: { !$0.probed }) { return (next, false) }
        return nil
    }

    private func probe() {
        guard !demo, probing == nil, toLook != nil else { return }
        let mine = visit
        probing = Task {
            // a page names several addresses at once: they are better judged together
            try? await Task.sleep(for: .milliseconds(700))
            while mine == visit, !Task.isCancelled, let next = toLook {
                let video = next.video, bare = next.bare
                let up = upstream(await cookies())
                let looked = await Self.offMain { () -> (WebVideo, Bool) in
                    var copy = video
                    if bare { return (copy, WebProbe.plain(copy, up)) }
                    WebProbe.look(&copy, up)
                    return (copy, false)
                }
                up.close()
                guard mine == visit else { break }
                find.update(video.url) {
                    if bare { $0.plain = looked.1 } else { $0.take(looked.0) }
                }
            }
            if mine == visit { probing = nil }
        }
    }

    /// WebProbe blocks, so it gets a thread of its own.
    private nonisolated static func offMain<T: Sendable>(_ work: @escaping @Sendable () -> T) async -> T {
        await withCheckedContinuation { done in
            DispatchQueue.global(qos: .userInitiated).async { done.resume(returning: work()) }
        }
    }

    private func cookies() async -> WebCookies {
        let all = await data.httpCookieStore.allCookies()
        return WebCookies(all.map {
            WebCookie(name: $0.name, value: $0.value, domain: $0.domain, path: $0.path, secure: $0.isSecure, expires: $0.expiresDate)
        })
    }

    /// For the relay and the looks: the browser's proxy when it is on.
    private func upstream(_ jar: WebCookies) -> WebUpstream {
        if proxy.on, let through = proxy.configuration(password: password) {
            return WebUpstream(jar: jar, proxied: true) { $0.proxyConfigurations = [through] }
        }
        return WebUpstream(jar: jar)
    }

    // MARK: - Sending

    private var pageName: String {
        if !title.isEmpty { return title }
        return WebAddress.name(url)
    }

    /// A page whose TV app opens it.
    func sendPage(_ app: AppModel) {
        pause()
        BrowserPlay.shared.send(page: url, title: pageName, app)
    }

    /// through: pass it on from this device even though the TV might fetch it by itself.
    func send(_ video: WebVideo, through: Bool = false, _ app: AppModel) {
        pause()
        let name = pageName
        if video.plain == true, !through {
            BrowserPlay.shared.send(direct: video, title: name, app)
            return
        }
        Task {
            let up = upstream(await cookies())
            BrowserPlay.shared.send(through: video, up: up, title: name, app)
        }
    }

    // MARK: - Settings

    private func keepShelf() { if !demo { BrowserStore.keep(shelf) } }

    var isFavorite: Bool { shelf.favorites.contains(url) }

    func favorite() {
        shelf.favorite(url)
        keepShelf()
    }

    func removeFavorite(_ address: String) {
        shelf.favorites.removeAll { $0 == address }
        keepShelf()
    }

    func clearFavorites() {
        shelf.favorites = []
        keepShelf()
    }

    private var site: String { AdBlock.site(PlayLink.host(url)) }

    var blocksHere: Bool { !shelf.adBlockOff.contains(site) }

    func setAdBlock(_ on: Bool) {
        shelf.adBlock = on
        changedBlock()
    }

    func setAdBlockHere(_ on: Bool) {
        if site.isEmpty { return }
        if on { shelf.adBlockOff.remove(site) } else { shelf.adBlockOff.insert(site) }
        changedBlock()
    }

    private func changedBlock() {
        keepShelf()
        guard let web else { return }
        Task {
            await block(web)
            web.reload()
        }
    }

    private func block(_ view: WKWebView) async {
        let content = view.configuration.userContentController
        content.removeAllContentRuleLists()
        guard shelf.adBlock, let store = WKContentRuleListStore.default() else { return }
        let rules = AdBlock.rules(off: shelf.adBlockOff)
        if let list = try? await store.compileContentRuleList(forIdentifier: "visor-ads", encodedContentRuleList: rules) {
            content.add(list)
        }
    }

    var proxyPassword: String { password }

    private func applyProxy() {
        data.proxyConfigurations = proxy.on ? proxy.configuration(password: password).map { [$0] } ?? [] : []
    }

    func setProxy(_ new: WebProxy, password secret: String) {
        var new = new
        new.on = new.on && new.usable
        guard new != proxy || secret != password else { return }
        let wasUsed = proxy.on || new.on
        proxy = new
        password = secret
        if !demo { BrowserStore.keep(new, password: secret) }
        applyProxy()
        if wasUsed { Task { await rebuild() } }
    }

    func clearData() async {
        await inTurn {
            self.drop()
            await self.data.removeData(ofTypes: WKWebsiteDataStore.allWebsiteDataTypes(), modifiedSince: .distantPast)
            self.shelf.clearRecent()
            self.keepShelf()
            self.url = ""
            self.title = ""
            self.atStart = true
            await self.make()
        }
    }

    // MARK: - The web view

    func webView(_ webView: WKWebView, decidePolicyFor navigationAction: WKNavigationAction) async -> WKNavigationActionPolicy {
        guard let target = navigationAction.request.url, let scheme = target.scheme?.lowercased() else { return .cancel }
        switch scheme {
        case "http", "https", "about", "blob": return .allow
        // only inside a page, never as the page
        case "data": return navigationAction.targetFrame?.isMainFrame == false ? .allow : .cancel
        case "file", "javascript", "visorlink": return .cancel
        default:
            // another app: only after a tap, and asked first
            if navigationAction.navigationType == .linkActivated { outside = target }
            return .cancel
        }
    }

    func webView(_ webView: WKWebView, decidePolicyFor navigationResponse: WKNavigationResponse) async -> WKNavigationResponsePolicy {
        let address = navigationResponse.response.url?.absoluteString ?? ""
        let type = navigationResponse.response.mimeType ?? ""
        let kind = WebFind.classify(address, contentType: type)
        let video = kind == .hls || kind == .mp4 || kind == .webm
        if navigationResponse.canShowMIMEType {
            if video, navigationResponse.isForMainFrame { arriving = (address, type) }
            else if video { add(address, type: type) }
            return .allow
        }
        // nothing is downloaded
        if video { add(address, type: type) }
        return .cancel
    }

    func webView(_ webView: WKWebView, didCommit navigation: WKNavigation!) {
        guard !demo, webView === web else { return }
        newPage()
        problem = nil
        if let now = webView.url?.absoluteString, WebURL.isWeb(now) { url = now }
        if let video = arriving {
            arriving = nil
            add(video.url, type: video.type)
        }
        Task {
            if let agent = try? await webView.evaluateJavaScript("navigator.userAgent") as? String { userAgent = agent }
        }
    }

    func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
        guard !demo, webView === web, let now = webView.url?.absoluteString else { return }
        shelf.visited(now)
        keepShelf()
    }

    func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: any Error) { failed(error) }

    func webView(_ webView: WKWebView, didFail navigation: WKNavigation!, withError error: any Error) { failed(error) }

    private func failed(_ error: any Error) {
        let e = error as NSError
        // stopped by hand, or a video that was taken out of the page load
        if e.domain == NSURLErrorDomain && e.code == NSURLErrorCancelled { return }
        if e.domain == "WebKitErrorDomain" && (e.code == 102 || e.code == 204) { return }
        let certificate = e.domain == NSURLErrorDomain && (NSURLErrorClientCertificateRequired...NSURLErrorSecureConnectionFailed).contains(e.code)
        problem = certificate ? "The secure connection to this site failed, so it was not opened." : "This page did not load."
    }

    func webViewWebContentProcessDidTerminate(_ webView: WKWebView) { webView.reload() }

    /// No new windows. A link meant for one opens here, a pop up to elsewhere does not open.
    func webView(_ webView: WKWebView, createWebViewWith configuration: WKWebViewConfiguration, for navigationAction: WKNavigationAction,
                 windowFeatures: WKWindowFeatures) -> WKWebView? {
        guard let target = navigationAction.request.url, WebURL.isWeb(target.absoluteString),
              !(shelf.adBlock && blocksHere && AdBlock.listed(target.host())) else { return nil }
        if navigationAction.navigationType == .linkActivated || AdBlock.site(target.host()) == site {
            webView.load(navigationAction.request)
        }
        return nil
    }

    func webView(_ webView: WKWebView, requestMediaCapturePermissionFor origin: WKSecurityOrigin, initiatedByFrame frame: WKFrameInfo,
                 type: WKMediaCaptureType, decisionHandler: @escaping @MainActor @Sendable (WKPermissionDecision) -> Void) {
        decisionHandler(.deny)
    }

    func webView(_ webView: WKWebView, requestDeviceOrientationAndMotionPermissionFor origin: WKSecurityOrigin, initiatedByFrame frame: WKFrameInfo,
                 decisionHandler: @escaping @MainActor @Sendable (WKPermissionDecision) -> Void) {
        decisionHandler(.deny)
    }

    /// No uploads: the app asks for no camera, and the system's picker would offer one.
    func webView(_ webView: WKWebView, runOpenPanelWith parameters: WKOpenPanelParameters, initiatedByFrame frame: WKFrameInfo,
                 completionHandler: @escaping @MainActor @Sendable ([URL]?) -> Void) {
        completionHandler(nil)
    }

    #if DEBUG
    /// For the pictures: a page and its videos without the internet.
    func pose(_ open: String) {
        guard open != "playbrowser" else { return }
        atStart = false
        url = open == "playbrowserlocked" ? "https://www.netflix.com/title/1" : "https://example.com/films/beach-day"
        title = "Beach Day"
        web?.loadHTMLString(#"""
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <body style="margin:0;background:#0d0812;color:#f3eef7;font:17px -apple-system">
            <div style="max-width:820px;margin:auto;padding:18px 20px">
            <div style="font-weight:700;color:#ff8ac0;padding-bottom:16px">Harbor Films</div>
            <svg viewBox="0 0 320 180" style="width:100%;border-radius:16px;display:block">
            <defs><linearGradient id="sky" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#3b2a78"/><stop offset=".6" stop-color="#e0567f"/><stop offset="1" stop-color="#ffb36b"/></linearGradient></defs>
            <rect width="320" height="180" fill="url(#sky)"/><circle cx="226" cy="112" r="24" fill="#ffe3a8"/>
            <rect y="116" width="320" height="64" fill="#2c3f7d"/><path d="M196 124h60M184 134h84M206 144h42" stroke="#ffd9a0" stroke-width="3" stroke-linecap="round" opacity=".7"/>
            <path d="M0 180V150q70-22 160 4t160 2v24z" fill="#e8b98a"/>
            <circle cx="160" cy="90" r="25" fill="#000" opacity=".5"/><path d="M152 77v26l22-13z" fill="#fff"/></svg>
            <h1 style="margin:18px 0 6px">Beach Day</h1><p style="margin:0;color:#b9aec4">One long summer day by the sea. 42 minutes.</p>
            </div></body>
            """#, baseURL: nil)
        guard open != "playbrowserlocked" else { return }
        for (address, height, seconds) in [("https://example.com/beach/master.m3u8", 1080, 2520.0), ("https://example.com/beach/trailer.mp4", 720, 95.0)] {
            find.add(address)
            find.update(address) {
                $0.probed = true
                $0.plain = false
                $0.height = height
                $0.seconds = seconds
                $0.master = address.hasSuffix("m3u8")
            }
        }
    }

    func poseShelf() {
        var sample = WebShelf()
        sample.favorite("https://vimeo.com/")
        sample.favorite("https://archive.org/details/movies")
        sample.visited("https://commons.wikimedia.org/")
        sample.visited("https://peertube.tv/")
        shelf = sample
    }
    #endif
}
