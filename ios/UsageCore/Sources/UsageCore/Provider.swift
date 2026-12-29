import Foundation

/// The providers, in the order they are listed.
public enum Provider: String, CaseIterable, Codable, Sendable, Identifiable {
    case codex, opencode = "opencode-go", minimax, google, anthropic, ompPass = "omp-pass", mistral, openDesign = "amr", vercel

    public var id: String { rawValue }

    public var name: String {
        switch self {
        case .codex: return "Codex"
        case .opencode: return "OpenCode Go"
        case .minimax: return "MiniMax"
        case .google: return "Google"
        case .anthropic: return "Anthropic"
        case .ompPass: return "omp pass"
        case .mistral: return "Mistral"
        case .openDesign: return "OpenDesign"
        case .vercel: return "Vercel"
        }
    }

    public var logo: String {
        switch self {
        case .codex: return "C"
        case .opencode: return "O"
        case .minimax: return "M"
        case .google: return "g"
        case .anthropic: return "A"
        case .ompPass: return "P"
        case .mistral: return "ⓜ"
        case .openDesign: return "◇"
        case .vercel: return "▲"
        }
    }

    /// Providers whose usage endpoint answers a pasted key.
    public static let pasted: [Provider] = [.opencode, .minimax, .ompPass, .mistral, .vercel]
    /// Providers asked with a key kept on this phone; OpenDesign's comes from its sign-in.
    public static let keyed: [Provider] = [.opencode, .minimax, .ompPass, .mistral, .openDesign, .vercel]

    public var signsIn: Bool { self == .codex || self == .openDesign }

    /// Where a browser can create or copy the key.
    public var keyPage: URL? {
        switch self {
        case .opencode: return URL(string: "https://opencode.ai/auth")
        case .minimax: return URL(string: "https://platform.minimax.io/user-center/payment/token-plan")
        case .ompPass: return URL(string: "https://cloud.stencil.so")
        case .mistral: return URL(string: "https://console.mistral.ai/api-keys")
        case .vercel: return URL(string: "https://vercel.com/dashboard/ai-gateway/api-keys")
        default: return nil
        }
    }

    /// The provider's own usage page, for the two that forbid other apps from using their subscription sign-in.
    public var usagePage: URL? {
        switch self {
        case .anthropic: return URL(string: "https://claude.ai/settings/usage")
        case .google: return URL(string: "https://antigravity.google.com")
        default: return nil
        }
    }

    public var keyHint: String {
        switch self {
        case .opencode: return "Go subscription key"
        case .minimax: return "Token Plan key (api.minimax.io)"
        case .ompPass: return "omp pass API key"
        case .mistral: return "API key that may read billing"
        case .vercel: return "AI Gateway key: Token Pass, credit, models"
        default: return ""
        }
    }
}
