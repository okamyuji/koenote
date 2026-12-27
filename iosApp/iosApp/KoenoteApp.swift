import Shared
import SwiftUI

@main
struct KoenoteMain: App {
    @Environment(\.scenePhase) private var phase
    @State private var needsUnlock = true
    private let app = KoenoteApp()

    var body: some Scene {
        WindowGroup {
            ZStack {
                ComposeView(app: app).ignoresSafeArea()
                // アプリの切り替え画面に中身を写さない
                if phase != .active {
                    Color("LaunchBackground").ignoresSafeArea()
                }
            }
            .onChange(of: phase, initial: true) { _, now in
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

struct ComposeView: UIViewControllerRepresentable {
    let app: KoenoteApp

    func makeUIViewController(context _: Context) -> UIViewController {
        app.viewController()
    }

    func updateUIViewController(_: UIViewController, context _: Context) {}
}
