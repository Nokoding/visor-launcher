import Foundation
import Testing
@testable import VisorCore

@Suite struct MenuTests {
    /// Every id the TV has.
    @Test func everyIdHasItsPage() {
        let spec: [String: (String, StepPlace)] = [
            "test.mouse": ("tests", .check), "test.play": ("tests", .check), "test.iphone": ("tests", .check),
            "test.iphone.broadcast": ("tests", .alertsGuide), "setup.all": ("setup", .deckSetup), "setup.overlay": ("setup", .deckSetup),
            "adb.pair": ("fix", .deckADB), "adb.connect": ("fix", .deckADB), "open.adblab": ("fix", .deckADB),
            "open.remotes": ("fix", .yourTV), "open.wireless": ("fix", .yourTV), "deck.restart": ("fix", .yourTV),
            "tv.picture": ("fix", .share), "tv.report": ("fix", .share),
        ]
        for (id, want) in spec { #expect(StepPlace.of(id: id, group: want.0, gives: "text") == want.1, "\(id)") }
        for name in ["secure", "listener", "screenon", "mic", "bluetooth", "install", "usage", "restricted", "idle", "bg", "bucket"] {
            #expect(StepPlace.of(id: "setup.\(name)", group: "setup", gives: "text") == .deckSetup)
        }
    }

    @Test func unknownIdsStillShow() {
        #expect(StepPlace.of(id: "setup.new", group: "x", gives: "text") == .deckSetup)
        #expect(StepPlace.of(id: "test.new", group: "x", gives: "text") == .check)
        #expect(StepPlace.of(id: "open.new", group: "fix", gives: "text") == .yourTV)
        #expect(StepPlace.of(id: "adb.new", group: "fix", gives: "text") == .deckADB)
        #expect(StepPlace.of(id: "tv.video", group: "fix", gives: "zip") == .share)
        #expect(StepPlace.of(id: "new", group: "tests", gives: "text") == .check)
        #expect(StepPlace.of(id: "new", group: "setup", gives: "text") == .deckSetup)
        #expect(StepPlace.of(id: "tv.new", group: "fix", gives: "text") == .more)
        #expect(StepPage.of("tv.new", title: "Something", about: "New.").title == "Something")
    }

    @Test func noPageSaysTheOldName() {
        for id in StepPage.checks + StepPage.shares + ["deck.restart", "open.remotes", "open.wireless", "adb.pair", "adb.connect", "open.adblab"] {
            let p = StepPage.of(id)
            #expect(!p.about.isEmpty && !p.failed.isEmpty && !(p.title + p.about + p.failed).contains("TV Steps"), "\(id)")
        }
        #expect(!TVSteps.tooOld.words.contains("TV Steps"))
    }

    @Test func states() throws {
        #expect(MenuState.diagnostics(outcomes: [], kept: ["", "NOT RUN YET"]) == "Never run")
        #expect(MenuState.diagnostics(outcomes: [], kept: ["WORKED IN VLC"]) == "Run before")
        #expect(MenuState.diagnostics(outcomes: [false], kept: []) == "Last check passed")
        #expect(MenuState.diagnostics(outcomes: [false, true], kept: []) == "1 check failed")
        #expect(MenuState.deckSetup(list: nil, ranAll: false) == "Not checked yet")
        let list = try #require(TVStepList.read(Data(#"{"allowed":true,"adb":"ready","steps":[{"id":"setup.all","group":"setup"},{"id":"setup.mic","group":"setup"}]}"#.utf8)))
        #expect(MenuState.deckSetup(list: list, ranAll: false) == "1 step" && MenuState.deckSetup(list: list, ranAll: true) == "Done")
        #expect(list.steps(in: .deckSetup).count == 2)
        let new = try #require(TVStepList.read(Data(#"{"allowed":false,"adb":"ready","steps":[]}"#.utf8)))
        #expect(MenuState.deckSetup(list: new, ranAll: true) == "Needs a first setup")
    }
}
