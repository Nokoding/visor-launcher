#if canImport(AVFAudio) && canImport(ImageIO)
import AudioToolbox
import AVFAudio
import CoreGraphics
import Foundation
import ImageIO

extension Prepare {
    // MARK: - Sound

    /// Reads the source for the converter. Only used inside one call of `sound`, on one thread.
    private final class Source: @unchecked Sendable {
        let file: AVAudioFile, buffer: AVAudioPCMBuffer
        var left: AVAudioFramePosition
        init?(_ f: AVAudioFile, _ most: Double) {
            guard let b = AVAudioPCMBuffer(pcmFormat: f.processingFormat, frameCapacity: 8192) else { return nil }
            file = f
            buffer = b
            left = min(f.length, AVAudioFramePosition(most * f.processingFormat.sampleRate))
        }
        func next() -> AVAudioPCMBuffer? {
            guard left > 0, (try? file.read(into: buffer, frameCount: AVAudioFrameCount(min(8192, left)))) != nil, buffer.frameLength > 0 else { return nil }
            left -= AVAudioFramePosition(buffer.frameLength)
            return buffer
        }
    }

    /// Any sound Apple can read becomes AAC, at most 10 seconds, a ringtone 30.
    static func sound(_ from: URL, _ slot: Slot, _ to: URL) throws -> Done {
        let cannot = Problem("This sound cannot be read or converted.")
        guard let input = try? AVAudioFile(forReading: from), input.length > 0 else { throw cannot }
        let most = slot.isCall ? 30.0 : 10.0, own = input.processingFormat
        let seconds = Double(input.length) / own.sampleRate
        let channels = min(2, Int(own.channelCount)), rate = 44_100.0
        let file = to.appendingPathExtension("m4a")
        // always 44.1 kHz: the encoder refuses these bitrates at lower rates
        let bits = bitrate(call: slot.isCall, channels: channels, seconds: min(seconds, most))
        do {
            guard let format = AVAudioFormat(standardFormatWithSampleRate: rate, channels: AVAudioChannelCount(channels)),
                  let change = AVAudioConverter(from: own, to: format), let source = Source(input, most) else { throw cannot }
            // the file is finished when it is let go
            do {
                let output = try AVAudioFile(forWriting: file, settings: [AVFormatIDKey: kAudioFormatMPEG4AAC, AVSampleRateKey: rate,
                                                                         AVNumberOfChannelsKey: channels, AVEncoderBitRateKey: bits],
                                             commonFormat: .pcmFormatFloat32, interleaved: false)
                var more = true
                while more {
                    guard let out = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: 8192) else { throw cannot }
                    var why: NSError?
                    let state = change.convert(to: out, error: &why) { _, tells in
                        let b = source.next()
                        tells.pointee = b == nil ? .endOfStream : .haveData
                        return b
                    }
                    if state == .error { throw cannot }
                    if out.frameLength > 0 { try output.write(from: out) }
                    more = state == .haveData
                }
            }
        } catch {
            try? FileManager.default.removeItem(at: file)
            throw cannot
        }
        let d = try done(file, "m4a", "")
        guard d.bytes <= slot.cap else { throw Problem("The sound is too big, even after converting.") }
        return Done(url: d.url, ending: d.ending, bytes: d.bytes, how: seconds > most ? "Converted and cut to \(Int(most)) seconds" : "Converted")
    }

    // MARK: - Picture

    static func picture(_ from: URL, _ slot: Slot, _ to: URL, _ size: Int) throws -> Done {
        let cannot = Problem("This picture cannot be read.")
        guard let source = CGImageSourceCreateWithURL(from as CFURL, nil), let info = CGImageSourceCopyPropertiesAtIndex(source, 0, nil) as? [CFString: Any],
              let w = info[kCGImagePropertyPixelWidth] as? Int, let h = info[kCGImagePropertyPixelHeight] as? Int, w > 0, h > 0 else { throw cannot }
        let icon = slot.kind == .icon, turned = info[kCGImagePropertyOrientation] as? Int ?? 1
        let real = switch CGImageSourceGetType(source) as String? { case "public.png": "png"; case "public.jpeg": "jpg"; case "org.webmproject.webp": "webp"; default: "" }
        let (mw, mh) = icon ? (384, 384) : (1920, 1080)
        if let e = slot.ending(real), turned == 1, w <= mw, h <= mh, size <= (icon ? slot.cap : 2 << 20) { return try keep(from, to, e, "Sent as it is") }
        // a picture taken upright is stored on its side
        var (tw, th) = turned > 4 ? fit(h, w, into: mw, mh) : fit(w, h, into: mw, mh)
        var quality = 0.88
        for _ in 0..<8 {
            guard let small = CGImageSourceCreateThumbnailAtIndex(source, 0, [
                kCGImageSourceCreateThumbnailFromImageAlways: true, kCGImageSourceCreateThumbnailWithTransform: true,
                kCGImageSourceThumbnailMaxPixelSize: max(tw, th)] as CFDictionary) else { throw cannot }
            let clear = switch small.alphaInfo { case .none, .noneSkipFirst, .noneSkipLast: false; default: true }
            let png = icon || clear, data = NSMutableData()
            guard let out = CGImageDestinationCreateWithData(data, (png ? "public.png" : "public.jpeg") as CFString, 1, nil) else { throw cannot }
            // sRGB, because Android does not look at the color profile of a wide photo
            CGImageDestinationAddImage(out, plain(small, png), (png ? [:] : [kCGImageDestinationLossyCompressionQuality: quality]) as CFDictionary)
            guard CGImageDestinationFinalize(out) else { throw cannot }
            if data.length <= slot.cap {
                guard data.write(to: to, atomically: true) else { throw Problem("The picture could not be saved.") }
                return try done(to, png ? "png" : "jpg", "\(small.width) by \(small.height)")
            }
            if !png && quality > 0.55 { quality -= 0.11 } else { (tw, th) = (max(1, tw * 3 / 4), max(1, th * 3 / 4)) }
        }
        throw Problem("The picture is too big, even after making it smaller.")
    }

    private static func plain(_ i: CGImage, _ alpha: Bool) -> CGImage {
        guard let s = CGColorSpace(name: CGColorSpace.sRGB),
              let c = CGContext(data: nil, width: i.width, height: i.height, bitsPerComponent: 8, bytesPerRow: 0, space: s,
                                bitmapInfo: (alpha ? CGImageAlphaInfo.premultipliedLast : .noneSkipLast).rawValue) else { return i }
        c.draw(i, in: CGRect(x: 0, y: 0, width: i.width, height: i.height))
        return c.makeImage() ?? i
    }
}
#endif
