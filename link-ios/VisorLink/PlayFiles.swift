import AVFoundation
import CoreTransferable
import UniformTypeIdentifiers
import VisorCore

/// The copies this app serves, in its own temporary folder. Never more than the one that was chosen last.
nonisolated enum PlayFolder {
    static var root: URL { URL.temporaryDirectory.appending(path: "play", directoryHint: .isDirectory) }

    static func fresh() throws -> URL {
        let f = root.appending(path: UUID().uuidString, directoryHint: .isDirectory)
        try FileManager.default.createDirectory(at: f, withIntermediateDirectories: true)
        return f
    }

    /// On the same disk a copy takes no time and no room.
    static func keep(_ from: URL, move: Bool = false) throws -> URL {
        let to = try fresh().appending(path: from.lastPathComponent)
        if move { try FileManager.default.moveItem(at: from, to: to) } else { try FileManager.default.copyItem(at: from, to: to) }
        return to
    }

    /// A file of another app or of iCloud Drive: asked for the polite way, which downloads it first.
    @concurrent
    static func keep(coordinated from: URL, move: Bool) async -> URL? {
        let open = from.startAccessingSecurityScopedResource()
        defer { if open { from.stopAccessingSecurityScopedResource() } }
        if move { return try? keep(from, move: true) }
        var out: URL?, problem: NSError?
        NSFileCoordinator().coordinate(readingItemAt: from, options: [], error: &problem) { readable in
            out = try? keep(readable)
        }
        return out
    }

    static func remove(_ file: URL) { try? FileManager.default.removeItem(at: file.deletingLastPathComponent()) }
    static func clear() { try? FileManager.default.removeItem(at: root) }
}

/// A video out of Photos, as the file it is.
nonisolated struct PickedMovie: Transferable {
    let file: URL

    static var transferRepresentation: some TransferRepresentation {
        // what arrives is gone again after this, so it is copied here
        FileRepresentation(importedContentType: .movie) { got in PickedMovie(file: try PlayFolder.keep(got.file)) }
    }
}

nonisolated enum PlayPicture {
    /// What the video track says about itself. Empty for a file iOS cannot read: the TV's player may still play it.
    @concurrent
    static func look(_ url: URL) async -> PlayFile.Picture {
        var p = PlayFile.Picture()
        let asset = AVURLAsset(url: url)
        guard let track = try? await asset.loadTracks(withMediaType: .video).first,
              let (size, formats, marks) = try? await track.load(.naturalSize, .formatDescriptions, .mediaCharacteristics) else { return p }
        p.width = Int(abs(size.width).rounded())
        p.height = Int(abs(size.height).rounded())
        p.hdr = marks.contains(.containsHDRVideo)
        for f in formats {
            let code = CMFormatDescriptionGetMediaSubType(f)
            let name = String((0..<4).map { Character(UnicodeScalar(UInt8(truncatingIfNeeded: code >> (24 - 8 * $0)))) })
            if name == "dvh1" || name == "dvhe" { p.dolbyVision = true }
            if name.hasPrefix("ap") { p.proRes = true }
            let atoms = CMFormatDescriptionGetExtension(f, extensionKey: kCMFormatDescriptionExtension_SampleDescriptionExtensionAtoms) as? [String: Any]
            if let a = atoms?["hvcC"] as? Data, PlayFile.tenBit(hvcC: a) { p.tenBit = true }
            if let a = atoms?["avcC"] as? Data, PlayFile.tenBit(avcC: a) { p.tenBit = true }
        }
        return p
    }
}

enum PlayConvert {
    /// Full HD, H.264, 8 bit, ordinary colors, in an mp4: what every cheap TV box plays. Nil when it failed or was cancelled.
    static func run(_ file: URL, progress: @escaping @MainActor (Double) -> Void) async -> URL? {
        guard let session = AVAssetExportSession(asset: AVURLAsset(url: file), presetName: AVAssetExportPreset1920x1080),
              let folder = try? PlayFolder.fresh() else { return nil }
        let out = folder.appending(path: file.deletingPathExtension().lastPathComponent + ".mp4")
        session.shouldOptimizeForNetworkUse = true
        let watch = Task {
            for await state in session.states(updateInterval: 0.3) {
                if case .exporting(let p) = state { progress(p.fractionCompleted) }
            }
        }
        defer { watch.cancel() }
        do { try await session.export(to: out, as: .mp4) } catch {
            PlayFolder.remove(out)
            return nil
        }
        return out
    }
}
