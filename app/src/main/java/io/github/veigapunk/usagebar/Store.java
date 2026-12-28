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

/** Sources and last readings. Keys and the PC link are sealed with a key that never leaves the Keystore. */
final class Store {
    private static final String ALIAS = "usage-bar";
    private final Context context;
    private final SharedPreferences prefs;

    Store(Context context) {
        this.context = context.getApplicationContext();
        prefs = this.context.getSharedPreferences("usage", Context.MODE_PRIVATE);
    }

    String selected() {
        return prefs.getString("selected", "");
    }

    void select(String id) {
        prefs.edit().putString("selected", id).apply();
    }

    /** A random id, sent only where a provider asks for a stable client id. */
    synchronized String installId() {
        String id = prefs.getString("install", null);
        if (id == null) prefs.edit().putString("install", id = UUID.randomUUID().toString()).apply();
        return id;
    }

    PcLink pc() {
        String json = open(prefs.getString("pc", null));
        return json == null ? null : PcLink.fromJson(json);
    }

    boolean setPc(PcLink link) {
        String sealed = link == null ? null : seal(link.toJson());
        if (link != null && sealed == null) return false;
        prefs.edit().putString("pc", sealed).apply();
        write("pc.json", null);
        return true;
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
        // Readings of the previous set of keys must not outlive it.
        synchronized (Sync.LOCK) {
            JSONObject direct = read("direct.json");
            direct.remove(id);
            write("direct.json", direct);
        }
        return true;
    }

    boolean hasSource() {
        if (prefs.contains("pc")) return true;
        for (String id : Direct.IDS) if (prefs.contains("keys." + id)) return true;
        return false;
    }

    JSONObject read(String name) {
        try {
            return new JSONObject(new String(file(name).readFully(), StandardCharsets.UTF_8));
        } catch (IOException | JSONException e) {
            return new JSONObject();
        }
    }

    void write(String name, JSONObject value) {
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
