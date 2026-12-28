package io.github.veigapunk.usagebar;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** GET one JSON object, or fail with a short reason that never holds a secret. */
interface Http {
    JSONObject get(String url, String... headers) throws Fail;

    final class Fail extends Exception {
        final String code;

        Fail(String code) {
            super(code);
            this.code = code;
        }
    }

    int LIMIT = 4 << 20;

    Http DIRECT = (url, headers) -> {
        try {
            return read((HttpURLConnection) new URL(url).openConnection(), 15000, headers);
        } catch (IOException e) {
            throw new Fail("network");
        }
    };

    static JSONObject read(HttpURLConnection c, int timeoutMs, String... headers) throws Fail {
        try {
            c.setConnectTimeout(timeoutMs);
            c.setReadTimeout(timeoutMs);
            // A redirect would carry the key to another address.
            c.setInstanceFollowRedirects(false);
            c.setUseCaches(false);
            c.setRequestProperty("Accept", "application/json");
            c.setRequestProperty("User-Agent", "usage-bar-apk/0.1");
            for (int i = 0; i + 1 < headers.length; i += 2) c.setRequestProperty(headers[i], headers[i + 1]);
            int code = c.getResponseCode();
            if (code == 401) throw new Fail("no_auth");
            if (code == 402) throw new Fail("no_credits");
            if (code == 403) throw new Fail("forbidden");
            if (code != 200) throw new Fail("http_" + code);
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                for (int n; (n = in.read(buf)) > 0; ) {
                    out.write(buf, 0, n);
                    if (out.size() > LIMIT) throw new Fail("bad_payload");
                }
                return new JSONObject(new String(out.toByteArray(), StandardCharsets.UTF_8));
            }
        } catch (SocketTimeoutException e) {
            throw new Fail("timeout");
        } catch (IOException e) {
            throw new Fail("network");
        } catch (JSONException e) {
            throw new Fail("bad_payload");
        } finally {
            c.disconnect();
        }
    }
}
