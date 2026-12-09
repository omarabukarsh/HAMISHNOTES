import SwiftUI
import UIKit
import HamishShared

/// نقطة دخول نسخة iPad: الواجهة كلها من كود Kotlin المشترك مع أندرويد (Compose Multiplatform).
@main
struct HamishPadApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) var delegate
    @Environment(\.scenePhase) private var phase

    var body: some Scene {
        WindowGroup {
            ComposeRoot()
                .ignoresSafeArea(.all)
                .onOpenURL { url in IosEntryKt.openExternalFile(url: url) }
        }
        .onChange(of: phase) { p in
            switch p {
            case .background: IosEntryKt.appBackgrounded()
            case .active: IosEntryKt.appForegrounded()
            default: break
            }
        }
    }
}

final class AppDelegate: NSObject, UIApplicationDelegate {
    func application(_ application: UIApplication,
                     didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil) -> Bool {
        IosEntryKt.appLaunched()
        return true
    }
}

struct ComposeRoot: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        IosEntryKt.MainViewController()
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}
