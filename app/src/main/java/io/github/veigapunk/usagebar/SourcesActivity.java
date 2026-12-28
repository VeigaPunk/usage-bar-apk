package io.github.veigapunk.usagebar;

import android.app.Activity;
import android.app.AlertDialog;
import android.appwidget.AppWidgetManager;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.InputType;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.List;

/** Where readings come from: sign-ins and keys kept on this phone, and a paired PC if there is one. */
public final class SourcesActivity extends Activity {
    private static final int PHOTO = 1;
    private Store store;
    private LinearLayout list;
    private ScrollView scroll;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable ask = this::askOnce;
    private boolean visible, shown;
    /** Shared, because a rotated screen must not collect the same one-time answer twice. */
    private static boolean asking;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        // Keys and pairing links pass through here; keep them out of screenshots and recents.
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        store = new Store(this);
        LinearLayout root = Ui.column(this);
        Ui.insets(this, root);
        scroll = new ScrollView(this);
        list = Ui.column(this);
        int side = Ui.dp(this, 16);
        list.setPadding(side, Ui.dp(this, 16), side, Ui.dp(this, 32));
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        render();
        if (state == null) handle(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handle(intent);
    }

    private void handle(Intent intent) {
        if (Intent.ACTION_VIEW.equals(intent.getAction()) && intent.getData() != null) pair(intent.getData().toString());
    }

    private void render() {
        list.removeAllViews();
        SignIn.Pending waiting = store.pending();
        shown = waiting != null;
        if (shown) waiting(waiting);

        heading("Sign in", waiting == null ? 0 : 36);
        note("You approve on the provider's own page. This phone keeps the sign-in, encrypted.");
        provider(SignIn.CODEX, "ChatGPT plan limits", "Sign in", () -> signIn(SignIn.CODEX));
        for (JSONObject account : store.codex()) {
            String who = Rec.str(account, "email").isEmpty() ? "ChatGPT account" : Rec.str(account, "email");
            saved(who, "Remove " + who, () -> ask("Sign out here?", who, "Sign out", () -> {
                store.removeCodex(account);
                changed();
            }));
        }
        provider(SignIn.OPEN_DESIGN, "Coding Plan and wallet", "Sign in", () -> signIn(SignIn.OPEN_DESIGN));
        savedKeys(SignIn.OPEN_DESIGN);

        heading("Keys", 36);
        note("Encrypted on this phone and sent only to their own provider.");
        for (String id : Direct.IDS) {
            if (SignIn.offers(id)) continue;
            // One Vercel key already speaks for the whole team.
            boolean full = id.equals("vercel") && !store.keys(id).isEmpty();
            provider(id, hint(id), full ? null : "Add", () -> addKey(id));
            savedKeys(id);
        }

        heading("Claude and Google", 36);
        note("Neither lets other apps sign in to read your limits, so these open their own usage pages.");
        for (String id : new String[] {"anthropic", "google"}) {
            provider(id, id.equals("google") ? "Antigravity, under Settings, Usage" : "Claude plan limits", "Open",
                () -> open(Direct.usagePage(id)));
        }
        PcLink pc = store.pc();
        if (pc == null) {
            note("Optional: if you run omarchy-usage-tray, pairing shows their numbers here. On the PC, run ai-usage pair.");
            LinearLayout buttons = Ui.row(this);
            buttons.setPadding(0, Ui.dp(this, 12), 0, 0);
            buttons.addView(Ui.button(this, "Scan code", false, this::scan), Ui.grow());
            LinearLayout.LayoutParams second = Ui.grow();
            second.setMarginStart(Ui.dp(this, 8));
            buttons.addView(Ui.button(this, "Paste link", false, this::paste), second);
            list.addView(buttons, Ui.fill());
        } else {
            String error = Rec.str(store.read("pc.json"), "error");
            note(error.isEmpty() ? "Paired: " + String.join(", ", pc.hosts) : MainActivity.pcNotice(error));
            LinearLayout.LayoutParams p = Ui.fill();
            p.topMargin = Ui.dp(this, 12);
            list.addView(Ui.button(this, "Unpair", false, () -> ask("Unpair this PC?",
                "The phone forgets the link. To revoke it on the PC too, run ai-usage unpair.", "Unpair", () -> {
                    store.setPc(null);
                    changed();
                })), p);
        }

        AppWidgetManager widgets = getSystemService(AppWidgetManager.class);
        if (widgets == null || !widgets.isRequestPinAppWidgetSupported()) return;
        heading("Home screen", 36);
        note("The bar as a widget. Tap its meters for the next provider.");
        LinearLayout.LayoutParams p = Ui.fill();
        p.topMargin = Ui.dp(this, 12);
        list.addView(Ui.button(this, "Add widget", false, () ->
            widgets.requestPinAppWidget(new ComponentName(this, BarWidget.class), null, null)), p);
    }

    private void provider(String id, String about, String action, Runnable run) {
        LinearLayout row = Ui.row(this);
        row.setPadding(0, Ui.dp(this, 12), 0, 0);
        LinearLayout words = Ui.column(this);
        words.addView(Ui.text(this, Rec.name(id), 15, Ui.FG, false), Ui.fill());
        words.addView(Ui.text(this, about, 12, Ui.MUTED, false), Ui.fill());
        row.addView(words, Ui.grow());
        if (action != null) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
            p.setMarginStart(Ui.dp(this, 12));
            View button = Ui.button(this, action, false, run);
            button.setContentDescription(action + ", " + Rec.name(id));
            row.addView(button, p);
        }
        list.addView(row, Ui.fill());
    }

    private void saved(String text, String removal, Runnable remove) {
        LinearLayout row = Ui.row(this);
        row.setPadding(0, Ui.dp(this, 8), 0, 0);
        row.addView(Ui.text(this, text, 14, Ui.FG, false), Ui.grow());
        View button = Ui.button(this, "Remove", false, remove);
        button.setContentDescription(removal);
        row.addView(button);
        list.addView(row, Ui.fill());
    }

    private void savedKeys(String id) {
        List<String> keys = store.keys(id);
        for (int i = 0; i < keys.size(); i++) {
            String key = keys.get(i), tail = key.substring(Math.max(0, key.length() - 4));
            String what = SignIn.offers(id) ? "sign-in" : "key";
            saved((i + 1) + "  …" + tail, "Remove " + Rec.name(id) + " " + what + " ending in " + tail,
                () -> ask("Remove this " + what + "?", Rec.name(id) + ", ending in " + tail + ".", "Remove", () -> {
                    List<String> now = store.keys(id);
                    now.remove(key);
                    store.setKeys(id, now);
                    changed();
                }));
        }
    }

    private void waiting(SignIn.Pending p) {
        heading("Approve " + Rec.name(p.id), 0);
        note(p.typeCode() ? "Enter this code on OpenAI's page, then come back here. If the page refuses codes, turn on "
            + "device code sign-in under Security in your ChatGPT settings." : "Check that OpenDesign's page shows this code, approve, then come back here.");
        TextView code = Ui.text(this, p.code, 22, Ui.FG, true);
        code.setTextIsSelectable(true);
        code.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 14));
        list.addView(code, Ui.fill());
        LinearLayout buttons = Ui.row(this);
        buttons.addView(Ui.button(this, p.typeCode() ? "Copy code and open" : "Open page", true, () -> approve(p)), Ui.grow());
        LinearLayout.LayoutParams second = new LinearLayout.LayoutParams(-2, -2);
        second.setMarginStart(Ui.dp(this, 8));
        buttons.addView(Ui.button(this, "Cancel", false, () -> {
            store.setPending(null);
            render();
        }), second);
        list.addView(buttons, Ui.fill());
    }

    private void signIn(String id) {
        say("Asking " + Rec.name(id) + " for a code");
        new Thread(() -> {
            try {
                SignIn.Pending p = SignIn.start(id, Http.POST, System.currentTimeMillis());
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    if (!store.setPending(p)) {
                        say("This phone couldn't encrypt the sign-in, so it wasn't started.");
                        return;
                    }
                    render();
                    scroll.scrollTo(0, 0);
                    poll();
                });
            } catch (Http.Fail e) {
                runOnUiThread(() -> say("Couldn't start: " + Fmt.reason(e.code)));
            }
        }, "sign-in").start();
    }

    private void approve(SignIn.Pending p) {
        ClipboardManager clipboard = getSystemService(ClipboardManager.class);
        if (p.typeCode() && clipboard != null) clipboard.setPrimaryClip(ClipData.newPlainText("Sign-in code", p.code));
        open(p.url);
    }

    private void open(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (ActivityNotFoundException e) {
            say("No browser here to open " + Uri.parse(url).getHost());
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        visible = true;
        poll();
    }

    @Override
    protected void onStop() {
        visible = false;
        main.removeCallbacks(ask);
        super.onStop();
    }

    /** Asks while this screen is open; coming back from the browser asks at once. */
    private void poll() {
        main.removeCallbacks(ask);
        if (visible) main.post(ask);
    }

    private void askOnce() {
        SignIn.Pending p = store.pending();
        if (p == null) {
            if (shown) render();
            return;
        }
        if (asking) {
            main.postDelayed(ask, 500);
            return;
        }
        asking = true;
        new Thread(() -> {
            String result = null, error = null;
            try {
                result = SignIn.poll(p, Http.POST, System.currentTimeMillis());
            } catch (Http.Fail e) {
                if (!SignIn.retry(e.code)) error = e.code;
            }
            String got = result, failed = error;
            main.post(() -> answered(p, got, failed));
        }, "sign-in").start();
    }

    private void answered(SignIn.Pending p, String got, String failed) {
        asking = false;
        SignIn.Pending now = store.pending();
        // Cancelled, or replaced by a newer sign-in, while the request was out.
        if (now == null || !now.device.equals(p.device)) {
            if (visible && now != null) main.post(ask);
            return;
        }
        if (got != null) {
            boolean kept = store.finish(p, got);
            say(kept ? Rec.name(p.id) + " is signed in" : "This phone couldn't encrypt the sign-in, so it wasn't saved.");
            changed();
        } else if (failed != null) {
            store.setPending(null);
            say("Sign-in stopped: " + Fmt.reason(failed));
            if (!isDestroyed()) render();
        } else if (visible) {
            main.postDelayed(ask, p.intervalMs);
        }
    }

    private static String hint(String id) {
        switch (id) {
            case "opencode-go": return "Go subscription key";
            case "minimax": return "Token Plan key (api.minimax.io)";
            case "omp-pass": return "omp pass API key";
            case "mistral": return "API key that may read billing";
            default: return "AI Gateway key: Token Pass, credit, models";
        }
    }

    private void addKey(String id) {
        input(Rec.name(id) + " key", "Paste the key", "Save key", Direct.keyPage(id), text -> {
            String key = text.replaceAll("\\s+", "");
            if (key.length() < 8 || !key.matches("[\\x21-\\x7e]+")) return "That doesn't look like a key.";
            List<String> keys = store.keys(id);
            if (keys.contains(key)) return "That key is already saved.";
            keys.add(key);
            if (!store.setKeys(id, keys)) return "This phone couldn't encrypt the key, so it wasn't saved.";
            changed();
            return null;
        });
    }

    private void paste() {
        input("Pair with PC", "aiusage://pair?…", "Continue", "", text -> {
            if (PcLink.parse(text) == null) return "That isn't a whole pairing link. Copy it again from the PC.";
            pair(text);
            return null;
        });
    }

    /** A link can also arrive from a web page, so pairing always asks first. */
    private void pair(String text) {
        PcLink link = PcLink.parse(text);
        if (link == null) {
            say("That isn't a whole pairing link. Run ai-usage pair again.");
            return;
        }
        ask("Pair with this PC?", String.join("\n", link.hosts) + "\n\nOnly continue if you just ran ai-usage pair on it.", "Pair", () -> {
            if (!store.setPc(link)) {
                say("This phone couldn't encrypt the link, so it wasn't saved.");
                return;
            }
            changed();
            startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP));
            finish();
        });
    }

    private void scan() {
        Uri photo = PhotoProvider.fresh(this);
        Intent shoot = new Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT, photo)
            .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        shoot.setClipData(ClipData.newRawUri("", photo));
        try {
            startActivityForResult(shoot, PHOTO);
            say("Take a photo of the code on the PC");
        } catch (ActivityNotFoundException | SecurityException e) {
            say("No camera app here. Paste the link instead.");
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PHOTO) return;
        if (result != RESULT_OK) {
            PhotoProvider.delete(this);
            return;
        }
        new Thread(() -> {
            String text = QrPhoto.read(PhotoProvider.file(this));
            PhotoProvider.delete(this);
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                if (text == null) say("No code found in the photo. Move closer, or paste the link.");
                else pair(text);
            });
        }, "qr").start();
    }

    private void changed() {
        MainActivity.forgetLastSync();
        SyncJob.schedule(this);
        BarWidget.updateAll(this);
        render();
    }

    private void heading(String text, int topDp) {
        TextView t = Ui.text(this, text, 18, Ui.FG, true);
        t.setPadding(0, Ui.dp(this, topDp), 0, Ui.dp(this, 6));
        Ui.heading(t);
        list.addView(t, Ui.fill());
    }

    private void note(String text) {
        list.addView(Ui.text(this, text, 13, Ui.MUTED, false), Ui.fill());
    }

    private void say(String text) {
        Toast.makeText(this, text, Toast.LENGTH_LONG).show();
    }

    private void ask(String title, String body, String yes, Runnable action) {
        new AlertDialog.Builder(this).setTitle(title).setMessage(body)
            .setPositiveButton(yes, (d, w) -> action.run()).setNegativeButton("Cancel", null).show();
    }

    private interface Check {
        /** Null when accepted, otherwise what to fix. */
        String accept(String text);
    }

    private void input(String title, String placeholder, String yes, String page, Check check) {
        EditText field = new EditText(this);
        field.setHint(placeholder);
        field.setTypeface(Ui.mono(this, false));
        field.setTextSize(14);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        FrameLayout frame = new FrameLayout(this);
        int side = Ui.dp(this, 20);
        frame.setPadding(side, Ui.dp(this, 8), side, 0);
        frame.addView(field);
        AlertDialog.Builder builder = new AlertDialog.Builder(this).setTitle(title).setView(frame)
            .setPositiveButton(yes, null).setNegativeButton("Cancel", null);
        if (!page.isEmpty()) builder.setNeutralButton("Get a key", (d, w) -> open(page));
        AlertDialog dialog = builder.create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        field.requestFocus();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String problem = check.accept(field.getText().toString());
            if (problem == null) dialog.dismiss();
            else field.setError(problem);
        }));
        dialog.show();
    }
}
