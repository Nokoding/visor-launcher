import SwiftUI

/// A tab bar on iPhone, a sidebar on iPad when there is room. The system draws the glass.
struct RootView: View {
    @Environment(AppModel.self) private var model
    @Environment(Updates.self) private var updates

    var body: some View {
        @Bindable var model = model
        TabView(selection: $model.tab) {
            Tab("TV", systemImage: "tv", value: AppTab.tv) { TVView() }
            Tab("Packs", systemImage: "shippingbox", value: AppTab.packs) { PacksView() }
            Tab("Settings", systemImage: "gear", value: AppTab.settings) { SettingsView() }
                .badge(updates.newer == nil ? 0 : 1)
        }
        .tabViewStyle(.sidebarAdaptable)
        .tabBarMinimizeBehavior(.onScrollDown)
        .sheet(item: $model.sheet) { sheet in
            switch sheet {
            case .pair(let link): PairView(link: link)
            case .zip(let zip): SendZipView(zip: zip)
            case .send(let id): SendPackView(id: id)
            }
        }
    }
}
