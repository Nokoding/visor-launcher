import SwiftUI
import UIKit
import VisorCore

/// Play on TV in the share sheet. iOS makes this one by its name in Share-Info.plist.
@objc(ShareController)
final class ShareController: UIViewController {
    private let model = ShareModel()

    override func viewDidLoad() {
        super.viewDidLoad()
        model.close = { [weak self] in self?.extensionContext?.completeRequest(returningItems: nil, completionHandler: nil) }
        model.open = { [weak self] link in await self?.openApp(link) ?? false }
        let host = UIHostingController(rootView: ShareView(model: model))
        addChild(host)
        host.view.frame = view.bounds
        host.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        view.addSubview(host.view)
        host.didMove(toParent: self)
        let items = extensionContext?.inputItems.compactMap { $0 as? NSExtensionItem } ?? []
        model.start(items.flatMap { $0.attachments ?? [] })
    }

    /// Apple promises no way for a share extension to open its app. This one, asking the app object at the end of the chain,
    /// is reported to work on iOS 26 and 27. When it does not, the screen says to open the app by hand, which finds the video too.
    private func openApp(_ link: String) async -> Bool {
        guard let url = URL(string: link) else { return false }
        var next: UIResponder? = self
        while let r = next {
            if let app = r as? UIApplication { return await app.open(url) }
            next = r.next
        }
        return false
    }
}
