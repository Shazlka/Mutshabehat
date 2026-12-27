import SwiftUI
import UIKit

@main
struct MutshabehatApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var appDelegate
    @State private var account = CloudAccount()

    var body: some Scene {
        WindowGroup {
            AccountReader(account: account).id(account.accountID)
        }
    }

    init() {
#if DEBUG || PERF
        if ProcessInfo.processInfo.environment["QIRAAT_TEST_ISOLATION"] != "1" {
            PerfWatchdog.start()
        }
#endif
#if DEBUG
        // The iPad UI tests set this: the simulator's keyboard hide animation sometimes never reports completion
        // to the test runner, which then waits minutes for an idle app that is in fact idle. DEBUG builds only.
        if ProcessInfo.processInfo.environment["QIRAAT_UI_TEST_NO_ANIMATIONS"] == "1" {
            UIView.setAnimationsEnabled(false)
        }
#endif
    }
}

private struct AccountReader: View {
    let account: CloudAccount
    @State private var library: Result<MushafLibrary, Error>?

    var body: some View {
        Group {
            switch library {
            case let .success(library):
                if account.preparing {
                    NavigationStack {
                        CloudAccountView(account: account, library: library, isSetup: true)
                    }
                } else {
                    ReaderView(library: library)
                }
            case let .failure(error):
                ContentUnavailableView {
                    Label("تعذّر فتح بيانات المصحف", systemImage: "exclamationmark.triangle")
                } description: {
                    Text(verbatim: error.localizedDescription)
                } actions: {
                    Button("إعادة المحاولة") { load() }
                        .buttonStyle(.borderedProminent)
                }
            case nil:
                ProgressView()
            }
        }
        .task { if library == nil { load() } }
    }

    private func load() {
        library = MushafLibrary.load(cloudAccount: account)
    }
}

private final class AppDelegate: NSObject, UIApplicationDelegate {
    func application(_ application: UIApplication,
                     supportedInterfaceOrientationsFor window: UIWindow?) -> UIInterfaceOrientationMask {
        if UIDevice.current.userInterfaceIdiom == .pad {
            return .all
        }
        let scene = window?.windowScene
            ?? application.connectedScenes.compactMap { $0 as? UIWindowScene }.first
        let effective = scene?.effectiveGeometry.coordinateSpace.bounds ?? .zero
        let screen = scene?.screen.bounds ?? .zero
        let fallback = window?.bounds ?? .zero
        let bounds = !effective.isEmpty ? effective : (!screen.isEmpty ? screen : fallback)
        if ReaderLayout.supportsLandscape(width: Double(bounds.width), height: Double(bounds.height)) {
            return [.portrait, .landscapeLeft, .landscapeRight]
        }
        return .portrait
    }
}
