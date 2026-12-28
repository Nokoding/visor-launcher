import SwiftUI
import UIKit
import UserNotifications
import VisorCore

/// How to get this device's notifications onto the TV, one step at a time. No app can read them on iOS, so Visor takes
/// them itself over Bluetooth, the way a watch does. Not tried with this screen on a real device.
struct AlertsView: View {
    @Environment(AppModel.self) private var app
    @Environment(\.scenePhase) private var phase
    @Environment(\.dismiss) private var dismiss
    @Environment(\.accessibilityReduceMotion) private var calm
    @AppStorage("alertsStep") private var saved = 1
    /// For the pictures, which must not move the saved step.
    @State private var posed: Int?
    @State private var wentToSettings = false
    @State private var cameBack = false
    @State private var noSettings = false
    /// The test alert is on its way.
    @State private var due = false
    @State private var job: Task<Void, Never>?
    @State private var sent = false
    @State private var missed = false
    @State private var trouble: String?
    private var steps: StepsModel { app.steps }
    private var device: String { UIDevice.current.model }
    private var tvName: String { app.tv?.name ?? "Your TV" }
    private var step: AlertsGuide.Step { AlertsGuide.resume(saved: posed ?? saved, tvLine: steps.step("test.iphone")?.tv ?? "") }
    /// Visor can do the first step itself.
    private var canShow: Bool { steps.step("test.iphone.broadcast")?.ok == true }

    var body: some View {
        ZStack {
            content.id(step).transition(.guide(forward: true, calm: calm))
        }
        .animation(calm ? .easeOut(duration: 0.15) : .snappy(duration: 0.4), value: step)
        .navigationTitle("Alerts on the TV")
        .navigationBarTitleDisplayMode(.inline)
        .toolbarVisibility(.hidden, for: .tabBar)
        .toolbar {
            ToolbarItem(placement: .principal) {
                ProgressView(value: Double(step.rawValue - 1) / 3).frame(width: 140).accessibilityLabel("Progress")
            }
            if step != .show {
                ToolbarItem(placement: .topBarTrailing) { Button("Start Over", systemImage: "arrow.counterclockwise") { go(.show) } }
            }
        }
        .task(id: app.tv) {
            #if DEBUG
            if app.demo { posed = Int(app.demoOpen?.dropFirst(6) ?? "") ?? 1 }
            #endif
            // the TV's own result can finish a step while this screen is open
            repeat {
                await steps.load(app, quiet: true)
                try? await Task.sleep(for: .seconds(4))
            } while !Task.isCancelled && !app.demo && app.tv != nil
        }
        .onChange(of: phase) { _, now in
            if now == .active && wentToSettings { cameBack = true }
        }
        // the step the TV finished is kept, so it stays done
        .onChange(of: step) { _, now in if posed == nil && now.rawValue > saved { saved = now.rawValue } }
        .onChange(of: steps.results["test.iphone.broadcast"]) { _, r in
            if let r, !r.failed, step == .show { go(.pair) }
        }
    }

    private func go(_ next: AlertsGuide.Step) {
        job?.cancel()
        (wentToSettings, cameBack, due, sent, missed, trouble) = (false, false, false, false, false, nil)
        if posed != nil { posed = next.rawValue } else { saved = next.rawValue }
    }

    @ViewBuilder private var content: some View {
        switch step {
        case .show: show
        case .pair: pair
        case .test: test
        case .done: done
        }
    }

    @ViewBuilder private var show: some View {
        if canShow {
            let failed = steps.results["test.iphone.broadcast"].flatMap { $0.failed ? $0 : nil }
            GuideStep(title: "Show Your TV", text: "Your TV has to show itself to this \(device).",
                      now: steps.running == "test.iphone.broadcast" ? .waiting("Waiting for the TV")
                          : failed.map { .trouble($0.text + ($0.code.isEmpty ? "" : " Code: \($0.code)")) } ?? .open,
                      main: .init(failed == nil ? "Show My TV" : "Try Again", off: steps.running != nil) { steps.run("test.iphone.broadcast", app) }) {
                DrawnWindow("On the TV", says: "The TV shows itself over Bluetooth") {
                    DrawnRow(icon: "tv", title: tvName, end: .none, tap: true)
                }
            }
        } else {
            GuideStep(title: "Show Your TV", text: "On the TV, open Pair an iPhone or iPad and leave it open.",
                      main: .init("It Is Open") { go(.pair) }) {
                DrawnWindow("Visor Setup → System → Phone Link", says: "On the TV, iPhone and iPad Alerts, then Pair an iPhone or iPad") {
                    DrawnRow(title: "iPhone and iPad Alerts")
                    DrawnRow(title: "Pair an iPhone or iPad", end: .none, tap: true)
                }
            }
        }
    }

    private var pair: some View {
        let back = cameBack || noSettings
        return GuideStep(title: "Tap Your TV", text: "In Bluetooth, tap your TV's name, then Pair, and turn on Share System Notifications.",
                         now: noSettings ? .trouble("Open the Settings app, then Bluetooth. Code: N-SET") : .open,
                         main: .init(back ? "It Says Connected" : "Open Bluetooth") { if back { go(.test) } else { openBluetooth() } },
                         small: cameBack ? .init("Open Bluetooth Again") { openBluetooth() } : nil) {
            DrawnWindow("Bluetooth", says: "In Bluetooth, tap the TV's name") {
                DrawnRow(icon: "tv", title: tvName, end: .none, tap: true)
                DrawnRow(title: "Share System Notifications", end: .toggle(true))
            }
        }
    }

    private var test: some View {
        // nothing tells this app what the TV drew, so this one step is asked
        let main: GuideAction = missed ? .init("Open Bluetooth") { openBluetooth() }
            : sent ? .init("Yes, I Saw It") { go(.done) } : .init("Send Test Alert", off: due) { sendTest() }
        let small: GuideAction? = missed ? .init("Send Again") { sendTest() }
            : sent ? .init("Nothing Showed") { missed = true }
            : due ? .init("Cancel") { stopTest() } : nil
        let what = missed ? "Tap the i next to your TV's name and turn on Share System Notifications. Code: N-SHARE" : trouble
        let text = sent ? "Did it show on the TV? If the TV asks to keep alerts on, press OK."
            : due ? "Go to the Home Screen now, and watch the TV."
            : "Tap the button, then go to the Home Screen at once. The alert comes five seconds later. A real message from someone tests it just as well."
        let now: GuideNow = if let what { .trouble(what) } else if due { .waiting("The alert comes in a moment") } else { .open }
        return GuideStep(title: due ? "Leave Visor Link" : "Try It", text: text, now: now, main: main, small: small) {
            if missed {
                DrawnWindow(tvName, says: "Turn on Share System Notifications") {
                    DrawnRow(title: "Share System Notifications", end: .toggle(true), tap: true)
                }
            } else {
                DrawnWindow("On the TV", says: "A test alert from Visor Link on the TV") {
                    DrawnRow(icon: "bell.badge", title: "Visor Link: Test Alert", end: .none, tap: sent)
                }
            }
        }
    }

    private var done: some View {
        GuideStep(title: "All Set", text: "Your notifications show on the TV.", main: .init("Done") { dismiss() }) {
            GuideCheck()
        }
    }

    /// iOS has no public way to the Bluetooth page. This address is Apple's own and may stop working, so a failure is said.
    private func openBluetooth() {
        guard let url = URL(string: "App-Prefs:root=Bluetooth") else { return }
        Task {
            let ok = await UIApplication.shared.open(url)
            wentToSettings = ok
            noSettings = !ok
        }
    }

    private func sendTest() {
        job?.cancel()
        (trouble, missed, sent, due) = (nil, false, false, true)
        job = Task {
            trouble = await TestAlert.send()
            // goes on when the app is opened again
            if trouble == nil { try? await Task.sleep(for: .seconds(TestAlert.delay + 1)) }
            if Task.isCancelled { return }
            due = false
            if trouble != nil { return }
            if TestAlert.shared.stayed {
                trouble = "Visor Link was still on screen, and then its own alert does not reach the TV. Send it again and go to the Home Screen. Code: N-FRONT"
            } else {
                sent = true
            }
        }
    }

    private func stopTest() {
        job?.cancel()
        due = false
        TestAlert.cancel()
    }
}

/// A notification of this app's own, which the TV reads like any other, but only when another app or the lock screen is in
/// front. Apple does not say so anywhere: on an iPad a real message arrived and this one, shown over its own app, did not.
nonisolated final class TestAlert: NSObject, UNUserNotificationCenterDelegate, @unchecked Sendable {
    static let shared = TestAlert()
    /// Time to leave the app.
    static let delay = 5.0
    private static let key = "tv-test"

    private let lock = NSLock()
    private var front = false
    /// The app was still in front when the alert came.
    var stayed: Bool { lock.withLock { front } }

    /// Nil when it was made, else what is wrong.
    @MainActor static func send() async -> String? {
        let center = UNUserNotificationCenter.current()
        center.delegate = shared
        shared.lock.withLock { shared.front = false }
        guard (try? await center.requestAuthorization(options: [.alert, .sound])) == true else {
            return "Notifications are off for Visor Link, turn them on in Settings → Apps → Visor Link. Code: N-OFF"
        }
        // a new name each time: one that replaces an older alert is a change to the TV, not a new alert
        cancel()
        let name = key + UUID().uuidString
        UserDefaults.standard.set(name, forKey: key)
        let content = UNMutableNotificationContent()
        content.title = "Visor Link"
        content.body = "Test alert"
        content.sound = .default
        do {
            try await center.add(UNNotificationRequest(identifier: name, content: content,
                                                       trigger: UNTimeIntervalNotificationTrigger(timeInterval: delay, repeats: false)))
            return nil
        } catch {
            return "The test alert could not be made, tap Send Test Alert again. Code: N-ADD"
        }
    }

    /// Takes the last one back, also from the list of old ones.
    static func cancel() {
        guard let old = UserDefaults.standard.string(forKey: key) else { return }
        let center = UNUserNotificationCenter.current()
        center.removePendingNotificationRequests(withIdentifiers: [old])
        center.removeDeliveredNotifications(withIdentifiers: [old])
    }

    func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification) async -> UNNotificationPresentationOptions {
        guard notification.request.identifier.hasPrefix(Self.key) else { return [.banner, .list, .sound] }
        lock.withLock { front = true }
        return []
    }
}
