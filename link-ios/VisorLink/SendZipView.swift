import SwiftUI
import VisorCore

struct SendZipView: View {
    let zip: PickedZip

    @Environment(AppModel.self) private var app
    @Environment(\.dismiss) private var dismiss
    @State private var kind: ZipKind?
    @State private var use = true
    @State private var part: Double?
    @State private var job: Task<Void, Never>?
    @State private var problem: String?
    @State private var taken: ZipTaken?

    private var refusal: String? {
        if case .problem(let p) = zip.look { return p }
        if let kind, zip.bytes > Int64(kind.most) { return "The TV takes at most \(kind.most >> 20) MB of this kind." }
        return nil
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    LabeledContent("File", value: zip.name)
                    LabeledContent("Size", value: zip.bytes.formatted(.byteCount(style: .file)))
                }
                if let taken { done(taken) } else if let refusal {
                    Section { Label(refusal, systemImage: "exclamationmark.triangle").foregroundStyle(.orange) }
                    if kind != nil { choices }
                } else {
                    choices
                    if let part {
                        Section {
                            VStack(alignment: .leading, spacing: 8) {
                                ProgressView(value: part)
                                Text(part < 1 ? "Sending to the TV" : "The TV is unpacking it").font(.footnote).foregroundStyle(.secondary)
                            }
                            .padding(.vertical, 4)
                        }
                    }
                    if let problem { Section { Label(problem, systemImage: "exclamationmark.triangle").foregroundStyle(.orange) } }
                }
            }
            .navigationTitle("Send to TV")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                if taken == nil {
                    ToolbarItem(placement: .cancellationAction) { Button("Cancel", systemImage: "xmark", role: .cancel) { dismiss() } }
                    ToolbarItem(placement: .confirmationAction) {
                        Button("Send", action: send).disabled(part != nil || refusal != nil || kind == nil || app.tv == nil)
                    }
                } else {
                    ToolbarItem(placement: .confirmationAction) { Button("Done", systemImage: "checkmark") { dismiss() } }
                }
            }
            .interactiveDismissDisabled(part != nil)
            .sensoryFeedback(.success, trigger: taken)
            .sensoryFeedback(.error, trigger: problem) { _, now in now != nil }
            .animation(.smooth, value: part == nil)
        }
        .onAppear { if case .fine(let k) = zip.look { kind = k } }
        .onDisappear {
            job?.cancel()
            zip.forget()
        }
    }

    private var choices: some View {
        Section {
            Picker("Contents", selection: $kind) {
                if kind == nil { Text("Choose").tag(ZipKind?.none) }
                ForEach(ZipKind.allCases) { Text($0.title).tag(ZipKind?.some($0)) }
            }
            Toggle("Use It Right Away", isOn: $use)
        } footer: {
            if app.tv == nil { Text("Pair your TV first.") }
        }
        .disabled(part != nil)
    }

    private func done(_ t: ZipTaken) -> some View {
        Section {
            Label(t.used ? "\(t.name) is on the TV and in use" : "\(t.name) is on the TV", systemImage: "checkmark.circle.fill").foregroundStyle(.green)
        } footer: {
            if t.review > 0 { Text(t.review == 1 ? "One sound still needs picking in Visor Setup." : "\(t.review) sounds still need picking in Visor Setup.") }
        }
    }

    private func send() {
        guard let kind else { return }
        problem = nil
        part = 0
        job = Task {
            let name = zip.name.addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? "pack.zip"
            let r = await app.send(file: zip.url, "/zip", headers: ["X-Zip-Name": name, "X-Zip-Kind": kind.rawValue, "X-Zip-Use": use ? "1" : "0"]) { p in
                Task { @MainActor in if part != nil { part = p } }
            }
            guard !Task.isCancelled else { return }
            part = nil
            if let r, r.status == 200, let t = ZipTaken.read(r.data) { taken = t }
            else if let r { problem = r.status == 404 ? "Visor on the TV cannot take zips. Update it to 2.67 or newer." : TVProblem(status: r.status, data: r.data).message }
            else { problem = TVResult.notFound.message }
        }
    }
}
