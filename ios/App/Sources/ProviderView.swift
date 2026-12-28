import SwiftUI
import UsageCore

/// One provider in full: every limit with its reset, each account, and what was spent.
struct ProviderView: View {
    let provider: Provider
    @EnvironmentObject private var model: Model
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        TimelineView(.periodic(from: .now, by: 30)) { time in
            ScrollView {
                if let entry = model.entry(provider) { content(entry, time.date).screen() }
            }
        }
        .background(Look.bg)
        .refreshable { await model.refresh(asked: true) }
        .navigationTitle(provider.name)
        .navigationBarTitleDisplayMode(.inline)
        .onChange(of: model.entry(provider) == nil) { if $0 { dismiss() } }
    }

    private func content(_ entry: Entry, _ now: Date) -> some View {
        let rec = entry.record, s = Summary(rec), about = s.caption(now), alert = Detail.alert(rec)
        let plan = [rec.plan, rec.reports > 1 ? "\(rec.reports) accounts" : ""].filter { !$0.isEmpty }.joined(separator: " · ")
        return VStack(alignment: .leading, spacing: 0) {
            Text(s.figure)
                .font(Look.mono(s.top == nil ? 32 : 44, bold: true))
                .foregroundColor(s.top == nil ? Look.fg : Look.heat(s.level))
                .accessibilityLabel(s.spoken)
            if !about.isEmpty { Text(about).font(Look.mono(14)).foregroundColor(Look.muted).lineSpacing(3).padding(.top, 8) }
            if !plan.isEmpty { Text(plan).font(Look.mono(12)).foregroundColor(Look.faint).padding(.top, 6) }
            if !alert.isEmpty { Notice(text: alert).padding(.top, 20) }
            ForEach(Array(Detail.sections(rec, now: now).enumerated()), id: \.offset) { _, section in
                if !section.title.isEmpty {
                    Rule().padding(.top, 28)
                    Text(section.title).font(Look.mono(16, bold: true)).foregroundColor(Look.fg)
                        .accessibilityAddTraits(.isHeader).padding(.top, 24)
                }
                VStack(spacing: 18) {
                    ForEach(Array(section.lines.enumerated()), id: \.offset) { LineView(line: $0.element) }
                }
                .padding(.top, section.title.isEmpty ? 28 : 18)
                if !section.footer.isEmpty { Text(section.footer).font(Look.mono(12)).foregroundColor(Look.faint).padding(.top, 14) }
            }
            Text("Updated " + Fmt.age(now.timeIntervalSince(entry.at))).font(Look.mono(12)).foregroundColor(Look.faint).padding(.top, 36)
        }
        .padding(.horizontal, 16)
        .padding(.top, 12)
        .padding(.bottom, 32)
        .opacity(entry.isStale(now) ? 0.6 : 1)
    }
}
