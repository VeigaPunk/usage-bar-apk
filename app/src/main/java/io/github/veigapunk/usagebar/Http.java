package io.github.veigapunk.usagebar;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.Timer;
import java.util.TimerTask;
import java.util.concurrent.atomic.AtomicBoolean;

/** Ask for one JSON object, or fail with a short reason that never holds a secret. */
interface Http {
    JSONObject get(String url, String... headers) throws Fail;

    final class Fail extends Exception {
        final String code;

        Fail(String code) {
            super(code);
            this.code = code;
        }
    }

    /** Sends `body` as JSON, or as a form when it carries {@link #FORM}. */
    interface Post {
        JSONObject post(String url, JSONObject body) throws Fail;
    }

    int LIMIT = 4 << 20;
    String FORM = "\u0000form";
    Timer TIMER = new Timer("http-deadline", true);

    Post POST = (url, body) -> {
        try {
            boolean form = body.has(FORM);
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            return send(c, 15000, (form ? form(body) : body.toString()).getBytes(StandardCharsets.UTF_8),
                "Content-Type", form ? "application/x-www-form-urlencoded" : "application/json");
        } catch (IOException e) {
            throw new Fail("network");
        }
    };

    static String form(JSONObject body) throws IOException {
        StringBuilder out = new StringBuilder();
        for (Iterator<String> it = body.keys(); it.hasNext(); ) {
            String key = it.next();
            if (key.equals(FORM)) continue;
            if (out.length() > 0) out.append('&');
            out.append(URLEncoder.encode(key, "UTF-8")).append('=').append(URLEncoder.encode(body.optString(key), "UTF-8"));
        }
        return out.toString();
    }

    Http DIRECT = (url, headers) -> {
        try {
            return read((HttpURLConnection) new URL(url).openConnection(), 15000, headers);
        } catch (IOException e) {
            throw new Fail("network");
        }
    };

    static JSONObject read(HttpURLConnection c, int timeoutMs, String... headers) throws Fail {
        return send(c, timeoutMs, null, headers);
    }

    static JSONObject send(HttpURLConnection c, int timeoutMs, byte[] body, String... headers) throws Fail {
        AtomicBoolean expired = new AtomicBoolean();
        TimerTask watchdog = new TimerTask() {
            @Override public void run() {
                expired.set(true);
                c.disconnect();
            }
        };
        // SO_TIMEOUT only limits idle time between reads, so a trickling peer needs a wall-clock deadline.
        TIMER.schedule(watchdog, timeoutMs * 2L);
        try {
            c.setConnectTimeout(timeoutMs);
            c.setReadTimeout(timeoutMs);
            // A redirect would carry the key to another address.
            c.setInstanceFollowRedirects(false);
            c.setUseCaches(false);
            c.setRequestProperty("Accept", "application/json");
            c.setRequestProperty("User-Agent", "usage-bar-apk/0.2");
            for (int i = 0; i + 1 < headers.length; i += 2) c.setRequestProperty(headers[i], headers[i + 1]);
            if (body != null) {
                c.setFixedLengthStreamingMode(body.length);
                try (OutputStream out = c.getOutputStream()) {
                    out.write(body);
                }
            }
            int code = c.getResponseCode();
            if (code == 401) throw new Fail("no_auth");
            if (code == 402) throw new Fail("no_credits");
            if (code == 403) throw new Fail("forbidden");
            if (code != 200 && code != 201) throw new Fail("http_" + code);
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
            throw new Fail(expired.get() ? "timeout" : "network");
        } catch (JSONException e) {
            throw new Fail("bad_payload");
        } finally {
            watchdog.cancel();
            c.disconnect();
        }
    }
}
