package com.nullxoid.android.models;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.InputFilter;
import android.text.InputType;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import com.nullxoid.android.models.shared.ModelCatalog;
import com.nullxoid.android.models.shared.ModelProtocol;
import java.io.IOException;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** This process holds only public models and transient, user-entered publisher credentials. */
public final class DownloadActivity extends Activity {
    private static final ExecutorService FILES = Executors.newSingleThreadExecutor();
    private static final int INK = Color.rgb(30, 43, 40), MUTED = Color.rgb(65, 80, 75);
    private ModelCatalog.Artifact selected;
    private String nonce, recipient;
    private TransferStore store;
    private LinearLayout page;
    private TextView detail, status;
    private ProgressBar progress;
    private EditText token;
    private RadioGroup choices;
    private Button download, handoff, pause, remove, publisher;
    private Job job;
    private static final class Job {
        final AtomicBoolean pause = new AtomicBoolean();
        final char[] credential;
        volatile PinnedTransport source;
        Job(char[] credential) { this.credential = credential; }
    }
    private interface Work { String run(Job job) throws IOException; }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        setResult(RESULT_CANCELED);
        if (!readRequest()) {
            if (trustedCaller()) {
                new AlertDialog.Builder(this).setTitle("Model request could not be matched")
                        .setMessage("Install matching versions of Edge and NullXoid Models, or use Import model file in Edge.")
                        .setPositiveButton("Return to Edge", (d,w) -> finish())
                        .setOnCancelListener(d -> finish()).show();
            } else finish();
            return;
        }
        if (recipient == null && state != null) {
            ModelCatalog.Artifact saved = ModelCatalog.byId(state.getString("selected"));
            if (saved != null) selected = saved;
        }
        store = HandoffProvider.store(this);
        buildUi();
        refresh();
    }
    private boolean readRequest() {
        Intent input = getIntent();
        if (input == null) return false;
        try {
            String action = input.getAction();
            if (input.getData() != null || input.getClipData() != null || input.getSelector() != null) return false;
            if (action == null || Intent.ACTION_MAIN.equals(action)) {
                selected = ModelCatalog.MODELS.get(0);
                return true;
            }
            if (!ModelProtocol.ACQUIRE.equals(action)) return false;
            recipient = ModelProtocol.edgePackage(getPackageName());
            if (!trustedCaller()) return false;
            selected = ModelCatalog.byId(input.getStringExtra(ModelProtocol.ID));
            nonce = input.getStringExtra(ModelProtocol.NONCE);
            if (!ModelProtocol.matches(input, ModelProtocol.ACQUIRE, selected, nonce)) return false;
            int grantFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION;
            return (input.getFlags() & grantFlags) == 0 && input.getExtras().keySet().equals(
                    ModelProtocol.envelope(ModelProtocol.ACQUIRE, selected, nonce).getExtras().keySet());
        } catch (RuntimeException malformed) { return false; }
    }
    private boolean trustedCaller() {
        return recipient != null && recipient.equals(getCallingPackage()) && ModelProtocol.sameSigner(this, recipient);
    }
    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    private TextView label(String s, int size, int color) {
        TextView v = new TextView(this);
        v.setText(s); v.setTextSize(size); v.setTextColor(color);
        v.setPadding(0, dp(5), 0, dp(5)); page.addView(v);
        return v;
    }
    private Button button(String s, View.OnClickListener action) {
        Button b = new Button(this);
        b.setText(s); b.setAllCaps(false); b.setOnClickListener(action); page.addView(b);
        return b;
    }
    private void buildUi() {
        ScrollView scroller = new ScrollView(this);
        scroller.setFillViewport(true);
        scroller.setBackgroundColor(Color.rgb(246, 249, 247));
        scroller.setOnApplyWindowInsetsListener((v, insets) -> {
            android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(22), dp(16), dp(22), dp(22));
        page.setFocusableInTouchMode(true);
        scroller.addView(page);
        setContentView(scroller);
        label("NullXoid Models", 27, INK);
        if (recipient != null) label("Model requested by Edge", 16, MUTED);
        else {
            choices = new RadioGroup(this); choices.setOrientation(RadioGroup.VERTICAL); page.addView(choices);
            for (ModelCatalog.Artifact a : ModelCatalog.MODELS) {
                RadioButton radio = new RadioButton(this);
                radio.setId(View.generateViewId()); radio.setText(a.title); radio.setTextColor(INK);
                choices.addView(radio); radio.setChecked(a == selected);
                radio.setOnClickListener(v -> { if (job == null) { selected = a; token.getText().clear(); refresh(); } });
            }
        }
        detail = label("", 17, INK);
        publisher = button("Publisher, access and model license", v -> {
            try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://huggingface.co/" + selected.repository))); }
            catch (ActivityNotFoundException unavailable) { status.setText("A browser is required to view the publisher page."); }
        });
        label("Optional Hugging Face read token", 15, MUTED);
        token = new EditText(this);
        token.setSingleLine(); token.setHint("hf_…");
        token.setContentDescription("Optional Hugging Face read token");
        token.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        token.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        token.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        token.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS);
        token.setSaveEnabled(false); token.setFreezesText(false);
        token.setFilters(new InputFilter[]{new InputFilter.LengthFilter(203)});
        page.addView(token);
        label("Review any access terms on the publisher page. Downloads pause when you leave this screen. Enter your token again to resume gated downloads.", 14, MUTED);
        status = label("", 16, INK);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(1000); page.addView(progress);
        download = button("Download model", v -> startDownload());
        pause = button("Pause download", v -> pauseJob());
        handoff = button("Return verified model to Edge", v -> returnModel());
        remove = button("Delete downloader copy", v -> confirmRemove());
    }
    private static String size(long bytes) {
        return String.format(Locale.getDefault(), "%.1f MiB", bytes / (1024.0 * 1024));
    }
    private boolean cached() {
        return store.completed(HandoffProvider.spec(selected)).isFile();
    }
    private void controls() {
        boolean busy = job != null, complete = cached();
        if (choices != null) {
            for (int i = 0; i < choices.getChildCount(); i++) choices.getChildAt(i).setEnabled(!busy);
        }
        publisher.setEnabled(!busy); token.setEnabled(!busy);
        pause.setVisibility(busy ? View.VISIBLE : View.GONE);
        download.setVisibility(!busy && (!complete || recipient == null) ? View.VISIBLE : View.GONE);
        long partial = store.partialBytes(HandoffProvider.spec(selected));
        download.setText(complete ? "Verify downloaded copy" : partial > 0 ? "Resume download" : "Download model");
        remove.setVisibility(!busy && (complete || partial > 0) ? View.VISIBLE : View.GONE);
        remove.setText(complete ? "Delete downloader copy" : "Discard partial download");
        handoff.setVisibility(!busy && recipient != null && complete ? View.VISIBLE : View.GONE);
    }
    private void refresh() {
        detail.setText(selected.title + "\n" + size(selected.bytes) + " download  ·  " + selected.license
                + " license\n" + size(2 * selected.bytes + TransferStore.FREE_RESERVE)
                + " free for both apps’ copies and staging\nhuggingface.co/" + selected.repository);
        long partial = store.partialBytes(HandoffProvider.spec(selected));
        status.setText(cached() ? "Downloaded copy available." : partial > 0 ? size(partial) + " saved on this device." : "Ready to download.");
        progress.setProgress(cached() ? 1000 : (int) (1000 * partial / selected.bytes));
        controls();
    }
    private TransferStore.Progress meter(Job current, ModelCatalog.Artifact a) {
        return new TransferStore.Progress() {
            long last;
            boolean lastPhase;
            @Override public void update(long bytes, boolean verifying) {
                long now = SystemClock.elapsedRealtime();
                if (now - last < 220 && lastPhase == verifying && bytes != a.bytes && bytes != 0) return;
                last = now; lastPhase = verifying;
                runOnUiThread(() -> {
                    if (job != current || current.pause.get() || isDestroyed()) return;
                    progress.setProgress((int) (1000 * bytes / a.bytes));
                    status.setText((verifying ? "Verifying " : "Downloading ") + size(bytes) + " of " + size(a.bytes));
                });
            }
        };
    }
    private void runTask(String initial, Work work) {
        runTask(initial, new char[0], work);
    }
    private void runTask(String initial, char[] credential, Work work) {
        if (job != null) return;
        Job current = new Job(credential);
        job = current; controls(); status.setText(initial);
        FILES.execute(() -> {
            String message;
            try { message = work.run(current); }
            catch (TransferStore.Problem safe) { message = safe.getMessage(); }
            catch (IOException | RuntimeException failure) {
                message = "The operation was interrupted. Check connectivity and storage, then retry.";
            }
            String finalMessage = message;
            runOnUiThread(() -> {
                if (isDestroyed() || job != current) return;
                job = null;
                if (isFinishing()) return;
                refresh();
                status.setText(current.pause.get() ? "Paused. Resume here when ready." : finalMessage);
            });
        });
    }
    private void startDownload() {
        if (job != null) return;
        char[] secret = new char[token.length()];
        token.getText().getChars(0, secret.length, secret, 0);
        token.getText().clear();
        if (!PinnedTransport.validToken(secret)) {
            Arrays.fill(secret, '\0'); status.setText("Enter a valid Hugging Face read token or leave it blank."); return;
        }
        ModelCatalog.Artifact a = selected;
        runTask("Checking model and space…", secret, current -> {
            try (PinnedTransport source = new PinnedTransport(a, secret, current.pause)) {
                current.source = source;
                store.obtain(HandoffProvider.spec(a), source, current.pause, meter(current, a));
                return "The model size and SHA-256 match the catalog.";
            } finally {
                current.source = null;
                synchronized (secret) { Arrays.fill(secret, '\0'); }
            }
        });
    }
    private void returnModel() {
        if (job != null || !trustedCaller()) return;
        ModelCatalog.Artifact a = selected;
        runTask("Checking the file for Edge…", current -> {
            if (!store.verifyCache(HandoffProvider.spec(a), current.pause, meter(current, a))) {
                HandoffProvider.revokeOffers(this, a);
                store.delete(HandoffProvider.spec(a));
                throw new TransferStore.Problem("The cached model failed verification and was removed. Download it again.");
            }
            if (current.pause.get()) throw new TransferStore.Paused();
            Uri uri = HandoffProvider.issue(this, a, nonce, recipient);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || current.pause.get() || job != current || !trustedCaller()) return;
                Intent result = ModelProtocol.envelope(ModelProtocol.HANDOFF, a, nonce);
                result.setData(uri);
                result.setClipData(ClipData.newRawUri("Model", uri));
                result.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                setResult(RESULT_OK, result); finish();
            });
            return "The model is ready for Edge.";
        });
    }
    private void confirmRemove() {
        ModelCatalog.Artifact a = selected;
        new AlertDialog.Builder(this).setTitle(cached() ? "Delete this downloader copy?" : "Discard this partial download?")
                .setMessage("Any model already installed in Edge is stored separately.")
                .setNegativeButton("Keep", null).setPositiveButton("Delete", (d, w) ->
                runTask("Removing local copy…", current -> {
                    HandoffProvider.revokeOffers(this, a);
                    store.delete(HandoffProvider.spec(a)); return "Downloader copy removed.";
                })).show();
    }
    private void pauseJob() {
        Job current = job;
        if (current == null || !current.pause.compareAndSet(false, true)) return;
        synchronized (current.credential) { Arrays.fill(current.credential, '\0'); }
        status.setText("Pausing…");
        PinnedTransport source = current.source;
        if (source != null) new Thread(source::interrupt, "model-transfer-pause").start();
    }
    @Override protected void onStop() {
        if (token != null) token.getText().clear();
        pauseJob(); super.onStop();
    }
    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (selected != null) out.putString("selected", selected.id);
    }
}
