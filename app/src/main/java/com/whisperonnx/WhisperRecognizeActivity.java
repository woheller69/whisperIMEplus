package com.whisperonnx;

import static com.whisperonnx.voice_translation.neural_networks.voice.Recognizer.ACTION_TRANSCRIBE;

import android.annotation.SuppressLint;
import android.app.PendingIntent;
import android.app.SearchManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.os.CountDownTimer;
import android.speech.RecognizerIntent;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageButton;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.preference.PreferenceManager;

import com.github.houbb.opencc4j.util.ZhConverterUtil;
import com.whisperonnx.asr.Recorder;
import com.whisperonnx.asr.Whisper;
import com.whisperonnx.asr.WhisperResult;
import com.whisperonnx.utils.HapticFeedback;

import java.util.ArrayList;

public class WhisperRecognizeActivity extends AppCompatActivity {
    private static final String TAG = "WhisperRecognizeActivity";
    private ImageButton btnRecord;
    private ImageButton btnCancel;
    private ImageButton btnStop;
    private ImageButton btnModeAuto;
    private TextView tvLang;
    private TextView tvStatus;
    private ProgressBar processingBar = null;
    private ProgressBar micLevelBar = null;
    private Recorder mRecorder = null;
    private Whisper mWhisper = null;
    private SharedPreferences sp = null;
    private Context mContext;
    private CountDownTimer countDownTimer;
    private boolean modeAuto = false;
    private boolean speechDetected = false;

    @SuppressLint("ClickableViewAccessibility")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mContext = this;
        sp = PreferenceManager.getDefaultSharedPreferences(this);

        String targetLang = getIntent().getStringExtra(RecognizerIntent.EXTRA_LANGUAGE);
        Log.d("WhisperRecognizeActivity", "Incoming Intent Action: " + getIntent().getAction());
        Log.d("WhisperRecognizeActivity", "Incoming Intent Flags: " + getIntent().getFlags());
        Log.d("WhisperRecognizeActivity", "getCallingActivity: " + getCallingActivity());
        Log.d("WhisperRecognizeActivity", "getCallingPackage: " + getCallingPackage());
        if (getIntent().getExtras() != null) {
            for (String key : getIntent().getExtras().keySet()) {
                Log.d("WhisperRecognizeActivity", "Extra: " + key + " = " + getIntent().getExtras().get(key));
            }
        }
        String langCode = sp.getString("language", "auto");
        Log.d("WhisperRecognition","default langCode " + langCode);

        if (targetLang != null) {
            Log.d("WhisperRecognition","StartListening in " + targetLang);
            langCode = targetLang.split("[-_]")[0].toLowerCase();  //support both de_DE and de-DE
        } else {
            Log.d("WhisperRecognition","StartListening, no language specified");
        }

        initModel(langCode);

        setContentView(R.layout.activity_recognize);

        // Set the window layout parameters
        WindowManager.LayoutParams params = getWindow().getAttributes();
        params.width = WindowManager.LayoutParams.MATCH_PARENT;
        params.height =  WindowManager.LayoutParams.WRAP_CONTENT;
        params.gravity = Gravity.BOTTOM; // Position at the bottom of the screen

        btnCancel = findViewById(R.id.btnCancel);
        btnStop = findViewById(R.id.btnStop);
        btnRecord = findViewById(R.id.btnRecord);
        btnModeAuto = findViewById(R.id.btnModeAuto);
        processingBar = findViewById(R.id.processing_bar);
        micLevelBar = findViewById(R.id.mic_level_bar);
        tvStatus = findViewById(R.id.tv_status);
        tvLang = findViewById(R.id.tvLang);
        tvLang.setText(langCode);

        modeAuto = sp.getBoolean("imeModeAuto", false);
        btnModeAuto.setImageResource(modeAuto ? R.drawable.ic_auto_on_36dp : R.drawable.ic_auto_off_36dp);

        // Audio recording functionality
        mRecorder = new Recorder(this);
        mRecorder.setListener(new Recorder.RecorderListener() {
            @Override
            public void onUpdateReceived(String message) {
                if (message.equals(Recorder.MSG_RECORDING)) {
                    speechDetected = true;
                    runOnUiThread(() -> {
                        btnRecord.setBackgroundResource(R.drawable.rounded_button_background_pressed);
                        if (micLevelBar != null) micLevelBar.setVisibility(View.VISIBLE);
                    });
                } else if (message.equals(Recorder.MSG_RECORDING_DONE)) {
                    speechDetected = false;
                    HapticFeedback.vibrate(mContext);
                    runOnUiThread(() -> {
                        btnRecord.setBackgroundResource(R.drawable.rounded_button_background);
                        if (micLevelBar != null) {
                            micLevelBar.setProgress(0);
                            micLevelBar.setVisibility(View.GONE);
                        }
                    });
                    startTranscription();
                } else if (message.equals(Recorder.MSG_RECORDING_ERROR)) {
                    speechDetected = false;
                    HapticFeedback.vibrate(mContext);
                    if (countDownTimer != null) { countDownTimer.cancel(); }
                    runOnUiThread(() -> {
                        btnRecord.setBackgroundResource(R.drawable.rounded_button_background);
                        if (micLevelBar != null) {
                            micLevelBar.setProgress(0);
                            micLevelBar.setVisibility(View.GONE);
                        }
                        tvStatus.setTextColor(0xFFF44336);
                        tvStatus.setText(getString(R.string.error_no_input));
                        tvStatus.setVisibility(View.VISIBLE);
                        processingBar.setIndeterminate(false);
                        processingBar.setProgress(0);
                        Toast.makeText(mContext,R.string.error_no_input,Toast.LENGTH_SHORT).show();
                    });
                }
            }

            @Override
            public void onAmplitude(float level) {
                runOnUiThread(() -> {
                    if (micLevelBar != null && micLevelBar.getVisibility() == View.VISIBLE) {
                        micLevelBar.setProgress(Math.max(0, Math.min(100, (int) (level * 100))));
                    }
                });
            }
        });

        if (modeAuto) {
            btnRecord.setVisibility(View.VISIBLE);
            btnStop.setVisibility(View.VISIBLE);
            HapticFeedback.vibrate(this);
            startRecording();
            startRecordingUi(true);
        }

        btnModeAuto.setOnClickListener(v -> {
            modeAuto = !modeAuto;
            SharedPreferences.Editor editor = sp.edit();
            editor.putBoolean("imeModeAuto", modeAuto);
            editor.apply();
            btnRecord.setVisibility(View.VISIBLE);
            btnStop.setVisibility(modeAuto ? View.VISIBLE : View.GONE);
            btnModeAuto.setImageResource(modeAuto ? R.drawable.ic_auto_on_36dp : R.drawable.ic_auto_off_36dp);
            if (mWhisper != null) stopTranscription();
            setResult(RESULT_CANCELED, null);
            finish();
        });

        btnRecord.setOnTouchListener((v, event) -> {
            if (modeAuto) {
                if (event.getAction() == MotionEvent.ACTION_DOWN) {
                    if (mRecorder != null && mRecorder.isInProgress()) {
                        HapticFeedback.vibrate(this);
                        mRecorder.requestStopVad();
                    } else if (checkRecordPermission()) {
                        if (mWhisper != null && !mWhisper.isInProgress()) {
                            HapticFeedback.vibrate(this);
                            startRecording();
                            startRecordingUi(true);
                        } else {
                            runOnUiThread(() -> Toast.makeText(this, getString(R.string.please_wait),Toast.LENGTH_SHORT).show());
                        }
                    }
                }
                return true;
            }
            if (event.getAction() == MotionEvent.ACTION_DOWN) {
                // Pressed
                if (checkRecordPermission()) {
                    if (mWhisper != null && !mWhisper.isInProgress()) {
                        HapticFeedback.vibrate(this);
                        startRecording();
                        startRecordingUi(false);
                    } else {
                        runOnUiThread(() -> Toast.makeText(this, getString(R.string.please_wait),Toast.LENGTH_SHORT).show());
                    }
                }
            } else if (event.getAction() == MotionEvent.ACTION_UP || event.getAction() == MotionEvent.ACTION_CANCEL) {
                // Released
                runOnUiThread(() -> btnRecord.setBackgroundResource(R.drawable.rounded_button_background));
                if (mRecorder != null && mRecorder.isInProgress()) {
                    mRecorder.stop();
                }
            }
            return true;
        });

        btnCancel.setOnClickListener(v -> {
            if (mWhisper != null) stopTranscription();
            setResult(RESULT_CANCELED, null);
            finish();
        });

        btnStop.setOnClickListener(v -> {
            if (mRecorder != null) mRecorder.requestStopVad();
        });

    }
    private void startRecording() {
        speechDetected = false;
        if (modeAuto) mRecorder.initVad();
        mRecorder.start();
    }

    private void startRecordingUi(boolean auto) {
        if (countDownTimer != null) {
            countDownTimer.cancel();
        }
        runOnUiThread(() -> {
            btnRecord.setBackgroundResource(R.drawable.rounded_button_background_pressed);
            if (micLevelBar != null) {
                micLevelBar.setProgress(0);
                micLevelBar.setVisibility(View.VISIBLE);
            }
            processingBar.setIndeterminate(false);
            processingBar.setMax(300);
            processingBar.setProgress(300);
            tvStatus.setVisibility(View.VISIBLE);
            updateCountdownUi(30000L, speechDetected, auto);
        });
        countDownTimer = new CountDownTimer(30000, 100) {
            @Override
            public void onTick(long millisLeft) {
                runOnUiThread(() -> updateCountdownUi(millisLeft, speechDetected, auto));
            }

            @Override
            public void onFinish() {}
        };
        countDownTimer.start();
    }

    private void updateCountdownUi(long millisLeft, boolean detected, boolean auto) {
        int progress = (int) Math.max(0, Math.min(300, millisLeft / 100));
        int secondsLeft = Math.max(1, (int) Math.ceil(millisLeft / 1000.0));
        int color;
        if (secondsLeft > 10) {
            color = 0xFF4CAF50;
        } else if (secondsLeft > 5) {
            color = 0xFFFFA000;
        } else {
            color = 0xFFF44336;
        }
        processingBar.setProgress(progress);
        processingBar.setProgressTintList(ColorStateList.valueOf(color));
        tvStatus.setTextColor(color);
        if (auto) {
            tvStatus.setText(getString(detected ? R.string.listening_tap_to_stop : R.string.listening_waiting, secondsLeft));
        } else {
            tvStatus.setText(getString(R.string.listening_active, secondsLeft));
        }
        tvStatus.setVisibility(View.VISIBLE);
    }

    // Model initialization
    private void initModel(String langCode) {

        mWhisper = new Whisper(this);
        mWhisper.loadModel();
        mWhisper.setLanguage(langCode);
        Log.d(TAG, "Language code " + langCode);
        mWhisper.setListener(new Whisper.WhisperListener() {
            @Override
            public void onUpdateReceived(String message) { }

            @Override
            public void onResultReceived(WhisperResult whisperResult) {
                runOnUiThread(() -> processingBar.setIndeterminate(false));

                String result = whisperResult.getResult();
                if (whisperResult.getLanguage().equals("zh")){
                    boolean simpleChinese = sp.getBoolean("simpleChinese",false);
                    result = simpleChinese ? ZhConverterUtil.toSimple(result) : ZhConverterUtil.toTraditional(result);
                }
                if (result.trim().length() > 0){
                    sendResult(result.trim());
                }
            }
        });
    }

    private void sendResult(String result) {
        Intent sendResultIntent = new Intent();
        ArrayList<String> results = new ArrayList<>();
        results.add(result);
        sendResultIntent.putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS, results);
        sendResultIntent.putExtra(RecognizerIntent.EXTRA_CONFIDENCE_SCORES, new float[]{1.0f});
        setResult(RESULT_OK, sendResultIntent);

        PendingIntent pendingIntent = null;
        try {
            pendingIntent = getIntent().getParcelableExtra(RecognizerIntent.EXTRA_RESULTS_PENDINGINTENT);
        } catch (Exception e) {
            Log.e(TAG, "Failed to get EXTRA_RESULTS_PENDINGINTENT", e);
        }

        if (pendingIntent != null) {
            Intent pendingResultIntent = new Intent();
            pendingResultIntent.putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS, results);
            pendingResultIntent.putExtra(RecognizerIntent.EXTRA_CONFIDENCE_SCORES, new float[]{1.0f});
            pendingResultIntent.putExtra(SearchManager.QUERY, result);

            if (getIntent().hasExtra(RecognizerIntent.EXTRA_RESULTS_PENDINGINTENT_BUNDLE)) {
                Bundle pendingIntentBundle = null;
                try {
                    pendingIntentBundle = getIntent().getParcelableExtra(RecognizerIntent.EXTRA_RESULTS_PENDINGINTENT_BUNDLE);
                } catch (Exception e) {
                    Log.e(TAG, "Failed to get EXTRA_RESULTS_PENDINGINTENT_BUNDLE", e);
                }
                if (pendingIntentBundle == null) {
                    pendingIntentBundle = new Bundle();
                }
                pendingIntentBundle.putStringArrayList(RecognizerIntent.EXTRA_RESULTS, results);
                pendingIntentBundle.putFloatArray(RecognizerIntent.EXTRA_CONFIDENCE_SCORES, new float[]{1.0f});
                pendingIntentBundle.putString(SearchManager.QUERY, result);

                pendingResultIntent.putExtra(RecognizerIntent.EXTRA_RESULTS_PENDINGINTENT_BUNDLE, pendingIntentBundle);
            }

            try {
                pendingIntent.send(this, RESULT_OK, pendingResultIntent);
            } catch (PendingIntent.CanceledException e) {
                Log.e(TAG, "PendingIntent cancelled", e);
            }
        } else if (getCallingActivity() == null) {
            String action = getIntent().getAction();
            if (RecognizerIntent.ACTION_WEB_SEARCH.equals(action)) {
                Intent webSearchIntent = new Intent(Intent.ACTION_WEB_SEARCH);
                webSearchIntent.putExtra(SearchManager.QUERY, result);
                webSearchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    startActivity(webSearchIntent);
                } catch (Exception e) {
                    Log.e(TAG, "Failed to start web search intent", e);
                }
            } else {
                android.content.ClipboardManager clipboard = (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (clipboard != null) {
                    android.content.ClipData clip = android.content.ClipData.newPlainText("Whisper result", result);
                    clipboard.setPrimaryClip(clip);
                    Toast.makeText(this, R.string.copy_to_clipboard, Toast.LENGTH_SHORT).show();
                }
            }
        }
        finish();
    }

    private void startTranscription() {
        if (countDownTimer != null) { countDownTimer.cancel(); }
        runOnUiThread(() -> {
            if (micLevelBar != null) {
                micLevelBar.setProgress(0);
                micLevelBar.setVisibility(View.GONE);
            }
            btnRecord.setBackgroundResource(R.drawable.rounded_button_background);
            tvStatus.setTextColor(0xFFFFFFFF);
            tvStatus.setText(getString(R.string.transcribing));
            tvStatus.setVisibility(View.VISIBLE);
            processingBar.setProgress(0);
            processingBar.setProgressTintList(ColorStateList.valueOf(ContextCompat.getColor(this, R.color.colorAccent)));
            processingBar.setIndeterminate(true);
        });
        if (mWhisper != null) {
            mWhisper.setAction(ACTION_TRANSCRIBE);
            mWhisper.start();
            Log.d(TAG,"Start Transcription");
        }
    }

    private void stopTranscription() {
        runOnUiThread(() -> processingBar.setIndeterminate(false));
        mWhisper.stop();
    }

    private boolean checkRecordPermission() {
        int permission = ContextCompat.checkSelfPermission(this, android.Manifest.permission.RECORD_AUDIO);
        if (permission != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, getString(R.string.need_record_audio_permission),Toast.LENGTH_SHORT).show();
        }
        return (permission == PackageManager.PERMISSION_GRANTED);
    }

    private void deinitModel() {
        if (mWhisper != null) {
            mWhisper.unloadModel();
            mWhisper = null;
        }
    }

    @Override
    public void onDestroy() {
        deinitModel();
        if (mRecorder != null && mRecorder.isInProgress()) {
            mRecorder.stop();
        }
        super.onDestroy();
    }
}
