#if canImport(Security)
import Foundation
import Security

/// This device's adb identity: an RSA 2048 key and a self signed certificate for it. The TV learns the public key
/// during pairing and then accepts a TLS client with that key. It lets this device run commands on every TV it paired
/// with, so it stays in the Keychain of this device only and is never logged.
public struct AdbIdentity: @unchecked Sendable {
    public let identity: SecIdentity
    public let publicKey: AdbPublicKey
    private let privateKey: SecKey

    public init?(_ identity: SecIdentity) {
        var key: SecKey?, certificate: SecCertificate?
        guard SecIdentityCopyPrivateKey(identity, &key) == errSecSuccess, let key,
              SecIdentityCopyCertificate(identity, &certificate) == errSecSuccess, let certificate,
              let half = SecCertificateCopyKey(certificate), let pkcs1 = SecKeyCopyExternalRepresentation(half, nil) as Data?,
              let publicKey = AdbPublicKey(pkcs1: pkcs1) else { return nil }
        self.identity = identity
        self.publicKey = publicKey
        privateKey = key
    }

    /// The certificate for a key, signed with it.
    static func certificate(for key: SecKey, commonName: String, serial: Data = AdbCertificate.serial()) throws -> Data {
        guard let half = SecKeyCopyPublicKey(key), let pkcs1 = SecKeyCopyExternalRepresentation(half, nil) as Data?,
              let publicKey = AdbPublicKey(pkcs1: pkcs1) else { throw AdbError("The key could not be read.") }
        return try AdbCertificate.der(key: publicKey, commonName: commonName, serial: serial) {
            try run(SecKeyCreateSignature(key, .rsaSignatureMessagePKCS1v15SHA256, $0 as CFData, nil))
        }
    }

    private static func run(_ result: CFData?) throws -> Data {
        guard let result else { throw AdbError("The key on this device did not work.") }
        return result as Data
    }

    /// Reads what Visor encrypted to this key (RSA OAEP, SHA-256 also for MGF1).
    static func decrypt(_ data: Data, with key: SecKey) throws -> Data {
        try run(SecKeyCreateDecryptedData(key, .rsaEncryptionOAEPSHA256, data as CFData, nil))
    }

    /// Signs an AUTH token the old way: PKCS#1 v1.5 as if the token were a SHA-1 digest.
    static func signToken(_ token: Data, with key: SecKey) throws -> Data {
        guard token.count == 20 else { throw AdbError("The TV's token has the wrong size.") }
        return try run(SecKeyCreateSignature(key, .rsaSignatureDigestPKCS1v15SHA1, token as CFData, nil))
    }

    public func decrypt(_ data: Data) throws -> Data { try Self.decrypt(data, with: privateKey) }

    func auth(name: String) -> AdbAuth {
        AdbAuth(publicKeyLine: publicKey.line(name: name)) { try Self.signToken($0, with: self.privateKey) }
    }

    // MARK: - Keychain

    private static let tag = Data("com.nokoding.visorlink.adb".utf8)
    /// Also the name in the certificate.
    private static let label = "Visor Link ADB"

    private static func keyQuery() -> [String: Any] {
        [kSecClass as String: kSecClassKey, kSecAttrApplicationTag as String: tag]
    }

    /// The saved identity, nil when there is none.
    public static func saved() -> AdbIdentity? {
        var q = keyQuery()
        q[kSecReturnRef as String] = true
        var out: CFTypeRef?
        guard SecItemCopyMatching(q as CFDictionary, &out) == errSecSuccess, let out,
              let half = SecKeyCopyPublicKey(out as! SecKey), let mine = SecKeyCopyExternalRepresentation(half, nil) as Data?,
              let publicKey = AdbPublicKey(pkcs1: mine) else { return nil }
        let all: [String: Any] = [kSecClass as String: kSecClassIdentity, kSecReturnRef as String: true, kSecMatchLimit as String: kSecMatchLimitAll]
        var list: CFTypeRef?
        guard SecItemCopyMatching(all as CFDictionary, &list) == errSecSuccess, let found = list as? [AnyObject] else { return nil }
        for item in found {
            if let id = AdbIdentity(item as! SecIdentity), id.publicKey == publicKey { return id }
        }
        return nil
    }

    /// The saved identity, or a new one. Making a key takes a moment, so call it off the main thread.
    public static func load() throws -> AdbIdentity {
        if let id = saved() { return id }
        forget()
        let wanted: [String: Any] = [
            kSecAttrKeyType as String: kSecAttrKeyTypeRSA,
            kSecAttrKeySizeInBits as String: 2048,
            kSecPrivateKeyAttrs as String: [
                kSecAttrIsPermanent as String: true,
                kSecAttrApplicationTag as String: tag,
                kSecAttrLabel as String: label,
                kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
            ] as [String: Any],
        ]
        guard let key = SecKeyCreateRandomKey(wanted as CFDictionary, nil) else { throw AdbError("A key could not be made on this device.") }
        let der = try certificate(for: key, commonName: label)
        guard let certificate = SecCertificateCreateWithData(nil, der as CFData) else { throw AdbError("The certificate could not be made.") }
        let add: [String: Any] = [kSecClass as String: kSecClassCertificate, kSecValueRef as String: certificate, kSecAttrLabel as String: label]
        let status = SecItemAdd(add as CFDictionary, nil)
        guard status == errSecSuccess || status == errSecDuplicateItem else { throw AdbError("The certificate could not be saved (\(status)).") }
        guard let id = saved() else { throw AdbError("The key could not be saved on this device.") }
        return id
    }

    /// Deletes the key. Every TV then needs pairing again. True when something was deleted.
    @discardableResult public static func forget() -> Bool {
        let certificate: [String: Any] = [kSecClass as String: kSecClassCertificate, kSecAttrLabel as String: label]
        let a = SecItemDelete(certificate as CFDictionary) == errSecSuccess
        let b = SecItemDelete(keyQuery() as CFDictionary) == errSecSuccess
        return a || b
    }
}
#endif
