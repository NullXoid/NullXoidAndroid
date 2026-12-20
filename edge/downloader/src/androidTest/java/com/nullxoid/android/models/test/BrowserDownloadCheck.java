package com.nullxoid.android.models.test;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.io.OutputStream;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicReference;

/** Exercise the shipped controls. Intercept the browser intent so CI needs no publisher account. */
final class BrowserDownloadCheck {
    private static final String REPO = "litert-community/Gemma3-1B-IT";
    private final Instrumentation test;
    private Activity activity;

    BrowserDownloadCheck(Instrumentation test) { this.test = test; }

    String run() {
        Context app = test.getTargetContext();
        ContentResolver resolver = app.getContentResolver();
        Uri fixture = null;
        String stage = "START";
        try {
            activity = test.startActivitySync(new Intent(Intent.ACTION_MAIN)
                    .setClassName(app, "com.nullxoid.android.models.DownloadActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            stage = "CONTROLS";
            require(visible("Gemma 4 E2B · Mobile · Recommended for chat"));
            tap("Gemma 3 1B · INT4");
            require(visible("Download in browser") && visible("Choose downloaded file") && !visible("Create read token"));
            stage = "PUBLISHER";
            Intent browser = intercept("Download in browser", new Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null));
            require(Intent.ACTION_VIEW.equals(browser.getAction()) && browser.hasCategory(Intent.CATEGORY_BROWSABLE));
            require(("https://huggingface.co/" + REPO + "/resolve/6d54daa71cfbffba6b2843c08eeb1a27e7430bf0/"
                    + "gemma3-1b-it-int4.litertlm?download=true").equals(browser.getDataString()));
            stage = "ADVANCED";
            tap("Advanced download options");
            Intent token = intercept("Create read token", new Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null));
            Uri form = token.getData();
            require(Intent.ACTION_VIEW.equals(token.getAction()) && "https".equals(form.getScheme())
                    && "huggingface.co".equals(form.getHost()) && "/settings/tokens/new".equals(form.getPath())
                    && ("model:" + REPO).equals(form.getQueryParameter("repos"))
                    && "repo.content.read".equals(form.getQueryParameter("repoPermissions")));
            tap("Hide advanced options");
            stage = "PICKER";
            ContentValues values = new ContentValues();
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, "nullxoid-synthetic-browser-test.litertlm");
            values.put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream");
            fixture = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            require(fixture != null);
            try (OutputStream out = resolver.openOutputStream(fixture)) { out.write(1); }
            Intent picker = intercept("Choose downloaded file", new Instrumentation.ActivityResult(Activity.RESULT_OK, new Intent().setData(fixture)));
            require(Intent.ACTION_OPEN_DOCUMENT.equals(picker.getAction()) && picker.hasCategory(Intent.CATEGORY_OPENABLE)
                    && "*/*".equals(picker.getType()));
            stage = "REJECTION";
            String rejection = "This file is incomplete. Wait for the browser download to finish and choose it again.";
            long until = SystemClock.elapsedRealtime() + 12000;
            while (!visible(rejection) && SystemClock.elapsedRealtime() < until) SystemClock.sleep(100);
            require(visible(rejection) && visible("Choose downloaded file") && !visible("Return verified model to Edge"));
            return "PASS";
        } catch (Exception | AssertionError failure) {
            return "FAILED " + stage;
        } finally {
            if (fixture != null) resolver.delete(fixture, null, null);
            if (activity != null) test.runOnMainSync(activity::finish);
        }
    }

    private Intent intercept(String button, Instrumentation.ActivityResult result) throws Exception {
        AtomicReference<Intent> captured = new AtomicReference<>();
        Instrumentation.ActivityMonitor monitor = new Instrumentation.ActivityMonitor() {
            @Override public Instrumentation.ActivityResult onStartActivity(Intent intent) {
                captured.set(new Intent(intent));
                return result;
            }
        };
        test.addMonitor(monitor);
        try { tap(button); } finally { test.removeMonitor(monitor); }
        require(captured.get() != null);
        return captured.get();
    }

    private <T> T onMain(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        test.runOnMainSync(task);
        return task.get();
    }
    private static void require(boolean value) { if (!value) throw new AssertionError(); }
    private void tap(String label) throws Exception {
        require(onMain(() -> {
            View control = find(activity.getWindow().getDecorView(), label);
            return control != null && control.isEnabled() && control.performClick();
        }));
    }
    private boolean visible(String label) throws Exception {
        return onMain(() -> find(activity.getWindow().getDecorView(), label) != null);
    }
    private static View find(View root, String label) {
        if (root.getVisibility() != View.VISIBLE) return null;
        if (root instanceof TextView && label.contentEquals(((TextView) root).getText())) return root;
        if (root instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = find(group.getChildAt(i), label);
                if (found != null) return found;
            }
        }
        return null;
    }
}
