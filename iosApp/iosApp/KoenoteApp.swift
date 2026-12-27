import Shared
import SwiftUI

@main
struct KoenoteMain: App {
    @Environment(\.scenePhase) private var phase
    @State private var needsUnlock = true
    private let app = KoenoteApp()
    private let cover = PrivacyCover()

    var body: some Scene {
        WindowGroup {
            ComposeView(app: app)
                .ignoresSafeArea()
                .onChange(of: phase, initial: true) { _, now in
                    cover.isShown = now != .active
                    switch now {
                    case .background:
                        needsUnlock = true
                        app.onBackground()
                    case .active where needsUnlock:
                        // 認証の画面を閉じたときもactiveに戻るので、背面から戻ったときだけ求める
                        needsUnlock = false
                        app.onForeground()
                    default:
                        break
                    }
                }
        }
    }
}

/// アプリの切り替え画面に中身を写さない。編集のダイアログはSwiftUIの画面より前に出るので、別のウィンドウで覆う
@MainActor
final class PrivacyCover {
    private var window: UIWindow?

    var isShown = false {
        didSet {
            guard isShown != oldValue else { return }
            window?.isHidden = true
            window = isShown ? makeWindow() : nil
        }
    }

    private func makeWindow() -> UIWindow? {
        guard let scene = UIApplication.shared.connectedScenes.first as? UIWindowScene else { return nil }
        let window = UIWindow(windowScene: scene)
        window.windowLevel = .alert + 1
        window.rootViewController = UIViewController()
        window.rootViewController?.view.backgroundColor = UIColor(named: "LaunchBackground")
        window.isHidden = false
        return window
    }
}

struct ComposeView: UIViewControllerRepresentable {
    let app: KoenoteApp

    func makeUIViewController(context _: Context) -> UIViewController {
        app.viewController()
    }

    func updateUIViewController(_: UIViewController, context _: Context) {}
}
