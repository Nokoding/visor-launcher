import SwiftUI
import VisorCore

struct PairView: View {
    /// Set when the camera opened the QR code.
    let link: PairLink?

    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var finder = TVFinder()
    @State private var typed = ""
    @State private var name = ""
    @State private var picked: String?
    @State private var code = ""
    @State private var busy = false
    @State private var problem: String?
    @State private var job: Task<Void, Never>?

    private var address: TVAddress? { TVAddress(typed: typed) }

    var body: some View {
        NavigationStack {
            Form {
                if link == nil {
                    Section {
                        ForEach(finder.found) { tv in
                            Button { pick(tv) } label: {
                                HStack {
                                    Label(tv.name, systemImage: "tv")
                                    Spacer()
                                    if picked == tv.id { Image(systemName: "checkmark").foregroundStyle(.tint).accessibilityLabel("Chosen") }
                                }
                            }
                            .foregroundStyle(.primary)
                        }
                        if finder.found.isEmpty {
                            HStack(spacing: 12) {
                                if !finder.blocked { ProgressView() }
                                Text(finder.blocked ? "This app may not look around your network. Turn on Local Network for Visor Link in Settings, or type the address." : "Looking for your TV")
                                    .foregroundStyle(.secondary)
                            }
                        }
                    } header: {
                        Text("TVs on This Wi-Fi")
                    } footer: {
                        Text("Or point the Camera app at the QR code on the TV.")
                    }
                }
                Section("Address") {
                    TextField("192.168.1.50", text: $typed)
                        .keyboardType(.numbersAndPunctuation)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .disabled(link != nil)
                }
                Section {
                    TextField("123456", text: $code)
                        .keyboardType(.numberPad)
                        .font(.title.monospacedDigit())
                        .accessibilityLabel("Six digit code")
                        .onChange(of: code) { _, new in
                            let clean = PairCode.clean(new)
                            if clean != new { code = clean }
                        }
                } header: {
                    Text("Code on the TV")
                } footer: {
                    if let problem { Text(problem).foregroundStyle(.red) } else { Text("Visor Setup → System → Phone Link → Paired Devices → Pair New Device. The code works for two minutes.") }
                }
            }
            .navigationTitle("Pair a TV")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel", systemImage: "xmark", role: .cancel) { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    if busy { ProgressView() } else {
                        Button("Pair", action: pair).disabled(address == nil || !PairCode.valid(code))
                    }
                }
            }
            .interactiveDismissDisabled(busy)
        }
        .onAppear {
            if let link {
                typed = "\(link.address.host):\(link.address.port)"
                name = link.name
                code = link.code
            } else {
                finder.start()
            }
        }
        .onDisappear {
            finder.stop()
            job?.cancel()
        }
    }

    private func pick(_ tv: TVFinder.Found) {
        picked = tv.id
        name = tv.name
        problem = nil
        Task {
            let a = await TVFinder.address(of: tv.endpoint)
            guard picked == tv.id else { return }
            if let a { typed = "\(a.host):\(a.port)" } else {
                picked = nil
                problem = TVResult.notFound.message
            }
        }
    }

    private func pair() {
        guard let address else { return }
        busy = true
        problem = nil
        job = Task {
            let r = await model.pair(address: address, name: name, code: code)
            if Task.isCancelled { return }
            busy = false
            if r == .ok { dismiss() } else { problem = r.message }
        }
    }
}
