import SwiftUI

/// The city behind the headline. Drawn, so it fits any window.
struct Skyline: View {
    private static let roofs: [CGFloat] = [0.42, 0.55, 0.34, 0.62, 0.45, 0.7, 0.38, 0.52, 0.3, 0.6, 0.48, 0.66, 0.4, 0.56]

    var body: some View {
        Canvas { g, size in
            g.fill(Path(CGRect(origin: .zero, size: size)), with: .linearGradient(
                Gradient(colors: [Color(red: 0.07, green: 0.03, blue: 0.12), Color(red: 0.29, green: 0.07, blue: 0.38), .night]),
                startPoint: .zero, endPoint: CGPoint(x: 0, y: size.height)))

            let r = min(size.width * 0.2, size.height * 0.24), c = CGPoint(x: size.width * 0.72, y: size.height * 0.48)
            let sun = Path(ellipseIn: CGRect(x: c.x - r, y: c.y - r, width: r * 2, height: r * 2))
            var cut = g
            cut.clip(to: sun)
            cut.fill(sun, with: .color(Color(red: 1, green: 0.18, blue: 0.59)))
            for i in 0..<4 {
                let y = c.y + r * (0.08 + 0.24 * CGFloat(i))
                cut.fill(Path(CGRect(x: c.x - r, y: y, width: r * 2, height: r * (0.05 + 0.035 * CGFloat(i)))), with: .color(Color(red: 0.28, green: 0.07, blue: 0.37)))
            }

            let w: CGFloat = 46, count = Int(size.width / w) + 1
            for i in 0..<count {
                let top = size.height * (1 - 0.62 * Self.roofs[i % Self.roofs.count]), x = CGFloat(i) * w
                g.fill(Path(CGRect(x: x, y: top, width: w + 0.5, height: size.height - top)), with: .color(Color(red: 0.047, green: 0.02, blue: 0.082)))
                for k in 0..<4 where (i * 7 + k * 5) % 3 == 0 {
                    let y = top + 14 + CGFloat(k) * 16
                    // none behind the headline
                    if y > size.height - 80 { continue }
                    g.fill(Path(CGRect(x: x + 10 + CGFloat(k % 2) * 16, y: y, width: 6, height: 6)), with: .color(Color(red: 0.13, green: 0.89, blue: 1)))
                }
            }
        }
        .accessibilityHidden(true)
    }
}
