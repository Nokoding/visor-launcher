/// Plain ASCII checks for everything that comes from outside.
extension StringProtocol {
    private func only(_ ok: (UInt8) -> Bool) -> Bool { !isEmpty && utf8.allSatisfy(ok) }

    var isDigits: Bool { only(\.isDigit) }
    var isLowerHex: Bool { only { $0.isDigit || (97...102).contains($0) } }
    var isHex: Bool { only { $0.isDigit || (97...102).contains($0) || (65...70).contains($0) } }
    func isPlain(and more: String) -> Bool { only { $0.isDigit || $0.isLetter || more.utf8.contains($0) } }
    var startsWithLetter: Bool { utf8.first?.isLetter ?? false }
}

extension UInt8 {
    var isDigit: Bool { (48...57).contains(self) }
    var isLetter: Bool { (65...90).contains(self) || (97...122).contains(self) }
}
