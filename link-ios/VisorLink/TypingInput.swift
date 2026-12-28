import SwiftUI
import VisorCore

/// Opens this device's keyboard and passes every key on as it is pressed. It holds no text at all, so there is nothing to
/// keep, correct or suggest from. Hardware keyboards come the same way.
struct TypingInput: UIViewRepresentable {
    let open: Bool
    let kind: TVField.Kind
    let remote: Remote

    func makeUIView(context: Context) -> Field {
        let view = Field()
        remote.ground = view
        return view
    }

    func updateUIView(_ view: Field, context: Context) {
        view.remote = remote
        view.fit(kind)
        let open = open
        // not while SwiftUI is updating: this changes state
        Task {
            if open && !view.isFirstResponder { _ = view.becomeFirstResponder() }
            if !open && view.isFirstResponder { _ = view.resignFirstResponder() }
        }
    }

    static func dismantleUIView(_ view: Field, coordinator: ()) { _ = view.resignFirstResponder() }

    final class Field: UIView, UIKeyInput {
        weak var remote: Remote?

        var autocorrectionType = UITextAutocorrectionType.no
        var autocapitalizationType = UITextAutocapitalizationType.none
        var spellCheckingType = UITextSpellCheckingType.no
        var smartQuotesType = UITextSmartQuotesType.no
        var smartDashesType = UITextSmartDashesType.no
        var smartInsertDeleteType = UITextSmartInsertDeleteType.no
        var inlinePredictionType = UITextInlinePredictionType.no
        var keyboardAppearance = UIKeyboardAppearance.dark
        var keyboardType = UIKeyboardType.default
        var returnKeyType = UIReturnKeyType.default
        var isSecureTextEntry = false

        private var kind = TVField.Kind.text

        /// The keys for the field on the TV.
        func fit(_ new: TVField.Kind) {
            guard new != kind else { return }
            kind = new
            keyboardType = switch new {
            case .number: .numberPad
            case .web: .URL
            default: .default
            }
            returnKeyType = new == .search ? .search : new == .web ? .go : .default
            isSecureTextEntry = new == .password
            fillBar()
            if isFirstResponder { reloadInputViews() }
        }

        /// Keys held on a hardware keyboard, by key code.
        private var held: [Int: [UInt16]] = [:]

        override var canBecomeFirstResponder: Bool { true }

        /// Always true, so delete is always passed on.
        var hasText: Bool { true }
        func insertText(_ text: String) { remote?.typed(text) }
        func deleteBackward() { remote?.press(Keys.delete) }

        override func becomeFirstResponder() -> Bool {
            let done = super.becomeFirstResponder()
            if done { remote?.keyboard(true) }
            return done
        }

        override func resignFirstResponder() -> Bool {
            let done = super.resignFirstResponder()
            if done {
                held = [:]
                remote?.keyboard(false)
            }
            return done
        }

        private lazy var bar: UIToolbar = {
            let bar = UIToolbar(frame: CGRect(x: 0, y: 0, width: 320, height: 48))
            let swipe = UISwipeGestureRecognizer(target: self, action: #selector(swiped))
            swipe.direction = .down
            bar.addGestureRecognizer(swipe)
            return bar
        }()

        private func fillBar() {
            let done = UIBarButtonItem(title: "Done", primaryAction: UIAction { [weak self] _ in _ = self?.resignFirstResponder() })
            // the number pad has no return key
            let enter = UIBarButtonItem(title: "Enter", primaryAction: UIAction { [weak self] _ in self?.remote?.press(Keys.enter) })
            bar.items = kind == .number ? [enter, .flexibleSpace(), done] : [.flexibleSpace(), done]
        }

        override init(frame: CGRect) {
            super.init(frame: frame)
            fillBar()
        }

        @available(*, unavailable)
        required init?(coder: NSCoder) { fatalError() }

        override var inputAccessoryView: UIView? { bar }

        @objc private func swiped() { _ = resignFirstResponder() }

        /// Keys that type nothing: arrows, Escape, Tab and the like, and everything held with Control or Command.
        private static let silent: Set<Int> = [0x29, 0x2B, 0x4A, 0x4B, 0x4C, 0x4D, 0x4E, 0x4F, 0x50, 0x51, 0x52]

        override func pressesBegan(_ presses: Set<UIPress>, with event: UIPressesEvent?) {
            var rest = presses
            for press in presses {
                guard let key = press.key else { continue }
                let code = key.keyCode.rawValue, mods = key.modifierFlags
                let shortcut = mods.contains(.control) || mods.contains(.command)
                // a modifier on its own goes with the key it is held for
                guard (0x04...0xDD).contains(code), shortcut || Self.silent.contains(code) else { continue }
                var keys: [UInt16] = []
                // Command is what Control is on the TV
                if shortcut { keys.append(Keys.control) }
                if mods.contains(.shift) { keys.append(Keys.shift) }
                if mods.contains(.alternate) { keys.append(Keys.alt) }
                keys.append(UInt16(code))
                held[code] = keys
                for k in keys { remote?.key(k, down: true) }
                rest.remove(press)
            }
            if !rest.isEmpty { super.pressesBegan(rest, with: event) }
        }

        override func pressesEnded(_ presses: Set<UIPress>, with event: UIPressesEvent?) {
            let rest = release(presses)
            if !rest.isEmpty { super.pressesEnded(rest, with: event) }
        }

        override func pressesCancelled(_ presses: Set<UIPress>, with event: UIPressesEvent?) {
            let rest = release(presses)
            if !rest.isEmpty { super.pressesCancelled(rest, with: event) }
        }

        private func release(_ presses: Set<UIPress>) -> Set<UIPress> {
            var rest = presses
            for press in presses {
                guard let code = press.key?.keyCode.rawValue, let keys = held.removeValue(forKey: code) else { continue }
                for k in keys.reversed() { remote?.key(k, down: false) }
                rest.remove(press)
            }
            return rest
        }
    }
}
