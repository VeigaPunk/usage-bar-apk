package io.github.veigapunk.usagebar;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.net.Socket;
import java.net.URI;
import java.net.URL;
import java.net.URLDecoder;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.List;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509ExtendedTrustManager;

/** The link `ai-usage pair` prints: where the PC is, its certificate's hash, and the token. */
final class PcLink {
    final List<String> hosts = new ArrayList<>();
    private String token = "", fingerprint = "";

    private PcLink() {}

    /** Null when the text is not a complete pairing link. */
    static PcLink parse(String text) {
        if (text == null) return null;
        int at = text.indexOf("aiusage://pair?");
        if (at < 0) return null;
        PcLink link = new PcLink();
        String version = "";
        // A terminal may wrap the pasted link.
        String query = text.substring(at + 15).replaceAll("\\s+", "");
        try {
            for (String pair : query.split("&")) {
                int eq = pair.indexOf('=');
                if (eq < 0) continue;
                String value = URLDecoder.decode(pair.substring(eq + 1), "UTF-8");
                switch (pair.substring(0, eq)) {
                    case "v": version = value; break;
                    case "h": if (validHost(value)) link.hosts.add(value); break;
                    case "t": link.token = value; break;
                    case "fp": link.fingerprint = value.toLowerCase(java.util.Locale.ROOT); break;
                    default: break;
                }
            }
        } catch (java.io.UnsupportedEncodingException | IllegalArgumentException e) {
            return null;
        }
        boolean whole = version.equals("1") && !link.hosts.isEmpty() && link.token.matches("[A-Za-z0-9_-]{20,}")
            && link.fingerprint.matches("[0-9a-f]{64}");
        return whole ? link : null;
    }

    private static boolean validHost(String host) {
        try {
            URI u = new URI("https://" + host);
            return u.getHost() != null && u.getPort() > 0 && u.getUserInfo() == null && u.getPath().isEmpty();
        } catch (java.net.URISyntaxException e) {
            return false;
        }
    }

    String toJson() {
        try {
            return new JSONObject().put("h", new JSONArray(hosts)).put("t", token).put("fp", fingerprint).toString();
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    static PcLink fromJson(String json) {
        try {
            JSONObject o = new JSONObject(json);
            PcLink link = new PcLink();
            JSONArray h = o.getJSONArray("h");
            for (int i = 0; i < h.length(); i++) link.hosts.add(h.getString(i));
            link.token = o.getString("t");
            link.fingerprint = o.getString("fp");
            return link;
        } catch (JSONException e) {
            return null;
        }
    }

    /** Tries each address in turn: home network first, then e.g. Tailscale. */
    JSONObject fetch() throws Http.Fail {
        Http.Fail last = new Http.Fail("network");
        for (String host : hosts) {
            try {
                HttpsURLConnection c = (HttpsURLConnection) new URL("https://" + host + "/v1/status").openConnection();
                c.setSSLSocketFactory(pinned());
                // The pinned certificate is the PC's identity; its address changes.
                c.setHostnameVerifier((name, session) -> true);
                JSONObject body = Http.read(c, 5000, "Authorization", "Bearer " + token);
                if (body.optJSONObject("providers") == null) throw new Http.Fail("bad_payload");
                return body;
            } catch (Http.Fail e) {
                // A PC that answered beats an address that did not.
                if (!last.code.equals("no_auth")) last = e;
            } catch (IOException | GeneralSecurityException e) {
                last = new Http.Fail("network");
            }
        }
        throw last;
    }

    private javax.net.ssl.SSLSocketFactory pinned() throws GeneralSecurityException {
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, new TrustManager[] {new Pin(fingerprint)}, null);
        return context.getSocketFactory();
    }

    /** Accepts exactly one certificate: the one whose hash came with the pairing link. */
    private static final class Pin extends X509ExtendedTrustManager {
        private final String want;

        Pin(String want) {
            this.want = want;
        }

        private void check(X509Certificate[] chain) throws CertificateException {
            try {
                if (chain == null || chain.length == 0) throw new CertificateException("no certificate");
                byte[] got = MessageDigest.getInstance("SHA-256").digest(chain[0].getEncoded());
                StringBuilder hex = new StringBuilder();
                for (byte b : got) hex.append(String.format("%02x", b));
                if (!hex.toString().equals(want)) throw new CertificateException("not the paired PC");
            } catch (GeneralSecurityException e) {
                throw e instanceof CertificateException ? (CertificateException) e : new CertificateException(e);
            }
        }

        @Override public void checkServerTrusted(X509Certificate[] c, String a) throws CertificateException { check(c); }
        @Override public void checkServerTrusted(X509Certificate[] c, String a, Socket s) throws CertificateException { check(c); }
        @Override public void checkServerTrusted(X509Certificate[] c, String a, SSLEngine e) throws CertificateException { check(c); }
        @Override public void checkClientTrusted(X509Certificate[] c, String a) throws CertificateException { throw new CertificateException(); }
        @Override public void checkClientTrusted(X509Certificate[] c, String a, Socket s) throws CertificateException { throw new CertificateException(); }
        @Override public void checkClientTrusted(X509Certificate[] c, String a, SSLEngine e) throws CertificateException { throw new CertificateException(); }
        @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
    }
}
