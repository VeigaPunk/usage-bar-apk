package io.github.veigapunk.usagebar;

import android.app.Activity;
import android.app.AlertDialog;
import android.appwidget.AppWidgetManager;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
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

import java.util.List;

/** Where readings come from: the paired PC, and provider keys kept on this phone. */
public final class SourcesActivity extends Activity {
    private static final int PHOTO = 1;
    private Store store;
    private LinearLayout list;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        // Keys and pairing links pass through here; keep them out of screenshots and recents.
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        store = new Store(this);
        LinearLayout root = Ui.column(this);
        Ui.insets(this, root);
        ScrollView scroll = new ScrollView(this);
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
        heading("Your PC", 0);
        PcLink pc = store.pc();
        if (pc == null) {
            note("Shows everything the bar shows, including Codex, Google and Anthropic. On the PC, run:");
            TextView command = Ui.text(this, "ai-usage pair", 15, Ui.FG, true);
            command.setTextIsSelectable(true);
            command.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 14));
            list.addView(command, Ui.fill());
            LinearLayout buttons = Ui.row(this);
            buttons.addView(Ui.button(this, "Scan code", true, this::scan), Ui.grow());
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

        heading("Keys on this phone", 36);
        note("Asked directly, so they work while the PC is off. Keys are encrypted on this phone and sent only to their own provider.");
        for (String id : Direct.IDS) provider(id);

        heading("Only through your PC", 36);
        note("Codex, Google and Anthropic need the sign-in omp keeps on the PC. A second copy here would sign the PC out when it renews.");

        AppWidgetManager widgets = getSystemService(AppWidgetManager.class);
        if (widgets == null || !widgets.isRequestPinAppWidgetSupported()) return;
        heading("Home screen", 36);
        note("The bar as a widget. Tap its meters for the next provider.");
        LinearLayout.LayoutParams p = Ui.fill();
        p.topMargin = Ui.dp(this, 12);
        list.addView(Ui.button(this, "Add widget", false, () ->
            widgets.requestPinAppWidget(new ComponentName(this, BarWidget.class), null, null)), p);
    }

    private void provider(String id) {
        List<String> keys = store.keys(id);
        LinearLayout row = Ui.row(this);
        row.setPadding(0, Ui.dp(this, 12), 0, 0);
        LinearLayout words = Ui.column(this);
        words.addView(Ui.text(this, Rec.name(id), 15, Ui.FG, false), Ui.fill());
        words.addView(Ui.text(this, hint(id), 12, Ui.MUTED, false), Ui.fill());
        row.addView(words, Ui.grow());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
        p.setMarginStart(Ui.dp(this, 12));
        // One Vercel key already speaks for the whole team.
        if (!id.equals("vercel") || keys.isEmpty()) {
            View add = Ui.button(this, "Add", false, () -> addKey(id));
            add.setContentDescription("Add " + Rec.name(id) + " key");
            row.addView(add, p);
        }
        list.addView(row, Ui.fill());
        for (int i = 0; i < keys.size(); i++) {
            int at = i;
            String tail = "…" + keys.get(i).substring(Math.max(0, keys.get(i).length() - 4));
            LinearLayout saved = Ui.row(this);
            saved.setPadding(0, Ui.dp(this, 8), 0, 0);
            saved.addView(Ui.text(this, (i + 1) + "  " + tail, 14, Ui.FG, false), Ui.grow());
            View remove = Ui.button(this, "Remove", false, () -> ask("Remove this key?",
                Rec.name(id) + " key ending in " + tail.substring(1) + ".", "Remove", () -> {
                    List<String> now = store.keys(id);
                    if (at < now.size()) now.remove(at);
                    store.setKeys(id, now);
                    changed();
                }));
            remove.setContentDescription("Remove " + Rec.name(id) + " key ending in " + tail.substring(1));
            saved.addView(remove);
            list.addView(saved, Ui.fill());
        }
    }

    private static String hint(String id) {
        switch (id) {
            case "opencode-go": return "Go subscription key";
            case "minimax": return "Token Plan key (api.minimax.io)";
            case "omp-pass": return "omp pass API key";
            case "mistral": return "API key that may read billing";
            case "amr": return "controlKey from ~/.config/ai-usage/amr/1/config.json";
            default: return "AI Gateway key: Token Pass, credit, models";
        }
    }

    private void addKey(String id) {
        input(Rec.name(id) + " key", "Paste the key", "Save key", text -> {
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
        input("Pair with PC", "aiusage://pair?…", "Continue", text -> {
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
        shoot.setClipData(android.content.ClipData.newRawUri("", photo));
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

    private void input(String title, String placeholder, String yes, Check check) {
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
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(title).setView(frame)
            .setPositiveButton(yes, null).setNegativeButton("Cancel", null).create();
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
