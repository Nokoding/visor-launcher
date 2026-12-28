import Foundation
import Testing
@testable import VisorCore

@Suite struct ShareTests {
    @Test func theGroupFollowsTheRenaming() {
        // as iloader and SideStore name them
        #expect(ShareBox.group(bundle: "com.nokoding.visorlink.ABCDE12345", inExtension: false) == "group.com.nokoding.visorlink.ABCDE12345")
        #expect(ShareBox.group(bundle: "com.nokoding.visorlink.ABCDE12345.share", inExtension: true) == "group.com.nokoding.visorlink.ABCDE12345")
        #expect(ShareBox.group(bundle: "", inExtension: true) == nil && ShareBox.group(bundle: "a..b", inExtension: false) == nil)
    }

    @Test func theGroupsInAProfile() throws {
        let plist = try PropertyListSerialization.data(fromPropertyList: ["Entitlements": ["com.apple.security.application-groups": ["group.a"]]], format: .xml, options: 0)
        #expect(Profile(Data("junk".utf8) + plist + Data("junk".utf8))?.groups == ["group.a"])
        #expect(Profile(Data("nothing".utf8)) == nil)
    }

    @Test func theLinkCarriesNothing() {
        #expect(ShareBox.isLink("visorlink://shared") && ShareBox.isLink("VisorLink://shared/"))
        #expect(!ShareBox.isLink("visorlink://shared?u=https://a.example") && !ShareBox.isLink("visorlink://play?u=x"))
    }

    @Test func aFileGoesThroughTheBox() throws {
        let files = FileManager.default
        let root = files.temporaryDirectory.appendingPathComponent(UUID().uuidString, isDirectory: true)
        try files.createDirectory(at: root, withIntermediateDirectories: true)
        defer { try? files.removeItem(at: root) }
        func make(_ name: String) throws -> URL {
            let f = root.appendingPathComponent(name)
            try Data(name.utf8).write(to: f)
            return f
        }
        let box = ShareBox(root)
        #expect(box.waiting() == nil)
        try box.put(try make("Beach Day.mov"))
        #expect(box.waiting() == nil, "not before it is offered")
        try box.put(try make("Beach Day.mov"))
        #expect(box.offer())
        #expect(box.waiting()?.lastPathComponent == "Beach Day.mov")
        // only the last one counts
        try box.put(try make("second.mp4"))
        #expect(box.offer())
        let there = try #require(box.waiting())
        #expect(try Data(contentsOf: there) == Data("second.mp4".utf8))
        #expect(!files.fileExists(atPath: root.appendingPathComponent("second.mp4").path), "moved, not copied")
        // forgotten when nobody came for it
        #expect(box.waiting(now: Date(timeIntervalSinceNow: 3600)) == nil)
        #expect(box.waiting() == nil)
    }

    @Test func whatIsTaken() {
        func pick(_ t: [[String]]) -> SharedThing? { SharedThing.pick(t) { $0 == "public.mpeg-4" || $0 == "com.apple.quicktime-movie" }?.thing }
        #expect(pick([["public.plain-text"], ["public.url"]]) == .link("public.url"))
        #expect(pick([["public.jpeg"], ["com.apple.quicktime-movie", "public.url"]]) == .file("com.apple.quicktime-movie"))
        #expect(pick([["public.file-url", "public.url", "public.mpeg-4"]]) == .file("public.mpeg-4"))
        // a file that is no video is no link either
        #expect(pick([["public.file-url", "public.url", "com.adobe.pdf"]]) == nil)
        #expect(pick([["public.utf8-plain-text"]]) == .text("public.utf8-plain-text") && pick([]) == nil)
    }

    @Test func whatALinkIs() {
        #expect(PlayableLink.look("https://youtu.be/abcdefg") == .ready(PlayableLink(url: "https://youtu.be/abcdefg", title: "youtu.be", type: "", site: true)))
        guard case .ready(let film) = PlayableLink.look("https://a.example/My%20Film.mkv") else { Issue.record("not ready"); return }
        #expect(film.title == "My Film" && film.type == "video/x-matroska" && !film.site)
        guard case .no = PlayableLink.look("https://www.netflix.com/watch/1") else { Issue.record("taken"); return }
        guard case .ask(let page) = PlayableLink.look("https://a.example/") else { Issue.record("not asked"); return }
        #expect(page.title == "a.example" && page.served(nil) == PlayableLink.unreachable)
        guard case .no = page.served("text/html") else { Issue.record("a page is no video"); return }
        guard case .ready(let v) = page.served("video/webm") else { Issue.record("not ready"); return }
        #expect(v.type == "video/webm")
    }

    @Test func theTVCanStopIt() {
        func menu(_ s: String) -> Play.Menu? { Play.Menu.read(status: 200, data: Data(s.utf8)) }
        #expect(menu(#"{"v":1,"players":[],"last":{"id":7,"state":"opened"},"can":["cancel","stop"]}"#)?.canStop == true)
        #expect(menu(#"{"v":1,"players":[],"last":{"id":7,"state":"opened"}}"#)?.canStop == false)
        #expect(menu(#"{"v":1,"players":[],"can":["cancel","stop"]}"#)?.canStop == false)
    }
}
