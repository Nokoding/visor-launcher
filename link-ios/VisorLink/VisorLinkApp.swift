import SwiftUI

@main
struct VisorLinkApp: App {
    @State private var model: AppModel
    @State private var store: PackStore
    @State private var packs = PacksModel()
    @State private var updates = Updates()
    @Environment(\.scenePhase) private var phase

    init() {
        let m = AppModel()
        _model = State(initialValue: m)
        _store = State(initialValue: PackStore(demo: m.demo))
    }

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(model)
                .environment(model.play)
                .environment(store)
                .environment(packs)
                .environment(updates)
                .tint(.accent)
                .preferredColorScheme(.dark)
                .onOpenURL { url in
                    model.open(url)
                }
                .onChange(of: phase, initial: true) { _, now in
                    model.play.scene(now)
                    guard now == .active else { return }
                    model.takeShared()
                    Task { await model.check() }
                    if !model.demo { Task { await updates.checkDaily() } }
                }
        }
    }
}

extension Color {
    static let accent = Color("AccentColor")
    static let night = Color(red: 0.02, green: 0.012, blue: 0.035)
}
