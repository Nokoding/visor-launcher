import Foundation

/// A small list of well known ad and tracker domains, written by hand for Visor Link from general knowledge (the same list as
/// the Android app). No filter list was copied, so no list license comes with it. A host is blocked when it is one of these or
/// under one. Much cruder than a real ad blocker.
public enum AdBlock {
    public static let domains: [String] = [
        // Google
        "doubleclick.net", "googlesyndication.com", "googleadservices.com", "google-analytics.com", "googletagmanager.com",
        "googletagservices.com", "adservice.google.com", "analytics.google.com", "app-measurement.com", "2mdn.net",
        // ad exchanges and networks
        "adnxs.com", "adsrvr.org", "amazon-adsystem.com", "criteo.com", "criteo.net", "taboola.com", "outbrain.com", "pubmatic.com",
        "rubiconproject.com", "openx.net", "casalemedia.com", "sharethrough.com", "3lift.com", "lijit.com", "sovrn.com",
        "smartadserver.com", "adform.net", "yieldmo.com", "media.net", "advertising.com", "adcolony.com", "applovin.com",
        "inmobi.com", "mopub.com", "teads.tv", "spotxchange.com", "spotx.tv", "springserve.com", "contextweb.com", "gumgum.com",
        "indexww.com", "bidswitch.net", "adsafeprotected.com", "doubleverify.com", "moatads.com", "serving-sys.com", "zedo.com",
        "revcontent.com", "mgid.com", "33across.com", "onetag-sys.com", "seedtag.com", "adkernel.com", "bidvertiser.com",
        // pop ups and the networks video sites tend to use
        "popads.net", "popcash.net", "popmyads.com", "propellerads.com", "propellerclick.com", "onclickads.net", "onclasrv.com",
        "adsterra.com", "adsterratools.com", "exoclick.com", "exosrv.com", "exdynsrv.com", "juicyads.com", "trafficjunky.net",
        "trafficstars.com", "hilltopads.net", "clickadu.com", "clickaine.com", "monetag.com", "galaksion.com", "ad-maven.com",
        "admaven.com", "richads.com", "evadav.com", "pushground.com", "plugrush.com", "tsyndicate.com", "magsrv.com",
        // trackers
        "scorecardresearch.com", "quantserve.com", "quantcount.com", "hotjar.com", "mixpanel.com", "chartbeat.com", "chartbeat.net",
        "segment.io", "amplitude.com", "fullstory.com", "mouseflow.com", "crazyegg.com", "clarity.ms", "bat.bing.com",
        "ads-twitter.com", "analytics.twitter.com", "analytics.tiktok.com", "ads.linkedin.com", "an.facebook.com",
        "pixel.facebook.com", "mc.yandex.ru", "an.yandex.ru", "statcounter.com", "histats.com", "bluekai.com", "demdex.net",
        "everesttech.net", "krxd.net", "agkn.com", "rlcdn.com", "tapad.com", "crwdcntrl.net", "exelator.com", "mathtag.com",
    ]

    private static let hosts = Set(domains)

    public static func listed(_ host: String?) -> Bool {
        guard var h = host?.lowercased() else { return false }
        while h.hasSuffix(".") { h.removeLast() }
        while !hosts.contains(h) {
            guard let dot = h.firstIndex(of: ".") else { return false }
            h = String(h[h.index(after: dot)...])
        }
        return true
    }

    /// The last two names: enough to tell the site someone went to from the rest.
    public static func site(_ host: String?) -> String {
        guard let h = host?.lowercased() else { return "" }
        let parts = h.split(separator: ".", omittingEmptySubsequences: false)
        return parts.count < 3 ? h : parts.suffix(2).joined(separator: ".")
    }

    /// The list as WebKit content rules (WKContentRuleList). Only what another site loads is blocked, so the page itself and
    /// a site's own things never are. off: sites where the person turned the block off.
    public static func rules(off: Set<String>) -> String {
        var rules: [[String: Any]] = domains.map { d in
            ["trigger": ["url-filter": "^https?://([^/]+\\.)?" + d.replacingOccurrences(of: ".", with: "\\.") + "[/:]", "load-type": ["third-party"]],
             "action": ["type": "block"]]
        }
        // a star covers the domain and everything under it
        let sites = off.filter { !$0.isEmpty && $0.allSatisfy { $0.isASCII && ($0.isLetter || $0.isNumber || ".-".contains($0)) } }.sorted()
        if !sites.isEmpty {
            rules.append(["trigger": ["url-filter": ".*", "if-domain": sites.map { "*" + $0 }], "action": ["type": "ignore-previous-rules"]])
        }
        let data = (try? JSONSerialization.data(withJSONObject: rules, options: [.sortedKeys])) ?? Data("[]".utf8)
        return String(decoding: data, as: UTF8.self)
    }
}
