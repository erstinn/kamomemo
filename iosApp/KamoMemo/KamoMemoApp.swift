import Shared
import SwiftUI

@main
struct KamoMemoApp: App {
    /// The app itself is in the shared Kotlin code; see shared/src/iosMain.
    private static let kamoMemo = KamoMemo(ssh: SshConnection(), networks: OnnxNetworks())

    var body: some Scene {
        WindowGroup {
            Screens(kamoMemo: Self.kamoMemo)
                .ignoresSafeArea()
                // A picture from another app's share sheet.
                .onOpenURL { Self.kamoMemo.open(url: $0) }
        }
    }
}

private struct Screens: UIViewControllerRepresentable {
    let kamoMemo: KamoMemo

    func makeUIViewController(context: Context) -> UIViewController { kamoMemo.viewController() }

    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}
