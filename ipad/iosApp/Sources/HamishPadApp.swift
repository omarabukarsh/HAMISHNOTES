import SwiftUI
import UIKit
import HamishShared

/// نقطة دخول نسخة iPad: الواجهة كلها من كود Kotlin المشترك مع أندرويد (Compose Multiplatform).
@main
struct HamishPadApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) var delegate

    var body: some Scene {
        WindowGroup {
            ComposeRoot()
                .ignoresSafeArea(.all)
                .onOpenURL { url in IosEntryKt.openExternalFile(url: url) }
        }
    }
}

final class AppDelegate: NSObject, UIApplicationDelegate {
    func application(_ application: UIApplication,
                     didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil) -> Bool {
        IosEntryKt.appLaunched()
        return true
    }

    func applicationDidEnterBackground(_ application: UIApplication) {
        IosEntryKt.appBackgrounded()
    }

    func applicationWillEnterForeground(_ application: UIApplication) {
        IosEntryKt.appForegrounded()
    }
}

struct ComposeRoot: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        IosEntryKt.MainViewController()
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}
