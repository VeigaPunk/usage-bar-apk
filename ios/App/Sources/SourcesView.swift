import SwiftUI
import UsageCore

/// Where readings come from: the sign-ins and keys kept on this phone.
struct SourcesView: View {
    /// Something about to be removed, once the person confirms.
    private struct Removal: Identifiable {
        let id = UUID()
        let title, about, yes: String
        let action: () -> Void
    }

    @EnvironmentObject private var model: Model
    @Environment(\.openURL) private var openURL
    @Environment(\.scenePhase) private var phase
    @State private var adding: Provider?
    @State private var removal: Removal?

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                if let p = model.pending { waiting(p).padding(.top, 8) }
                heading("Sign in", "You approve on the provider's own page. This phone keeps the sign-in in the Keychain.")
                provider(.codex, "ChatGPT plan limits", "Sign in") { model.signIn(.codex) }
                ForEach(model.accounts) { account in
                    let who = account.email.isEmpty ? "ChatGPT account" : account.email
                    saved(who, "Remove " + who) {
                        removal = Removal(title: "Sign out here?", about: who, yes: "Sign out") { model.signOut(account) }
                    }
                }
                Rule()
                provider(.openDesign, "Coding Plan and wallet", "Sign in") { model.signIn(.openDesign) }
                keys(.openDesign)

                heading("Keys", "Kept in this phone's Keychain and sent only to their own provider.")
                ForEach(Provider.pasted) { p in
                    if p != Provider.pasted.first { Rule() }
                    // One Vercel key already speaks for the whole team.
                    let full = p == .vercel && !(model.keys[p] ?? []).isEmpty
                    provider(p, p.keyHint, full ? nil : "Add") { adding = p }
                    keys(p)
                }

                heading("Claude and Google", "Neither lets other apps sign in to read your limits, so these open their own usage pages.")
                provider(.anthropic, "Claude plan limits", "Open") { openPage(.anthropic) }
                Rule()
                provider(.google, "Antigravity, under Settings, Usage", "Open") { openPage(.google) }

                Text("Usage Bar " + (Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? ""))
                    .font(Look.mono(12)).foregroundColor(Look.faint).padding(.top, 40)
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 32)
            .screen()
        }
        .background(Look.bg)
        .navigationTitle("Sources")
        .navigationBarTitleDisplayMode(.inline)
        // Sign-in codes show here; keep them out of the app switcher's picture.
        .overlay { if phase != .active { Look.bg.ignoresSafeArea() } }
        .sheet(item: $adding) { KeySheet(provider: $0).environmentObject(model) }
        .alert(removal?.title ?? "", isPresented: Binding(get: { removal != nil }, set: { if !$0 { removal = nil } }), presenting: removal) { r in
            Button(r.yes, role: .destructive, action: r.action)
            Button("Cancel", role: .cancel) {}
        } message: { Text($0.about) }
    }

    private func openPage(_ p: Provider) {
        if let url = p.usagePage { openURL(url) }
    }

    private func heading(_ title: String, _ about: String) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(title).font(Look.mono(16, bold: true)).foregroundColor(Look.fg).accessibilityAddTraits(.isHeader)
            Text(about).font(Look.mono(13)).foregroundColor(Look.muted).lineSpacing(3)
        }
        .padding(.top, 24)
        .padding(.bottom, 4)
    }

    /// A provider, what connecting it shows, and the button that connects it.
    private func provider(_ p: Provider, _ about: String, _ action: String?, _ run: @escaping () -> Void) -> some View {
        HStack(spacing: 0) {
            Text(p.logo).font(Look.mono(15)).foregroundColor(Look.muted).frame(width: Look.logo, alignment: .leading).accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 5) {
                Text(p.name).font(Look.mono(15)).foregroundColor(Look.fg)
                Text(about).font(Look.mono(12)).foregroundColor(Look.muted).lineSpacing(3)
            }
            Spacer(minLength: 12)
            if let action {
                Button(model.starting == p ? "Asking…" : action, action: run)
                    .buttonStyle(Boxed(small: true))
                    .fixedSize()
                    .disabled(model.starting != nil)
                    .accessibilityLabel(model.starting == p ? "Asking \(p.name) for a code" : "\(action), \(p.name)")
            }
        }
        .padding(.vertical, 12)
    }

    /// Something already connected, under its provider, with the way to remove it.
    private func saved(_ text: String, _ removalLabel: String, _ remove: @escaping () -> Void) -> some View {
        HStack(spacing: 12) {
            Text(text).font(Look.mono(14)).foregroundColor(Look.fg).lineLimit(1).truncationMode(.middle)
            Spacer(minLength: 0)
            Button("Remove", action: remove).buttonStyle(Boxed(small: true)).fixedSize().accessibilityLabel(removalLabel)
        }
        .padding(.leading, Look.logo)
        .padding(.bottom, 8)
    }

    @ViewBuilder private func keys(_ p: Provider) -> some View {
        let what = p.signsIn ? "sign-in" : "key"
        ForEach(Array((model.keys[p] ?? []).enumerated()), id: \.element) { i, key in
            let tail = key.suffix(4)
            saved("\(p.signsIn ? "Sign-in" : "Key") \(i + 1)  …\(tail)", "Remove \(p.name) \(what) ending in \(tail)") {
                removal = Removal(title: "Remove this \(what)?", about: "\(p.name), ending in \(tail).", yes: "Remove") { model.removeKey(key, from: p) }
            }
        }
    }

    /// A sign-in that is waiting for the person to approve it in the browser.
    private func waiting(_ p: SignIn.Pending) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            Text("Approve \(p.provider.name)").font(Look.mono(16, bold: true)).foregroundColor(Look.fg).accessibilityAddTraits(.isHeader)
            Text(p.typeCode ? "Enter this code on OpenAI's page, then come back here. If the page refuses codes, turn on device code sign-in under Security in your ChatGPT settings."
                : "Check that OpenDesign's page shows this code, approve, then come back here.")
                .font(Look.mono(13)).foregroundColor(Look.muted).lineSpacing(3).padding(.top, 8)
            Text(p.code).font(Look.mono(26, bold: true)).foregroundColor(Look.fg).kerning(2).textSelection(.enabled).padding(.top, 16)
            HStack(spacing: 8) {
                Button {
                    if p.typeCode { UIPasteboard.general.string = p.code }
                    openURL(p.url)
                } label: { Text(p.typeCode ? "Copy code and open" : "Open page").frame(maxWidth: .infinity) }
                    .buttonStyle(Boxed(filled: true))
                Button("Cancel") { model.cancelSignIn() }.buttonStyle(Boxed())
            }
            .padding(.top, 16)
        }
        .padding(16)
        .background(Look.raised, in: RoundedRectangle(cornerRadius: 4))
    }
}

/// Asks for one key, and keeps asking until it looks like one.
private struct KeySheet: View {
    let provider: Provider
    @EnvironmentObject private var model: Model
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL
    @Environment(\.scenePhase) private var phase
    @State private var text = ""
    @State private var problem = ""
    @FocusState private var typing: Bool

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                Text("\(provider.name) key").font(Look.mono(16, bold: true)).foregroundColor(Look.fg).accessibilityAddTraits(.isHeader)
                Text(provider.keyHint).font(Look.mono(14)).foregroundColor(Look.muted).lineSpacing(3).padding(.top, 10)
                TextField("", text: $text, prompt: Text("Paste the key").foregroundColor(Look.faint))
                    .font(Look.mono(14))
                    .foregroundColor(Look.fg)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .keyboardType(.asciiCapable)
                    .submitLabel(.done)
                    .focused($typing)
                    .onSubmit(save)
                    .accessibilityLabel("\(provider.name) key")
                    .padding(12)
                    .background(Look.bg, in: RoundedRectangle(cornerRadius: 4))
                    .overlay(RoundedRectangle(cornerRadius: 4).strokeBorder(Look.edge))
                    .padding(.top, 16)
                if !problem.isEmpty { Text(problem).font(Look.mono(12)).foregroundColor(Look.hot).padding(.top, 8) }
                HStack(spacing: 8) {
                    if let page = provider.keyPage { Button("Get a key") { openURL(page) }.buttonStyle(Boxed(small: true)) }
                    Spacer(minLength: 0)
                    Button("Cancel") { dismiss() }.buttonStyle(Boxed(small: true))
                    Button("Save key", action: save).buttonStyle(Boxed(filled: true, small: true))
                }
                .padding(.top, 16)
            }
            .padding(20)
        }
        .background(Look.raised.ignoresSafeArea())
        .overlay { if phase != .active { Look.bg.ignoresSafeArea() } }
        .presentationDetents([.height(280), .large])
        .onAppear { typing = true }
    }

    private func save() {
        guard let wrong = model.addKey(text, to: provider) else { return dismiss() }
        problem = wrong
        UIAccessibility.post(notification: .announcement, argument: wrong)
    }
}
