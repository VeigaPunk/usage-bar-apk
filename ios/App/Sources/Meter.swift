import SwiftUI
import UsageCore

/// One level meter built from lit segments, like a mixing desk's. The last fifth of the bar is
/// tinted, so where amber (80%) and red (95%) begin shows before a reading gets there.
struct Meter: View, Animatable {
    private var shown: Double
    private let read: Bool
    private let upright: Bool

    /// Nil means no reading: a bar with nothing lit and no tint.
    init(_ pct: Double?, upright: Bool = false) {
        shown = pct ?? 0
        read = pct != nil
        self.upright = upright
    }

    var animatableData: Double {
        get { shown }
        set { shown = newValue }
    }

    var body: some View {
        Canvas { context, size in
            let length = upright ? size.height : size.width
            // Segments of about 4 points with a hairline between them, sized to end flush with the bar.
            let count = max(4, Int((length / 4.5).rounded())), pitch = (length + 1) / CGFloat(count)
            var lit = length * min(100, max(0, shown)) / 100
            // Above zero always lights a sliver, and only 100% lights the whole bar.
            if shown > 0 && shown < 100 { lit = max(1, min(length - 1, lit)) }
            let zones = [(0, 0.8, Look.cool, Look.track), (0.8, 0.95, Look.warm, read ? Look.warmDim : Look.track),
                         (0.95, 1, Look.hot, read ? Look.hotDim : Look.track)]
            for i in 0..<count {
                let start = CGFloat(i) * pitch, end = min(length, start + pitch - 1)
                for (from, to, on, off) in zones {
                    let a = max(start, from * length), b = min(end, to * length)
                    guard b > a else { continue }
                    let edge = max(a, min(b, lit))
                    for (x, y, color) in [(a, edge, on), (edge, b, off)] where y > x {
                        let box = upright ? CGRect(x: 0, y: length - y, width: size.width, height: y - x)
                            : CGRect(x: x, y: 0, width: y - x, height: size.height)
                        context.fill(Path(box), with: .color(color))
                    }
                }
            }
        }
        .accessibilityHidden(true)
    }
}

/// Fills a meter from empty when it first appears, and moves it when the reading changes.
struct Rising: View {
    let pct: Double?
    var upright = false
    @State private var up = false
    @Environment(\.accessibilityReduceMotion) private var still

    var body: some View {
        Meter(pct.map { up || still ? $0 : 0 }, upright: upright)
            .animation(still ? nil : .easeOut(duration: 0.5), value: up)
            .animation(still ? nil : .easeOut(duration: 0.5), value: pct)
            .onAppear { up = true }
    }
}

/// One limit or amount: its name and value, a meter when it has one, and a note such as its reset.
struct LineView: View {
    let line: Detail.Line

    var body: some View {
        VStack(alignment: .leading, spacing: 7) {
            HStack(alignment: .firstTextBaseline, spacing: 12) {
                Text(line.label)
                    .font(Look.mono(14))
                    .foregroundColor(Look.fg)
                    .lineLimit(1)
                    .truncationMode(.middle)
                    .frame(maxWidth: .infinity, alignment: .leading)
                Text(line.value)
                    .font(Look.mono(14, bold: line.pct != nil))
                    .foregroundColor(Look.heat(Level(line.pct)))
            }
            if let pct = line.pct { Rising(pct: pct).frame(height: 8) }
            if !line.note.isEmpty {
                Text(line.note).font(Look.mono(12)).foregroundColor(Look.muted).lineSpacing(3)
            }
        }
        .accessibilityElement(children: .combine)
    }
}
