package io.github.veigapunk.usagebar;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.Locale;

/** Number and time wording, matching `ai-usage` on the PC. */
final class Fmt {
    static final String NONE = "—";

    private Fmt() {}

    /** Whole percent, never a false 0% or 100% at the edges. */
    static String pct(Double value) {
        if (value == null) return NONE;
        double v = clamp(value);
        if (v > 0 && v < 1) return "<1%";
        if (v > 99 && v < 100) return "99%";
        return (int) (v + 0.5) + "%";
    }

    static double clamp(double v) {
        return Math.max(0, Math.min(100, v));
    }

    /** Countdown to a reset: `2d 14h`, `3d`, `2h 13m`, `45m`, `now`, or empty. */
    static String resetIn(String iso, long nowMs) {
        Long at = millis(iso);
        if (at == null) return "";
        long ms = at - nowMs;
        if (ms <= 0) return "now";
        long minutes = ms / 60000, hours = minutes / 60, days = hours / 24;
        if (days > 0) return hours % 24 > 0 ? days + "d " + hours % 24 + "h" : days + "d";
        if (hours > 0) return minutes % 60 > 0 ? hours + "h " + minutes % 60 + "m" : hours + "h";
        return Math.max(1, minutes) + "m";
    }

    static String resetPhrase(String iso, long nowMs) {
        String in = resetIn(iso, nowMs);
        if (in.isEmpty()) return "";
        return in.equals("now") ? "resets now" : "resets in " + in;
    }

    static String age(long seconds) {
        if (seconds < 60) return "just now";
        if (seconds < 3600) return seconds / 60 + "m ago";
        if (seconds < 86400) return seconds / 3600 + "h ago";
        return seconds / 86400 + "d ago";
    }

    static String usd(double v) {
        String amount = String.format(Locale.US, "%.2f", Math.abs(v));
        return (v < 0 && !amount.equals("0.00") ? "-$" : "$") + amount;
    }

    /** Compact dollars for the chip: whole from $10 up. */
    static String usdShort(double v) {
        return Math.abs(v) >= 10 ? String.format(Locale.US, v < 0 ? "-$%.0f" : "$%.0f", Math.abs(v)) : usd(v);
    }

    static String tokens(double n) {
        if (n >= 1e9) return String.format(Locale.US, "%.1fB", n / 1e9);
        if (n >= 1e6) return String.format(Locale.US, "%.1fM", n / 1e6);
        if (n >= 1e3) return String.format(Locale.US, "%.1fK", n / 1e3);
        return String.valueOf((long) n);
    }

    static Long millis(String iso) {
        if (iso == null || iso.isEmpty()) return null;
        try {
            return OffsetDateTime.parse(iso.replace(' ', 'T')).toInstant().toEpochMilli();
        } catch (DateTimeParseException e) {
            try {
                return Instant.parse(iso.replace(' ', 'T') + "Z").toEpochMilli();
            } catch (DateTimeParseException again) {
                return null;
            }
        }
    }

    static String iso(long ms) {
        return Instant.ofEpochSecond(ms / 1000).toString();
    }

    /** The bounded reason codes `ai-usage` records, in plain words. */
    static String reason(String code) {
        if (code == null || code.isEmpty()) return "";
        switch (code) {
            case "partial_usage": return "Some accounts did not report";
            case "budget_exhausted": return "Budget exhausted";
            case "no_used_pct": return "The provider sent no usage numbers";
            case "no_auth": return "Key rejected";
            case "forbidden": return "This key has no access to usage";
            case "login_expired": return "Sign-in expired, sign in again";
            case "sign_in_timeout": return "The code ran out of time";
            case "sign_in_refused": return "The provider refused the sign-in";
            case "no_login": case "no_credentials": return "Not signed in on the PC";
            case "no_omp_usage": return "omp reported no usage";
            case "no_plan": return "This key has no active plan";
            case "network": return "No connection";
            case "timeout": return "The provider did not answer in time";
            case "bad_payload": case "no_json": return "The provider sent an unexpected answer";
            case "no_cli": return "Command-line tool missing on the PC";
            case "no_credits": return "No credits left";
            case "no_workspace": return "No active workspace";
            default: return code.startsWith("http_") ? "Provider error " + code.substring(5) : code.replace('_', ' ');
        }
    }
}
