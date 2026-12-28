package ir.farsivoice;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.inputmethodservice.InputMethodService;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Voice typing keyboard: a microphone key plus the few keys needed around dictated text. */
public class VoiceIme extends InputMethodService {
    private static final int RATE = 16000;

    private final Handler ui = new Handler(Looper.getMainLooper());
    /** Every native call runs here. */
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private long models; // worker thread only

    private TextView status;
    private Button mic;
    private volatile Run current;

    /** One dictation. stop = finish and keep the text; cancelled = drop late results. */
    private static final class Run {
        volatile boolean stop;
        volatile boolean cancelled;
    }

    @Override
    public View onCreateInputView() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);
        int pad = dp(6);
        root.setPadding(pad, pad, pad, pad);

        status = new TextView(this);
        status.setGravity(Gravity.CENTER);
        status.setTextSize(15);
        root.addView(status, new LinearLayout.LayoutParams(-1, dp(32)));

        mic = new Button(this);
        mic.setTextSize(34);
        mic.setOnClickListener(v -> {
            if (current == null) startDictation();
            else stopDictation();
        });
        root.addView(mic, new LinearLayout.LayoutParams(-1, dp(110)));

        LinearLayout marks = row(root);
        for (String s : new String[]{"،", ".", "؟", "!", ":"}) key(marks, s, 1, v -> type(s));
        key(marks, "نیم‌فاصله", 2, v -> type("\u200c"));

        LinearLayout bottom = row(root);
        key(bottom, "⌨", 1, v -> switchKeyboard());
        key(bottom, "فاصله", 3, v -> type(" "));
        repeating(key(bottom, "⌫", 1, null));
        key(bottom, "⏎", 1, v -> enter());

        idle("برای صحبت، میکروفون را بزنید");
        return root;
    }

    private LinearLayout row(LinearLayout root) {
        LinearLayout r = new LinearLayout(this);
        r.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        root.addView(r, new LinearLayout.LayoutParams(-1, dp(54)));
        return r;
    }

    private Button key(LinearLayout row, String text, float weight, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(0, 0, 0, 0);
        if (l != null) b.setOnClickListener(l);
        row.addView(b, new LinearLayout.LayoutParams(0, -1, weight));
        return b;
    }

    @SuppressLint("ClickableViewAccessibility")
    private void repeating(Button b) {
        Runnable[] again = new Runnable[1];
        again[0] = () -> {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL);
            ui.postDelayed(again[0], 60);
        };
        b.setOnTouchListener((v, e) -> {
            if (e.getAction() == MotionEvent.ACTION_DOWN) {
                commitNow();
                sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL);
                ui.postDelayed(again[0], 400);
            } else if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL) {
                ui.removeCallbacks(again[0]);
            }
            return false;
        });
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private void idle(String message) {
        if (mic == null) return;
        mic.setText("🎤");
        status.setText(message);
    }

    /** Keep whatever is shown as final text and ignore the rest of the running dictation. */
    private void commitNow() {
        Run run = current;
        if (run == null) return;
        run.cancelled = true;
        run.stop = true;
        current = null;
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) ic.finishComposingText();
        idle("متوقف شد");
    }

    private void type(String s) {
        commitNow();
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) ic.commitText(s, 1);
    }

    private void enter() {
        commitNow();
        if (!sendDefaultEditorAction(true)) sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER);
    }

    private void switchKeyboard() {
        commitNow();
        boolean switched = Build.VERSION.SDK_INT >= 28 && switchToPreviousInputMethod();
        if (!switched) getSystemService(InputMethodManager.class).showInputMethodPicker();
    }

    private void startDictation() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            startActivity(new Intent(this, SetupActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return;
        }
        Run run = new Run();
        current = run;
        mic.setText("⏹");
        status.setText("در حال آماده‌سازی…");
        worker.execute(() -> dictate(run));
    }

    private void stopDictation() {
        Run run = current;
        if (run == null) return;
        run.stop = true;
        status.setText("در حال پایان…");
    }

    @SuppressLint("MissingPermission")
    private void dictate(Run run) {
        AudioRecord record = null;
        long session = 0;
        try {
            if (run.stop) { done(run, "متوقف شد"); return; }
            loadModels();
            session = Asr.start(models);
            if (session == 0) throw new IOException("session");

            int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            // Large buffer so no audio is lost while the recognizer is busy.
            record = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, Math.max(min, RATE * 2 * 10));
            record.startRecording();
            if (record.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) throw new IOException("mic");
            ui.post(() -> { if (current == run) status.setText("گوش می‌دهم…"); });

            Transcript transcript = new Transcript();
            short[] in = new short[RATE / 10];
            float[] pcm = new float[in.length];
            while (!run.stop) {
                int n = record.read(in, 0, in.length);
                if (n < 0) throw new IOException("mic");
                for (int i = 0; i < n; i++) pcm[i] = in[i] / 32768f;
                show(run, transcript, Asr.push(session, pcm, n), false);
            }
            record.stop();
            if (!run.cancelled) show(run, transcript, Asr.finish(session), true);
            done(run, "برای صحبت، میکروفون را بزنید");
        } catch (Exception e) {
            done(run, "خطا: " + e.getMessage());
        } finally {
            if (record != null) record.release();
            if (session != 0) Asr.freeSession(session);
        }
    }

    private void show(Run run, Transcript t, byte[] events, boolean last) throws Exception {
        if (events == null) return;
        t.apply(new String(events, StandardCharsets.UTF_8));
        String text = t.text();
        ui.post(() -> {
            InputConnection ic = getCurrentInputConnection();
            if (run.cancelled || ic == null) return;
            if (!text.isEmpty()) ic.setComposingText(text, 1);
            if (last) ic.finishComposingText();
        });
    }

    private void done(Run run, String message) {
        ui.post(() -> {
            if (current != run) return;
            current = null;
            InputConnection ic = getCurrentInputConnection();
            if (ic != null) ic.finishComposingText();
            idle(message);
        });
    }

    private void loadModels() throws IOException {
        if (models != 0) return;
        String asr = unpack("fa.tzf"), vad = unpack("silero_vad.onnx"), par = unpack("tinypar.tpar");
        int threads = Math.max(1, Math.min(2, Runtime.getRuntime().availableProcessors() / 2));
        models = Asr.load(asr, vad, par, threads);
        if (models == 0) throw new IOException("model");
    }

    /** Copies a model out of the APK once per app version. */
    private String unpack(String name) throws IOException {
        File dir = new File(getNoBackupFilesDir(), "models-1");
        File out = new File(dir, name);
        if (out.isFile()) return out.getPath();
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("storage");
        File tmp = new File(dir, name + ".tmp");
        try (InputStream in = getAssets().open(name); OutputStream os = new FileOutputStream(tmp)) {
            byte[] buf = new byte[1 << 16];
            for (int n; (n = in.read(buf)) > 0; ) os.write(buf, 0, n);
        }
        if (!tmp.renameTo(out)) throw new IOException("storage");
        return out.getPath();
    }

    @Override
    public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        if (current == null) idle("برای صحبت، میکروفون را بزنید");
    }

    @Override
    public void onUpdateSelection(int oldStart, int oldEnd, int newStart, int newEnd, int composingStart, int composingEnd) {
        super.onUpdateSelection(oldStart, oldEnd, newStart, newEnd, composingStart, composingEnd);
        // The user tapped elsewhere in the text: stop so the dictation is not written twice.
        if (current != null && composingEnd >= 0 && (newStart != composingEnd || newEnd != composingEnd)) commitNow();
    }

    @Override
    public void onFinishInputView(boolean finishingInput) {
        commitNow();
        super.onFinishInputView(finishingInput);
    }

    @Override
    public void onDestroy() {
        commitNow();
        worker.execute(() -> {
            if (models != 0) Asr.free(models);
            models = 0;
        });
        worker.shutdown();
        super.onDestroy();
    }
}
