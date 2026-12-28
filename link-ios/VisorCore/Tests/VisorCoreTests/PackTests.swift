import Foundation
import Testing
@testable import VisorCore

@Suite struct PackTests {
    static let answer = Data(#"""
    {"v":1,"budget":67108864,"used":1234567,"free":65874297,"maxPresets":8,"active":"a1b2c3d4e5f6","zip":1,
     "caps":{"sound":1048576},"presets":[{"id":"a1b2c3d4e5f6","name":"Night Drive","bytes":900123,"used":1732600000000,
     "favorite":true,"active":true,"slots":["sound.note","sound.select","icon.com.netflix.ninja","theme"]}]}
    """#.utf8)

    @Test func state() throws {
        let s = try #require(PackState.read(Self.answer))
        #expect(s.takesZips && s.presets.count == 1 && s.presets[0].isUsable && s.presets[0].summary == "Sounds, icons and theme")
        #expect(s.presets[0].contents.map(\.count) == [2, 1, 1])
        #expect(PackState.read(Data("{}".utf8)) == nil)
    }

    @Test func zips() throws {
        #expect(try #require(PackState.read(Self.answer)).zips == nil)
        let s = try #require(PackState.read(Data(#"""
        {"budget":1,"used":0,"maxPresets":8,"active":"","presets":[],"zip":1,"zips":[
          {"id":"s3f9a0c41b7de","name":"Soft-Clicks","kind":"sound","bytes":412233,"active":true,"author":"Someone","version":"1.2","from":"Soft-Clicks"},
          {"id":"w3f9a0c41b7de","kind":"model"},
          {"id":"vl-../x","name":"bad","kind":"sound"}]}
        """#.utf8)))
        let z = try #require(s.zips)
        #expect(z.count == 3 && z[0].isUsable && z[0].kindWord == "Sound pack" && z[1].isUsable && z[1].kindWord == "model" && !z[2].isUsable)
        #expect(s.inUse == "Soft-Clicks")
        #expect(LinkLog.words("DELETE", "/packs/zips/s3f9a0c41b7de") == "Delete a pack")
        #expect(LinkLog.words("POST", "/packs/zips/s3f9a0c41b7de/activate") == "Use a pack")
    }

    @Test(arguments: ["", "short", "A1B2C3D4E5F6", "a1b2c3d4/../x", "0123456789abcdef0"])
    func badID(_ id: String) { #expect(!Preset(id: id, name: "", bytes: 0, favorite: false, active: false, slots: []).isUsable) }

    @Test func problems() {
        #expect(TVProblem(status: 409, data: Data(#"{"error":"busy","code":"busy"}"#.utf8)).message.contains("another zip"))
        #expect(TVProblem(status: 415, data: Data(#"{"error":"NO SOUNDS IN THE ZIP","code":"install"}"#.utf8)).message == "No sounds in the zip.")
        #expect(TVProblem(status: 500, data: Data("x".utf8)).message == TVResult.error(500).message)
        #expect(TVProblem(status: 401, data: Data()).message == TVResult.removed.message)
    }
}

@Suite struct ZipTests {
    /// A zip with empty files of these names.
    static func zip(_ names: [String], locked: Bool = false) -> Data {
        func le(_ v: Int, _ n: Int) -> [UInt8] { (0..<n).map { UInt8(v >> (8 * $0) & 255) } }
        var out: [UInt8] = [], list: [UInt8] = []
        for n in names {
            let b = Array(n.utf8), flag = locked ? 1 : 0, at = out.count
            out += le(0x0403_4b50, 4) + le(20, 2) + le(flag, 2) + le(0, 20) + le(b.count, 2) + le(0, 2) + b
            list += le(0x0201_4b50, 4) + le(20, 2) + le(20, 2) + le(flag, 2) + le(0, 18) + le(b.count, 2) + le(0, 12) + le(at, 4) + b
        }
        let start = out.count
        return Data(out + list + le(0x0605_4b50, 4) + le(0, 4) + le(names.count, 2) + le(names.count, 2) + le(list.count, 4) + le(start, 4) + le(0, 2))
    }

    static func look(_ d: Data) throws -> ZipPeek.Look {
        let u = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString + ".zip")
        try d.write(to: u)
        defer { try? FileManager.default.removeItem(at: u) }
        return ZipPeek.look(at: u)
    }

    @Test func kinds() throws {
        #expect(try Self.look(Self.zip(["Pack/", "Pack/a.wav", "Pack/b.OGG", "readme.txt"])) == .fine(.sound))
        #expect(try Self.look(Self.zip(["x/pack.json", "x/a.png"])) == .fine(.sound))
        #expect(try Self.look(Self.zip(["w/wallpaper.json", "w/bg.jpg"])) == .fine(.wallpaper))
        #expect(try Self.look(Self.zip(["loop.mp4"])) == .fine(.wallpaper))
        #expect(try Self.look(Self.zip(["i/com.netflix.ninja.png", "i/com.google.android.youtube.tv.webp", "__MACOSX/i/._x.png"])) == .fine(.icon))
        #expect(try Self.look(Self.zip(["a.png", "b.png"])) == .fine(nil))
        #expect(try Self.look(Self.zip(["pack.json", "wallpaper.json"])) == .fine(nil))
    }

    @Test func refused() throws {
        func says(_ d: Data, _ word: String) throws -> Bool {
            if case .problem(let p) = try Self.look(d) { return p.contains(word) }
            return false
        }
        #expect(try says(Data(), "empty"))
        #expect(try says(Data("hello".utf8), "not a zip"))
        #expect(try says(Data("PK and nothing else".utf8), "cannot be read"))
        #expect(try says(Data("PK and nothing else but a longer line".utf8), "cannot be read"))
        #expect(try says(Self.zip([]) , "not a zip") || says(Self.zip([]), "empty"))
        #expect(try says(Self.zip(["folder/", ".DS_Store"]), "empty"))
        #expect(try says(Self.zip(["a.wav"], locked: true), "password"))
        #expect(try says(Self.zip(["one.zip", "two.zip"]), "zips inside"))
        #expect(try says(Self.zip((0...4000).map { "\($0).wav" }), "too many"))
    }

    @Test func cutAnywhere() throws {
        let whole = Self.zip(["a.wav", "b.wav"])
        for n in 0..<whole.count { _ = try Self.look(whole.prefix(n)) }   // must not crash
    }
}
