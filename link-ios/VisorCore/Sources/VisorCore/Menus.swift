import Foundation

/// Where each of Visor's one tap jobs lives in the app's menus, and what its page says.
/// The ids and routes are Visor's, the pages are this app's.
public enum StepPlace: Equatable, Sendable {
    /// The TV's own page.
    case yourTV
    case deckSetup
    /// Diagnostics → Checks.
    case check
    /// Diagnostics → Share.
    case share
    /// Developer Tools → Visor's ADB.
    case deckADB
    /// The guide for this device's alerts.
    case alertsGuide
    /// Diagnostics → More: something this app does not know and cannot place.
    case more

    private static let known: [String: StepPlace] = [
        "test.mouse": .check, "test.play": .check, "test.iphone": .check, "test.iphone.broadcast": .alertsGuide,
        "adb.pair": .deckADB, "adb.connect": .deckADB, "open.adblab": .deckADB,
        "open.remotes": .yourTV, "open.wireless": .yourTV, "deck.restart": .yourTV,
        "tv.picture": .share, "tv.report": .share,
    ]

    /// A step this app does not know yet still shows up: first by the start of its id, then by what it gives, then by
    /// Visor's group, and at last under Diagnostics.
    public static func of(id: String, group: String, gives: String) -> StepPlace {
        if let p = known[id] { return p }
        let family = id.split(separator: ".").first.map(String.init) ?? ""
        switch family {
        case "setup": return .deckSetup
        case "test": return .check
        case "adb": return .deckADB
        case "open", "deck": return .yourTV
        default: break
        }
        if gives == "image" || gives == "zip" { return .share }
        switch group {
        case "setup": return .deckSetup
        case "tests": return .check
        default: return .more
        }
    }
}

public extension TVStep {
    var place: StepPlace { StepPlace.of(id: id, group: group, gives: gives) }
}

public extension TVStepList {
    /// The steps of one page, in Visor's order.
    func steps(in place: StepPlace) -> [TVStep] { steps.filter { $0.place == place } }
}

/// What the page of one step says. Known steps have our words, others keep the TV's.
public struct StepPage: Equatable, Sendable {
    public let title: String
    /// One sentence on what it does.
    public let about: String
    public let button: String
    /// What to do when it failed.
    public let failed: String
    public let symbol: String

    public static let checks = ["test.mouse", "test.play", "test.iphone"]
    public static let shares = ["tv.picture", "tv.report"]

    public static func of(_ id: String, title: String = "", about: String = "") -> StepPage {
        switch id {
        case "test.mouse":
            StepPage(title: "Mouse and Keyboard", about: "Visor tries the pointer and the keyboard on the TV and says what worked.", button: "Run",
                     failed: "Run Set Up Everything in Settings → Visor Setup, then run this again.", symbol: "computermouse")
        case "test.play":
            StepPage(title: "Play on TV", about: "The TV plays a short clip in a player you pick.", button: "Run",
                     failed: "Install VLC, MX Player or Nova on the TV, then run this again.", symbol: "play.tv")
        case "test.iphone":
            StepPage(title: "iPhone and iPad Alerts", about: "Shows whether the TV can read this device's notifications over Bluetooth.", button: "Run",
                     failed: "Open Settings → Notifications → iPhone and iPad Alerts and go through it again.", symbol: "bell.badge")
        case "setup.all":
            StepPage(title: "Set Up Everything", about: "Every setup line, one after the other.", button: "Run",
                     failed: "Open the line that failed below and run it on its own.", symbol: "wrench.and.screwdriver")
        case "tv.picture":
            StepPage(title: "TV Picture", about: "One picture of what the TV shows now, so look at what is on the screen before you share it.", button: "Take Picture",
                     failed: "Keep the TV awake, then take it again. Some apps block pictures of their screen.", symbol: "photo")
        case "tv.report":
            StepPage(title: "TV Report", about: "One zip with what is needed to find a fault, with addresses, names and codes taken out.", button: "Make Report",
                     failed: "Make it again. If it keeps failing, connect Visor's ADB in Developer Tools.", symbol: "doc.zipper")
        case "deck.restart":
            StepPage(title: "Restart Visor", about: "Closes Visor on the TV and opens it again.", button: "Restart", failed: "Try again with the TV awake.", symbol: "arrow.clockwise")
        case "open.remotes":
            StepPage(title: "Bluetooth Devices", about: "Opens Remotes and Accessories on the TV.", button: "Open", failed: "Open it with the TV's remote.", symbol: "dot.radiowaves.left.and.right")
        case "open.wireless":
            StepPage(title: "Developer Options", about: "Opens Developer options on the TV.", button: "Open", failed: "Open it with the TV's remote.", symbol: "hammer")
        case "adb.pair":
            StepPage(title: "Pair Visor's ADB", about: "Starts the pairing on the TV, then follow what the TV says.", button: "Start",
                     failed: "Turn Wireless debugging on at the TV, then start again.", symbol: "link")
        case "adb.connect":
            StepPage(title: "Connect Visor's ADB", about: "Connects Visor to its own TV again.", button: "Connect",
                     failed: "Turn Wireless debugging on at the TV, or pair again.", symbol: "cable.connector")
        case "open.adblab":
            StepPage(title: "Open ADB LAB", about: "Opens ADB LAB on the TV.", button: "Open", failed: "Open it with the TV's remote.", symbol: "flask")
        default:
            StepPage(title: title.isEmpty ? id : title, about: about, button: "Run", failed: "Look at the TV, then run it again.", symbol: "questionmark.circle")
        }
    }
}

/// The live lines under the rows of Settings.
public enum MenuState {
    /// `outcomes`: whether each check run since the app opened failed. `kept`: the last result lines the TV holds.
    public static func diagnostics(outcomes: [Bool], kept: [String]) -> String {
        let failed = outcomes.count { $0 }
        if failed > 0 { return failed == 1 ? "1 check failed" : "\(failed) checks failed" }
        if !outcomes.isEmpty { return "Last check passed" }
        return kept.contains { !$0.isEmpty && $0.uppercased() != "NOT RUN YET" } ? "Run before" : "Never run"
    }

    /// Visor does not say which setup lines are done, so this only counts what is known: the guide it still needs, or that
    /// Set Up Everything worked from here.
    public static func deckSetup(list: TVStepList?, ranAll: Bool) -> String {
        guard let list else { return ranAll ? "Done" : "Not checked yet" }
        if !list.allowed || list.adb == "unpaired" || list.adb == "wifioff" { return "Needs a first setup" }
        if ranAll { return "Done" }
        let n = list.steps(in: .deckSetup).count { $0.id != "setup.all" }
        return n == 1 ? "1 step" : "\(n) steps"
    }
}
