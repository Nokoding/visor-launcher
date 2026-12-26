import SwiftUI

/// Settings, App Icon. The names are the .icon folders next to this file, and ASSETCATALOG_COMPILER_ALTERNATE_APPICON_NAMES
/// in App.xcconfig has to list them too.
struct AppIconView: View {
    private enum Choice: String, CaseIterable, Identifiable {
        case sunset, retroSet = "RetroSet", visor = "Visor", sunsetCut = "SunsetCut", tvAndPhone = "TVAndPhone"
        var id: Self { self }
        /// Nil is the icon the app came with.
        var icon: String? { self == .sunset ? nil : rawValue }
        var preview: String { "Preview" + (icon ?? "Sunset") }
        var title: LocalizedStringKey {
            switch self {
            case .sunset: "Sunset"
            case .retroSet: "Retro Set"
            case .visor: "Visor"
            case .sunsetCut: "Sunset Cutout"
            case .tvAndPhone: "TV and Phone"
            }
        }
    }

    /// For the row in Settings.
    static func name(_ icon: String?) -> String {
        switch icon {
        case "RetroSet": "Retro Set"
        case "Visor": "Visor"
        case "SunsetCut": "Sunset Cutout"
        case "TVAndPhone": "TV and Phone"
        default: "Sunset"
        }
    }

    @Environment(AppModel.self) private var app
    @State private var now = UIApplication.shared.alternateIconName
    @State private var problem = false

    var body: some View {
        ScrollView {
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 140), spacing: 24)], spacing: 28) {
                ForEach(Choice.allCases) { c in
                    let on = now == c.icon
                    Button { choose(c) } label: {
                        VStack(spacing: 10) {
                            Image(c.preview).resizable().frame(width: 112, height: 112)
                                .clipShape(.rect(cornerRadius: 25, style: .continuous))
                                .padding(5)
                                .overlay { RoundedRectangle(cornerRadius: 30, style: .continuous).strokeBorder(.tint, lineWidth: on ? 3 : 0) }
                            Label(c.title, systemImage: on ? "checkmark.circle.fill" : "circle")
                                .font(.subheadline)
                                .foregroundStyle(on ? AnyShapeStyle(.tint) : AnyShapeStyle(.secondary))
                        }
                    }
                    .buttonStyle(.plain)
                    .accessibilityAddTraits(on ? .isSelected : [])
                }
            }
            .padding(20)
            Text("Dark, clear and tinted follow what you set for your Home Screen. iOS shows a short message when the icon changes.")
                .font(.footnote).foregroundStyle(.secondary).padding(.horizontal, 24)
        }
        .navigationTitle("App Icon")
        .sensoryFeedback(.selection, trigger: now)
        .alert("The Icon Could Not Be Changed", isPresented: $problem) {}
    }

    private func choose(_ c: Choice) {
        guard now != c.icon else { return }
        Task {
            do { try await UIApplication.shared.setAlternateIconName(c.icon) } catch { problem = true }
            now = UIApplication.shared.alternateIconName
            app.iconName = now
        }
    }
}
