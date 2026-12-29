import SwiftUI
import UsageCore

/// Every provider on one screen: a bridge of level meters, one bar per limit, and
/// under it each provider's hottest reading and when that limit resets.
struct HomeView: View {
    enum Place: Hashable {
        case sources, provider(Provider)
    }

    /// Up to this many providers, each row has room for its own labeled meters, and the bridge would only repeat them.
    private static let roomy = 3

    @EnvironmentObject private var model: Model
    @State private var path: [Place] = []

    var body: some View {
        NavigationStack(path: $path) {
            TimelineView(.periodic(from: .now, by: 30)) { time in
                ScrollView {
                    Group {
                        if model.connected { readings(time.date) } else { empty }
                    }
                    .screen()
                }
            }
            .background(Look.bg)
            .refreshable { await model.refresh(asked: true) }
            .navigationTitle("Usage Bar")
            .toolbar {
                ToolbarItemGroup(placement: .navigationBarTrailing) {
                    if model.connected {
                        Button { Task { await model.refresh(asked: true) } } label: { Image(systemName: "arrow.clockwise") }
                            .disabled(model.refreshing)
                            .accessibilityLabel("Refresh")
                    }
                    Button { path.append(.sources) } label: { Image(systemName: "slider.horizontal.3") }
                        .accessibilityLabel("Sources")
                }
            }
            .navigationDestination(for: Place.self) { place in
                switch place {
                case .sources: SourcesView()
                case .provider(let p): ProviderView(provider: p)
                }
            }
        }
    }

    private func readings(_ now: Date) -> some View {
        let entries = model.entries, bridge = entries.count > HomeView.roomy
        return VStack(alignment: .leading, spacing: 0) {
            Text(status(now)).font(Look.mono(12)).foregroundColor(Look.muted).padding(.horizontal, 16).padding(.bottom, 12)
            if entries.isEmpty {
                Notice(text: model.refreshing ? "Reading your providers…" : "No provider has reported yet. Try Refresh.")
                    .padding(.horizontal, 16).padding(.bottom, 12)
            }
            if bridge { self.bridge(now) }
            Rule().padding(.horizontal, 16)
            ForEach(entries) { entry in
                Button { path.append(.provider(entry.id)) } label: { ProviderRow(entry: entry, now: now, limits: !bridge) }
                    .buttonStyle(Pressed())
                Rule().padding(.horizontal, 16)
            }
            ForEach([Provider.anthropic, .google]) { p in
                if let url = p.usagePage {
                    Link(destination: url) { page(p) }.buttonStyle(Pressed()).accessibilityLabel("\(p.name), opens its usage page")
                    Rule().padding(.horizontal, 16)
                }
            }
        }
        .padding(.bottom, 24)
    }

    private func status(_ now: Date) -> String {
        if model.refreshing { return "Refreshing…" }
        return model.entries.map(\.at).max().map { "Updated " + Fmt.age(now.timeIntervalSince($0)) } ?? ""
    }

    private func bridge(_ now: Date) -> some View {
        HStack(spacing: 0) {
            ForEach(model.entries) { entry in
                Button { path.append(.provider(entry.id)) } label: {
                    VStack(spacing: 10) {
                        Bars(pcts: Summary(entry.record).gauges.prefix(4).map(\.pct))
                        Text(entry.id.logo).font(Look.mono(13)).foregroundColor(Look.muted)
                    }
                    .padding(.vertical, 8)
                    .opacity(entry.isStale(now) ? 0.5 : 1)
                }
                .buttonStyle(Pressed())
            }
        }
        .padding(8)
        // The rows below say the same in words.
        .accessibilityHidden(true)
    }

    /// A provider no other app may read: one tap to its own usage page.
    private func page(_ p: Provider) -> some View {
        HStack(alignment: .top, spacing: 0) {
            Text(p.logo).foregroundColor(Look.muted).frame(width: Look.logo, alignment: .leading)
            VStack(alignment: .leading, spacing: 6) {
                Text(p.name).font(Look.mono(15, bold: true)).foregroundColor(Look.fg)
                Text("Opens its own usage page").font(Look.mono(12)).foregroundColor(Look.muted)
            }
            Spacer(minLength: 12)
            Image(systemName: "arrow.up.right").foregroundColor(Look.muted).frame(maxHeight: .infinity)
        }
        .font(Look.mono(15))
        .padding(.horizontal, 16)
        .padding(.vertical, 13)
    }

    /// The bridge with nothing lit, and the way to connect something to it.
    private var empty: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 0) {
                ForEach(0..<6) { i in Bars(pcts: Array(repeating: nil, count: i % 3 == 1 ? 3 : 2)) }
            }
            .accessibilityHidden(true)
            Text("Nothing connected yet").font(Look.mono(16, bold: true)).foregroundColor(Look.fg)
                .accessibilityAddTraits(.isHeader).padding(.top, 32)
            Text("Sign in to a provider or add its key, and each of its limits shows up here as a meter. Everything stays on this phone.")
                .font(Look.mono(14)).foregroundColor(Look.muted).lineSpacing(4).padding(.top, 10)
            Button { path.append(.sources) } label: { Text("Connect a provider").frame(maxWidth: .infinity) }
                .buttonStyle(Boxed(filled: true)).padding(.top, 24)
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 20)
    }
}

/// Upright meters side by side, one per limit.
private struct Bars: View {
    let pcts: [Double?]

    var body: some View {
        HStack(spacing: 3) {
            ForEach(Array((pcts.isEmpty ? [nil] : pcts).enumerated()), id: \.offset) { _, pct in
                Rising(pct: pct, upright: true).frame(maxWidth: 12)
            }
        }
        .frame(maxWidth: .infinity)
        .frame(height: 92)
    }
}

/// One provider: which limit is closest and when it resets, and that reading in figures.
private struct ProviderRow: View {
    let entry: Entry
    let now: Date
    let limits: Bool

    var body: some View {
        let s = Summary(entry.record), about = s.caption(now), wrong = Detail.alert(entry.record), stale = entry.isStale(now)
        VStack(alignment: .leading, spacing: 14) {
            HStack(alignment: .top, spacing: 0) {
                Text(entry.id.logo).font(Look.mono(15)).foregroundColor(Look.muted).frame(width: Look.logo, alignment: .leading)
                VStack(alignment: .leading, spacing: 5) {
                    Text(entry.id.name).font(Look.mono(15, bold: true)).foregroundColor(Look.fg)
                    if !about.isEmpty { Text(about).font(Look.mono(12)).foregroundColor(Look.muted).lineSpacing(3) }
                    if !wrong.isEmpty { Text(wrong).font(Look.mono(12)).foregroundColor(Look.fg).lineSpacing(3).lineLimit(2) }
                }
                .multilineTextAlignment(.leading)
                Spacer(minLength: 12)
                VStack(alignment: .trailing, spacing: 4) {
                    Text(s.figure)
                        .font(Look.mono(s.top == nil ? 16 : 22, bold: true))
                        .foregroundColor(s.top != nil ? Look.heat(s.level) : s.amount.isEmpty ? Look.faint : Look.fg)
                    if s.top != nil && !s.amount.isEmpty { Text(s.amount).font(Look.mono(12)).foregroundColor(Look.muted) }
                }
                .fixedSize()
            }
            if limits, let first = Detail.sections(entry.record, now: now).first, first.title.isEmpty {
                VStack(spacing: 14) {
                    ForEach(Array(first.lines.enumerated()), id: \.offset) { LineView(line: $0.element) }
                }
                .padding(.leading, Look.logo)
                .padding(.bottom, 5)
            }
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 13)
        .opacity(stale ? 0.55 : 1)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel([s.spoken, about, wrong, stale ? "Out of date" : ""].filter { !$0.isEmpty }.joined(separator: ". "))
    }
}
