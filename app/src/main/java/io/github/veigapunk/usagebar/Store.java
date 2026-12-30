package io.github.veigapunk.usagebar;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Sources and last readings. Keys and sign-ins are sealed with a key that never leaves the Keystore. */
final class Store {
    private static final String ALIAS = "usage-bar";
    private final Context context;
    private final SharedPreferences prefs;

    Store(Context context) {
        this.context = context.getApplicationContext();
        prefs = this.context.getSharedPreferences("usage", Context.MODE_PRIVATE);
        if (prefs.contains("pc")) forgetPc();
    }

    /** Versions before 0.3 could pair with a PC. Its token must not stay behind. */
    private void forgetPc() {
        write("pc.json", null);
        new File(context.getCacheDir(), "pair.jpg").delete();
        prefs.edit().remove("pc").apply();
    }

    /** The provider this widget shows; widgets placed before per-widget choice fall back to the old key. */
    String selected(int widgetId) {
        return prefs.getString("widget.selected." + widgetId, prefs.getString("selected", ""));
    }

    void select(int widgetId, String id) {
        prefs.edit().putString("widget.selected." + widgetId, id).apply();
    }

    void forgetSelected(int widgetId) {
        prefs.edit().remove("widget.selected." + widgetId).apply();
    }

    /** A random id, sent only where a provider asks for a stable client id. */
    synchronized String installId() {
        String id = prefs.getString("install", null);
        if (id == null) prefs.edit().putString("install", id = UUID.randomUUID().toString()).apply();
        return id;
    }

    List<String> keys(String id) {
        List<String> out = new ArrayList<>();
        String json = open(prefs.getString("keys." + id, null));
        if (json == null) return out;
        try {
            JSONArray a = new JSONArray(json);
            for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
        } catch (JSONException e) {
            out.clear();
        }
        return out;
    }

    boolean setKeys(String id, List<String> keys) {
        String sealed = keys.isEmpty() ? null : seal(new JSONArray(keys).toString());
        if (!keys.isEmpty() && sealed == null) return false;
        prefs.edit().putString("keys." + id, sealed).apply();
        return forget(id);
    }

    /** Readings of the previous set of keys or accounts must not outlive it. */
    private boolean forget(String id) {
        synchronized (Sync.LOCK) {
            JSONObject direct = read("direct.json");
            direct.remove(id);
            write("direct.json", direct);
        }
        return true;
    }

    /** Codex accounts signed in on this phone, oldest first. */
    List<JSONObject> codex() {
        List<JSONObject> out = new ArrayList<>();
        String json = open(prefs.getString("codex", null));
        if (json == null) return out;
        try {
            JSONArray a = new JSONArray(json);
            for (int i = 0; i < a.length(); i++) out.add(a.getJSONObject(i));
        } catch (JSONException e) {
            out.clear();
        }
        return out;
    }

    /** Adds an account, or replaces the sign-in of one already here. */
    boolean addCodex(JSONObject account) {
        synchronized (Sync.LOCK) {
            List<JSONObject> all = codex();
            int at = indexOf(all, Rec.str(account, "id"), Rec.str(account, "email"));
            if (at < 0) all.add(account);
            else all.set(at, account);
            return saveCodex(all) && forget("codex");
        }
    }

    void removeCodex(JSONObject account) {
        synchronized (Sync.LOCK) {
            List<JSONObject> all = codex();
            int at = indexOf(all, Rec.str(account, "id"), Rec.str(account, "email"));
            if (at < 0) return;
            all.remove(at);
            if (saveCodex(all)) forget("codex");
        }
    }

    /** Keeps renewed tokens, unless the account was removed while they were on their way. */
    void renewCodex(JSONObject account) {
        synchronized (Sync.LOCK) {
            List<JSONObject> all = codex();
            int at = indexOf(all, Rec.str(account, "id"), Rec.str(account, "email"));
            if (at < 0) return;
            all.set(at, account);
            saveCodex(all);
        }
    }

    /** One email can hold several workspaces, and one workspace several people. */
    private static int indexOf(List<JSONObject> all, String id, String email) {
        for (int i = 0; i < all.size(); i++) {
            if (id.equals(Rec.str(all.get(i), "id")) && email.equals(Rec.str(all.get(i), "email"))) return i;
        }
        return -1;
    }

    private boolean saveCodex(List<JSONObject> all) {
        String sealed = all.isEmpty() ? null : seal(new JSONArray(all).toString());
        if (!all.isEmpty() && sealed == null) return false;
        // Written before returning: a lost renewal would end the sign-in.
        return prefs.edit().putString("codex", sealed).commit();
    }

    /** A sign-in the user is approving in the browser; it survives this app being closed meanwhile. */
    SignIn.Pending pending() {
        SignIn.Pending p = pendingIncludingExpired();
        return p == null || p.expiresAt <= System.currentTimeMillis() ? null : p;
    }

    /** Also returns an expired sign-in, so polling can say why it stopped and clear it. */
    SignIn.Pending pendingIncludingExpired() {
        String json = open(prefs.getString("pending", null));
        return json == null ? null : SignIn.Pending.fromJson(json);
    }

    boolean setPending(SignIn.Pending p) {
        String sealed = p == null ? null : seal(p.toJson());
        prefs.edit().putString("pending", sealed).apply();
        return p == null || sealed != null;
    }

    /** Saves what {@link SignIn#poll} brought back. */
    boolean finish(SignIn.Pending p, String result) {
        setPending(null);
        if (p.id.equals(SignIn.CODEX)) {
            try {
                return addCodex(new JSONObject(result));
            } catch (JSONException e) {
                return false;
            }
        }
        List<String> keys = keys(p.id);
        if (!keys.contains(result)) keys.add(result);
        return setKeys(p.id, keys);
    }

    boolean hasSource() {
        if (prefs.contains("codex")) return true;
        for (String id : Direct.IDS) if (prefs.contains("keys." + id)) return true;
        return false;
    }

    JSONObject read(String name) {
        synchronized (Sync.LOCK) {
            try {
                return new JSONObject(new String(file(name).readFully(), StandardCharsets.UTF_8));
            } catch (IOException | JSONException e) {
                return new JSONObject();
            }
        }
    }

    void write(String name, JSONObject value) {
        synchronized (Sync.LOCK) {
            AtomicFile file = file(name);
            if (value == null) {
                file.delete();
                return;
            }
            FileOutputStream out = null;
            try {
                out = file.startWrite();
                out.write(value.toString().getBytes(StandardCharsets.UTF_8));
                file.finishWrite(out);
            } catch (IOException e) {
                if (out != null) file.failWrite(out);
            }
        }
    }

    private AtomicFile file(String name) {
        return new AtomicFile(new File(context.getFilesDir(), name));
    }

    private static synchronized SecretKey key() throws GeneralSecurityException, IOException {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        SecretKey key = (SecretKey) store.getKey(ALIAS, null);
        if (key != null) return key;
        KeyGenerator gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        gen.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());
        return gen.generateKey();
    }

    private static String seal(String plain) {
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, key());
            byte[] body = c.doFinal(plain.getBytes(StandardCharsets.UTF_8)), iv = c.getIV();
            byte[] all = new byte[iv.length + body.length];
            System.arraycopy(iv, 0, all, 0, iv.length);
            System.arraycopy(body, 0, all, iv.length, body.length);
            return Base64.encodeToString(all, Base64.NO_WRAP);
        } catch (GeneralSecurityException | IOException e) {
            return null;
        }
    }

    private static String open(String sealed) {
        if (sealed == null) return null;
        try {
            byte[] all = Base64.decode(sealed, Base64.NO_WRAP);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, all, 0, 12));
            return new String(c.doFinal(all, 12, all.length - 12), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IOException | IllegalArgumentException e) {
            return null;
        }
    }
}
