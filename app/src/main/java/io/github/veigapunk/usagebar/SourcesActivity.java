package io.github.veigapunk.usagebar;

import android.app.Activity;
import android.appwidget.AppWidgetManager;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.View;
import android.view.WindowManager;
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

        LinearLayout head = Ui.row(this);
        head.setPadding(Ui.dp(this, 4), Ui.dp(this, 6), Ui.dp(this, Ui.SIDE), Ui.dp(this, 6));
        head.addView(Ui.icon(this, R.drawable.ic_back, "Back", this::finish));
        TextView title = Ui.text(this, getString(R.string.sources), Ui.TITLE, Ui.FG, true);
        Ui.heading(title);
        head.addView(title, Ui.wrap(this, 4));
        root.addView(head, Ui.fill());

        scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        list = Ui.column(this);
        int side = Ui.dp(this, Ui.SIDE);
        list.setPadding(side, Ui.dp(this, 8), side, 0);
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        Ui.insets(this, root, scroll, 32);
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

        section("Sign in", "You approve on the provider's own page. This phone keeps the sign-in, encrypted.");
        provider(SignIn.CODEX, "ChatGPT plan limits", "Sign in", () -> signIn(SignIn.CODEX));
        for (JSONObject account : store.codex()) {
            String who = Rec.str(account, "email").isEmpty() ? "ChatGPT account" : Rec.str(account, "email");
            saved("", who, "Remove " + who, () -> Dialogs.confirm(this, "Sign out here?", who, "Sign out", () -> {
                store.removeCodex(account);
                changed();
            }));
        }
        list.addView(Ui.rule(this, 0));
        provider(SignIn.OPEN_DESIGN, "Coding Plan and wallet", "Sign in", () -> signIn(SignIn.OPEN_DESIGN));
        savedKeys(SignIn.OPEN_DESIGN);

        section("Keys", "Encrypted on this phone and sent only to their own provider.");
        boolean first = true;
        for (String id : Direct.IDS) {
            if (SignIn.offers(id)) continue;
            if (!first) list.addView(Ui.rule(this, 0));
            first = false;
            // One Vercel key already speaks for the whole team.
            boolean full = id.equals("vercel") && !store.keys(id).isEmpty();
            provider(id, hint(id), full ? null : "Add", () -> addKey(id));
            savedKeys(id);
        }

        section("Claude and Google", "Neither lets other apps sign in to read your limits, so these open their own usage pages.");
        provider("anthropic", "Claude plan limits", "Open", () -> open(Direct.usagePage("anthropic")));
        list.addView(Ui.rule(this, 0));
        provider("google", "Antigravity, under Settings, Usage", "Open", () -> open(Direct.usagePage("google")));
        PcLink pc = store.pc();
        if (pc == null) {
            list.addView(Ui.prose(this, "Optional: if you run omarchy-usage-tray, pairing shows their numbers here. "
                + "On the PC, run ai-usage pair.", 13, Ui.MUTED), Ui.fill(this, 8));
            LinearLayout buttons = Ui.row(this);
            buttons.addView(Ui.button(this, "Scan code", false, this::scan), Ui.grow());
            LinearLayout.LayoutParams second = Ui.grow();
            second.setMarginStart(Ui.dp(this, 8));
            buttons.addView(Ui.button(this, "Paste link", false, this::paste), second);
            list.addView(buttons, Ui.fill(this, 12));
        } else {
            String error = Rec.str(store.read("pc.json"), "error");
            list.addView(Ui.prose(this, error.isEmpty() ? "Paired with a PC at " + String.join(", ", pc.hosts)
                : MainActivity.pcNotice(error), 13, Ui.MUTED), Ui.fill(this, 8));
            list.addView(Ui.button(this, "Unpair", false, () -> Dialogs.confirm(this, "Unpair this PC?",
                "The phone forgets the link. To revoke it on the PC too, run ai-usage unpair.", "Unpair", () -> {
                    store.setPc(null);
                    changed();
                })), Ui.fill(this, 12));
        }

        AppWidgetManager widgets = getSystemService(AppWidgetManager.class);
        if (widgets != null && widgets.isRequestPinAppWidgetSupported()) {
            section("Home screen", "One provider as a widget. Tap its meters for the next provider.");
            list.addView(Ui.button(this, "Add widget", false, () ->
                widgets.requestPinAppWidget(new ComponentName(this, BarWidget.class), null, null)), Ui.fill(this, 14));
        }
        list.addView(Ui.text(this, getString(R.string.app_name) + " " + version(), Ui.SMALL, Ui.FAINT, false), Ui.fill(this, 40));
    }

    /** A provider, what connecting it shows, and the button that connects it. */
    private void provider(String id, String about, String action, Runnable run) {
        LinearLayout row = Ui.row(this);
        row.setMinimumHeight(Ui.dp(this, 64));
        TextView logo = Ui.text(this, Rec.logo(id), Ui.NAME, Ui.MUTED, false);
        logo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(logo, new LinearLayout.LayoutParams(Ui.dp(this, Ui.LOGO), -2));
        LinearLayout words = Ui.column(this);
        words.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 12));
        words.addView(Ui.text(this, Rec.name(id), Ui.NAME, Ui.FG, false), Ui.fill());
        words.addView(Ui.prose(this, about, Ui.SMALL, Ui.MUTED), Ui.fill(this, 5));
        row.addView(words, Ui.grow());
        if (action != null) {
            View button = Ui.chip(this, action, run);
            button.setContentDescription(action + ", " + Rec.name(id));
            row.addView(button, Ui.wrap(this, 12));
        }
        list.addView(row, Ui.fill());
    }

    /** Something already connected, under its provider, with the way to remove it. */
    private void saved(String kind, String text, String removal, Runnable remove) {
        LinearLayout row = Ui.row(this);
        row.setPadding(Ui.dp(this, Ui.LOGO), 0, 0, Ui.dp(this, 4));
        if (!kind.isEmpty()) row.addView(Ui.text(this, kind, Ui.BODY, Ui.MUTED, false));
        TextView what = Ui.text(this, text, Ui.BODY, Ui.FG, false);
        what.setMaxLines(1);
        what.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        row.addView(what, Ui.grow());
        if (!kind.isEmpty()) ((LinearLayout.LayoutParams) what.getLayoutParams()).setMarginStart(Ui.dp(this, 10));
        View button = Ui.chip(this, "Remove", remove);
        button.setContentDescription(removal);
        row.addView(button, Ui.wrap(this, 12));
        list.addView(row, Ui.fill());
    }

    private void savedKeys(String id) {
        List<String> keys = store.keys(id);
        for (int i = 0; i < keys.size(); i++) {
            String key = keys.get(i), tail = key.substring(Math.max(0, key.length() - 4));
            String what = SignIn.offers(id) ? "sign-in" : "key";
            saved((SignIn.offers(id) ? "Sign-in " : "Key ") + (i + 1), "…" + tail,
                "Remove " + Rec.name(id) + " " + what + " ending in " + tail,
                () -> Dialogs.confirm(this, "Remove this " + what + "?", Rec.name(id) + ", ending in " + tail + ".", "Remove", () -> {
                    List<String> now = store.keys(id);
                    now.remove(key);
                    store.setKeys(id, now);
                    changed();
                }));
        }
    }

    /** A sign-in that is waiting for the person to approve it in the browser. */
    private void waiting(SignIn.Pending p) {
        LinearLayout box = Ui.column(this);
        box.setBackground(Ui.panel(this));
        int pad = Ui.dp(this, 16);
        box.setPadding(pad, pad, pad, Ui.dp(this, 12));
        TextView title = Ui.text(this, "Approve " + Rec.name(p.id), Ui.HEAD, Ui.FG, true);
        Ui.heading(title);
        box.addView(title, Ui.fill());
        box.addView(Ui.prose(this, p.typeCode() ? "Enter this code on OpenAI's page, then come back here. If the page refuses codes, turn on "
            + "device code sign-in under Security in your ChatGPT settings."
            : "Check that OpenDesign's page shows this code, approve, then come back here.", 13, Ui.MUTED), Ui.fill(this, 8));
        TextView code = Ui.text(this, p.code, 26, Ui.FG, true);
        code.setLetterSpacing(0.08f);
        code.setTextIsSelectable(true);
        box.addView(code, Ui.fill(this, 16));
        LinearLayout buttons = Ui.row(this);
        buttons.addView(Ui.button(this, p.typeCode() ? "Copy code and open" : "Open page", true, () -> approve(p)), Ui.grow());
        buttons.addView(Ui.button(this, "Cancel", false, () -> {
            store.setPending(null);
            render();
        }), Ui.wrap(this, 8));
        box.addView(buttons, Ui.fill(this, 16));
        list.addView(box, Ui.fill(this, 8));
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
        String page = Direct.keyPage(id);
        Dialogs.input(this, Rec.name(id) + " key", hint(id), "Paste the key", "Save key",
            page.isEmpty() ? null : "Get a key", () -> open(page), text -> {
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
        Dialogs.input(this, "Pair with PC", "Paste the link that ai-usage pair printed.", "aiusage://pair?…", "Continue", null, null, text -> {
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
        Dialogs.confirm(this, "Pair with this PC?", String.join("\n", link.hosts) + "\n\nOnly continue if you just ran ai-usage pair on it.", "Pair", () -> {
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

    /** A titled part of the screen, ruled off from the one above, with a sentence on what it is for. */
    private void section(String title, String about) {
        if (list.getChildCount() > 0) {
            View rule = Ui.rule(this, 0);
            ((LinearLayout.LayoutParams) rule.getLayoutParams()).topMargin = Ui.dp(this, 24);
            list.addView(rule);
        }
        TextView t = Ui.text(this, title, Ui.HEAD, Ui.FG, true);
        Ui.heading(t);
        list.addView(t, Ui.fill(this, list.getChildCount() > 0 ? 24 : 8));
        list.addView(Ui.prose(this, about, 13, Ui.MUTED), Ui.fill(this, 8));
    }

    private String version() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return "";
        }
    }

    private void say(String text) {
        Toast.makeText(this, text, Toast.LENGTH_LONG).show();
    }
}
