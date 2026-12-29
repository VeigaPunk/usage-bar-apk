import SwiftUI

@main
struct UsageBarApp: App {
    @StateObject private var model: Model
    @Environment(\.scenePhase) private var phase

    init() {
        Look.styleBars()
        #if DEBUG
        _model = StateObject(wrappedValue: Samples.model() ?? Model())
        #else
        _model = StateObject(wrappedValue: Model())
        #endif
    }

    var body: some Scene {
        WindowGroup {
            HomeView()
                .environmentObject(model)
                .preferredColorScheme(.dark)
                .tint(Look.fg)
                .overlay(alignment: .bottom) { Toast(text: model.toast) }
                .onChange(of: phase) { model.active = $0 == .active }
        }
    }
}

private struct Toast: View {
    let text: String?

    var body: some View {
        ZStack {
            if let text {
                Text(text)
                    .font(Look.mono(13))
                    .foregroundColor(Look.fg)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 12)
                    .background(Look.edge, in: RoundedRectangle(cornerRadius: 8))
                    .padding(24)
                    .transition(.opacity)
                    .accessibilityHidden(true)
            }
        }
        .animation(.easeOut(duration: 0.2), value: text)
        .allowsHitTesting(false)
    }
}
