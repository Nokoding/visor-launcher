import AuthenticationServices
import SwiftUI
import VisorCore

@MainActor @Observable
final class SpotifySignIn {
    enum Step: Equatable {
        case start
        case working(String)
        /// Both screens show this code.
        case compare(String)
        case waiting
        case done
        case failed(String)
    }

    private(set) var step = Step.start
    private var agreed = false

    var busy: Bool {
        switch step {
        case .working, .compare, .waiting: true
        default: false
        }
    }

    func agree() {
        agreed = true
        step = .waiting
    }

    func reset() {
        agreed = false
        step = .start
    }

    /// The refresh token lives only in this function.
    func run(clientID: String, app: AppModel, browse: (URL) async throws -> URL) async {
        agreed = false
        step = .working("Waiting for Spotify")
        let verifier = Spotify.random(bytes: 64), state = Spotify.random(bytes: 16)
        guard let url = Spotify.signInURL(clientID: clientID, verifier: verifier, state: state) else { return fail("That Client ID does not work.") }
        let back: URL
        do { back = try await browse(url) } catch {
            if (error as? ASWebAuthenticationSessionError)?.code == .canceledLogin { reset() } else { fail("Spotify's page could not be opened.") }
            return
        }
        guard case .code(let code) = Spotify.answer(back, state: state) else {
            if case .refused(let why) = Spotify.answer(back, state: state) { fail(why) }
            return
        }
        // cancelled: from here on nothing may reach the TV
        if Task.isCancelled { return }
        step = .working("Signing in")
        guard let refresh = await exchange(clientID: clientID, code: code, verifier: verifier) else {
            return fail("Spotify did not finish the sign in. Your account has to be in the user list of the Spotify app.")
        }
        if Task.isCancelled { return }
        guard let r = await app.ask("POST", "/spotify/begin", body: Data("{}".utf8)) else { return fail(TVResult.notFound.message) }
        guard r.status == 202, let offer = Spotify.Offer(r.data) else {
            switch r.status {
            case 401: return fail(TVResult.removed.message)
            case 409: return fail("The TV is asking someone else right now. Try again in a minute.")
            case 429: return fail("The TV said no a moment ago. Wait half a minute.")
            default: return fail("Visor on the TV cannot take it. Update it to 2.67 or newer.")
            }
        }
        if Task.isCancelled { return }
        step = .compare(Spotify.checkCode(offer))
        var silent = 0
        while !Task.isCancelled {
            try? await Task.sleep(for: .seconds(1))
            if Task.isCancelled { return }
            guard let s = await app.ask("GET", "/spotify/begin/\(offer.id)"), s.status == 200 else {
                silent += 1
                if silent > 5 { return fail(TVResult.notFound.message) }
                continue
            }
            if Task.isCancelled { return }
            silent = 0
            switch Spotify.offerState(s.data) {
            case "refused": return fail("The TV said no. Nothing was sent.")
            case "gone": return fail("That took too long. Sign in again.")
            case "ready" where agreed:
                guard let body = Spotify.seal(offer, clientID: clientID, refresh: refresh),
                      await app.ask("POST", "/spotify/token", body: body)?.status == 200 else { return fail("It did not reach the TV. Sign in again.") }
                step = .done
                return
            default: break
            }
        }
    }

    private func fail(_ why: String) { if !Task.isCancelled { step = .failed(why) } }

    private func exchange(clientID: String, code: String, verifier: String) async -> String? {
        var r = URLRequest(url: Spotify.tokenURL, timeoutInterval: 10)
        r.httpMethod = "POST"
        r.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
        r.httpBody = Spotify.exchangeBody(clientID: clientID, code: code, verifier: verifier)
        let session = URLSession(configuration: .ephemeral)
        defer { session.finishTasksAndInvalidate() }
        guard let (data, response) = try? await session.data(for: r), (response as? HTTPURLResponse)?.statusCode == 200 else { return nil }
        return Spotify.refreshToken(data)
    }
}

struct SpotifyView: View {
    @Environment(AppModel.self) private var app
    @Environment(\.webAuthenticationSession) private var web
    @AppStorage("spotifyClientID") private var saved = ""
    @State private var sign = SpotifySignIn()
    @State private var job: Task<Void, Never>?
    @State private var copied = false

    @State private var own = false

    private var clientID: String? { SpotifyApp.pick(saved) }

    var body: some View {
        Form {
            switch sign.step {
            case .compare(let code): compare(code)
            case .waiting: Section { HStack(spacing: 12) { ProgressView(); Text("Now press OK on the TV remote") } }
            case .done:
                Section { Label("The TV is signed in", systemImage: "checkmark.circle.fill").foregroundStyle(.green) } footer: {
                    Text("Open the control center on the TV and go to the bottom row of the System page. This device has forgotten the sign-in.")
                }
            default: main
            }
            if sign.step == .compare(currentCode) || sign.step == .waiting {
                Section { Button("Cancel", role: .destructive, action: cancel) }
            }
        }
        .navigationTitle("Spotify")
        .navigationBarTitleDisplayMode(.inline)
        .animation(.smooth, value: sign.step)
        .sensoryFeedback(.success, trigger: sign.step) { _, now in now == .done }
        .sensoryFeedback(.success, trigger: copied) { _, now in now }
        .onDisappear(perform: cancel)
    }

    private var currentCode: String { if case .compare(let c) = sign.step { c } else { "" } }

    @ViewBuilder private var main: some View {
        // stays above the button all the time: a section that moves would close the keyboard
        ownApp
        Section {
            Button {
                guard let clientID else { return }
                job = Task { await sign.run(clientID: clientID, app: app) { try await web.authenticate(using: $0, callback: .customScheme(Spotify.scheme), additionalHeaderFields: [:]) } }
            } label: {
                HStack {
                    Text("Sign In with Spotify")
                    Spacer()
                    if sign.busy { ProgressView() }
                }
            }
            .disabled(clientID == nil || sign.busy || app.tv == nil)
        } footer: {
            switch sign.step {
            case .failed(let why): Text(why).foregroundStyle(.orange)
            case .working(let what): Text(what)
            default:
                if app.tv == nil { Text("Pair your TV first.") }
                else if clientID == nil { Text(saved.isEmpty ? "Add your Client ID above first." : "That is not a whole Client ID. It has 32 letters and digits.") }
                else { Text("The TV then shows what plays on your account and can control it. Needs Spotify Premium.") }
            }
        }
    }

    /// Spotify lets an app this small sign in only a few people, so everyone brings a free one of their own.
    private var ownApp: some View {
        Section {
            DisclosureGroup("Your Spotify App", isExpanded: $own) {
                Link(destination: Spotify.dashboard) { Label("Open Spotify Dashboard", systemImage: "1.circle") }
                Button {
                    UIPasteboard.general.string = Spotify.redirect
                    copied = true
                    Task {
                        try? await Task.sleep(for: .seconds(2))
                        copied = false
                    }
                } label: {
                    Label(copied ? "Copied" : "Copy Redirect URI", systemImage: "2.circle")
                }
                Label {
                    TextField("Paste Client ID", text: $saved)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .fontDesign(.monospaced)
                } icon: {
                    Image(systemName: "3.circle")
                }
            }
        } footer: {
            if own { Text("You do this once. In the dashboard, tap Create App, paste the Redirect URI, pick Web API and save. Then copy the app's Client ID to here. Never paste the client secret anywhere, it is not needed.") }
        }
        .disabled(sign.busy)
        .onAppear { own = clientID == nil }
    }

    private func compare(_ code: String) -> some View {
        Section {
            Text(code).font(.title.monospaced().bold()).frame(maxWidth: .infinity).padding(.vertical, 12)
                .accessibilityLabel("Check code \(code.map(String.init).joined(separator: " "))")
            Button { sign.agree() } label: { Text("Codes Match").frame(maxWidth: .infinity) }
                .buttonStyle(.glassProminent).controlSize(.large)
                .listRowInsets(EdgeInsets()).listRowBackground(Color.clear)
        } header: {
            Text("Is the Same Code on the TV?")
        } footer: {
            Text("If the codes differ, cancel here and press Back on the TV.")
        }
    }

    private func cancel() {
        job?.cancel()
        job = nil
        if sign.busy { sign.reset() }
    }
}
