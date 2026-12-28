import BackgroundTasks
import UIKit

/// What iOS allows a server to do once the app is no longer on screen. Two things, neither a promise:
/// a background task gives some seconds for a short switch, and since iOS 26 a "continued processing" task may go on for
/// as long as data really moves. That one shows as a Live Activity, and iOS ends it when nothing moved for a while
/// (a paused film). Nothing here fakes progress and no silent audio is played.
@MainActor
final class PlayKeepAlive {
    private var grace = UIBackgroundTaskIdentifier.invalid
    private var task: BGContinuedProcessingTask?
    private var watching: Task<Void, Never>?
    private var size: Int64 = 0
    private var delivered: (() -> Int64)?
    /// Registering twice ends the app, so once per run. False where iOS does not permit the name.
    private var registered: Bool?

    /// It starts with the bundle id this copy was signed with, which a sideloading tool changes.
    private var identifier: String { (Bundle.main.bundleIdentifier ?? "com.nokoding.visorlink") + ".play" }

    /// Called in the foreground, right after the person chose something and the TV took it.
    func begin(size: Int64, delivered: @escaping () -> Int64) {
        end()
        self.size = size
        self.delivered = delivered
        if registered == nil {
            registered = BGTaskScheduler.shared.register(forTaskWithIdentifier: identifier, using: .main) { [weak self] task in
                nonisolated(unsafe) let task = task
                MainActor.assumeIsolated { self?.run(task) }
            }
        }
        guard registered == true else { return }
        let request = BGContinuedProcessingTaskRequest(identifier: identifier, title: "Playing on the TV", subtitle: "Visor Link is sending a video")
        request.strategy = .fail
        // refused is fine: then there is only the short background task
        try? BGTaskScheduler.shared.submit(request)
    }

    private func run(_ new: BGTask) {
        guard let new = new as? BGContinuedProcessingTask, delivered != nil else {
            new.setTaskCompleted(success: true)
            return
        }
        task = new
        new.progress.totalUnitCount = max(1, size)
        new.expirationHandler = { @Sendable [weak self] in
            Task { @MainActor in self?.finish(false) }
        }
        watching = Task {
            while !Task.isCancelled, let delivered, let task {
                let done = delivered()
                task.progress.completedUnitCount = done
                if done >= size { return finish(true) }
                try? await Task.sleep(for: .seconds(1))
            }
        }
    }

    private func finish(_ success: Bool) {
        watching?.cancel()
        watching = nil
        task?.setTaskCompleted(success: success)
        task = nil
    }

    func enterBackground() {
        guard grace == .invalid else { return }
        grace = UIApplication.shared.beginBackgroundTask(withName: "play") { [weak self] in self?.enterForeground() }
    }

    func enterForeground() {
        guard grace != .invalid else { return }
        UIApplication.shared.endBackgroundTask(grace)
        grace = .invalid
    }

    func end() {
        finish(true)
        delivered = nil
        enterForeground()
    }
}
