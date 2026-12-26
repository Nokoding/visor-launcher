import Foundation

/// The provisioning profile inside a signed app. The tool that signed it may have named the shared folder in its own way,
/// and that name is in here.
public struct Profile: Equatable, Sendable {
    /// The app groups it allows.
    public let groups: [String]

    /// Reads embedded.mobileprovision: a signed envelope with a plain XML plist in it.
    public init?(_ data: Data) {
        guard let a = data.range(of: Data("<?xml".utf8)), let b = data.range(of: Data("</plist>".utf8), in: a.lowerBound..<data.endIndex),
              let plist = try? PropertyListSerialization.propertyList(from: data.subdata(in: a.lowerBound..<b.upperBound), format: nil) as? [String: Any] else { return nil }
        groups = (plist["Entitlements"] as? [String: Any])?["com.apple.security.application-groups"] as? [String] ?? []
    }
}
