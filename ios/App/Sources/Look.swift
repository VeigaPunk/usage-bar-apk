import SwiftUI
import UsageCore

/// The Android app's look: Tokyo Night colors and JetBrains Mono.
/// Color means heat: a meter is blue while there is room, amber from 80% and red from 95%.
enum Look {
    static let bg = Color(hex: 0x1A1B26), raised = Color(hex: 0x24283B), fg = Color(hex: 0xC0CAF5), muted = Color(hex: 0x9AA5CE)
    static let faint = Color(hex: 0x8590B8), track = Color(hex: 0x2F334D), line = Color(hex: 0x292E42), edge = Color(hex: 0x414868)
    static let cool = Color(hex: 0x7AA2F7), warm = Color(hex: 0xE0AF68), hot = Color(hex: 0xF7768E)
    static let warmDim = Color(hex: 0x4C4037), hotDim = Color(hex: 0x513240)
    /// The column that names and details line up behind.
    static let logo: CGFloat = 26

    static func mono(_ size: CGFloat, bold: Bool = false) -> Font {
        .custom(name(bold), size: size, relativeTo: size >= 20 ? .title2 : size >= 14 ? .body : .footnote)
    }

    private static func name(_ bold: Bool) -> String { bold ? "JetBrainsMono-Bold" : "JetBrainsMono-Regular" }

    static func heat(_ level: Level) -> Color {
        switch level {
        case .ok: return fg
        case .warn: return warm
        case .critical: return hot
        }
    }

    static func styleBars() {
        let bar = UINavigationBarAppearance()
        bar.configureWithOpaqueBackground()
        bar.backgroundColor = UIColor(bg)
        bar.shadowColor = .clear
        for (size, large) in [(17.0, false), (28.0, true)] {
            let font = UIFont(name: name(true), size: size) ?? .boldSystemFont(ofSize: size)
            let text: [NSAttributedString.Key: Any] = [.font: font, .foregroundColor: UIColor(fg)]
            if large { bar.largeTitleTextAttributes = text } else { bar.titleTextAttributes = text }
        }
        UINavigationBar.appearance().standardAppearance = bar
        UINavigationBar.appearance().scrollEdgeAppearance = bar
        UINavigationBar.appearance().compactAppearance = bar
    }
}

private extension Color {
    init(hex: UInt32) {
        self.init(red: Double(hex >> 16) / 255, green: Double(hex >> 8 & 0xFF) / 255, blue: Double(hex & 0xFF) / 255)
    }
}

extension View {
    /// A scrolling screen in the app's colors, held to a readable width on an iPad.
    func screen() -> some View {
        frame(maxWidth: 640, alignment: .leading)
            .frame(maxWidth: .infinity)
    }
}

struct Rule: View {
    var body: some View { Look.line.frame(height: 1) }
}

/// The one thing to do when filled, a plain choice when outlined.
struct Boxed: ButtonStyle {
    var filled = false
    var small = false

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(Look.mono(small ? 13 : 14, bold: filled))
            .foregroundColor(filled ? Look.bg : Look.fg)
            .padding(.horizontal, small ? 14 : 16)
            .frame(minHeight: small ? 36 : 48)
            .background(filled ? Look.fg : .clear, in: RoundedRectangle(cornerRadius: 4))
            .overlay(RoundedRectangle(cornerRadius: 4).strokeBorder(filled ? .clear : Look.edge))
            .opacity(configuration.isPressed ? 0.6 : 1)
            // Small buttons look 36 points tall and still take a 44-point touch.
            .padding(.vertical, small ? 4 : 0)
            .contentShape(Rectangle())
    }
}

/// Feedback over a tappable row.
struct Pressed: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .contentShape(Rectangle())
            .background(Look.fg.opacity(configuration.isPressed ? 0.1 : 0))
    }
}

/// Something the person should know, set apart from the readings.
struct Notice: View {
    let text: String

    var body: some View {
        Text(text)
            .font(Look.mono(13))
            .foregroundColor(Look.fg)
            .lineSpacing(3)
            .padding(12)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Look.raised, in: RoundedRectangle(cornerRadius: 4))
    }
}
