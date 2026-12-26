import Foundation

/// Where pairing or connecting is, for the screen.
public enum AdbStep: Int, CaseIterable, Sendable {
    case looking = 1, key, reaching, securing, code, finding, greeting

    public var words: String {
        switch self {
        case .looking: "Looking for the pop up on the TV"
        case .key: "Getting this device's key"
        case .reaching: "Reaching the TV"
        case .securing: "Making the connection secure"
        case .code: "Checking the code with the TV"
        case .finding: "Looking for the TV's connect port"
        case .greeting: "Saying hello to the TV"
        }
    }

    /// Short, to read out when it stops here.
    public var code: String { "S\(rawValue)" }
}

/// Every ADB failure as one plain sentence of what is wrong, what to tap next and a short code to read out.
public enum AdbTrouble {
    public enum Doing: Sendable { case pairing, connecting, running }

    public static let notConnected = StepTrouble("Not connected. Tap Connect, then run it again.", "A-OFF")

    public static func from(_ error: Error, _ doing: Doing) -> StepTrouble {
        guard let e = error as? AdbError else {
            return StepTrouble("Something went wrong on this device (\(type(of: error))). Tap Connect again.", "A-APP")
        }
        let again = doing == .pairing ? "Tap Pair again." : "Tap Connect."
        switch e.kind {
        case .blocked:
            return StepTrouble("This device could not get to the TV. Check it is on the TV's Wi-Fi and that Local Network is on in Settings → Apps → Visor Link, then \(doing == .pairing ? "tap Pair" : "tap Connect").", "A-NET")
        case .unreachable:
            return doing == .pairing
                ? StepTrouble("Nothing answered on the pairing port. Keep the pairing pop up open on the TV, then tap Find Pairing Port and Pair.", "A-PPORT")
                : StepTrouble("Nothing answered on that port, it changes each time Wireless debugging is switched on. Tap Connect.", "A-CPORT")
        case .tls:
            return doing == .pairing
                ? StepTrouble("The pairing port did not take the secure connection. Check it is the port from the pop up, then tap Pair.", "A-PTLS")
                : StepTrouble("The TV does not know this device yet. Type the TV's code below and tap Pair With Code.", "A-CTLS")
        case .wrongCode:
            return StepTrouble("The TV did not take the code. Open Pair Device with Pairing Code on the TV again, then tap Pair.", "A-WRONG")
        case .timeout:
            return StepTrouble("The TV stopped answering. Check that it is on, then \(again.lowercasedFirst)", "A-QUIET")
        case .closed:
            if e == .stopped { return StepTrouble("Stopped. \(again)", "A-STOP") }
            return StepTrouble("The TV closed the connection. \(again)", "A-SHUT")
        case .notTLS:
            return StepTrouble("That port does not take a secure connection. \(again)", "A-PLAIN")
        case .other:
            let words = e.words.hasSuffix(".") ? e.words : e.words + "."
            return StepTrouble("\(words) \(again)", "A-ADB")
        }
    }
}

private extension String {
    var lowercasedFirst: String { prefix(1).lowercased() + dropFirst() }
}
