package com.whisperonnx;


import static com.whisperonnx.voice_translation.neural_networks.voice.Recognizer.ACTION_TRANSCRIBE;
import static com.whisperonnx.voice_translation.neural_networks.voice.Recognizer.ACTION_TRANSLATE;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.inputmethodservice.InputMethodService;

import android.os.CountDownTimer;
import android.os.Handler;
import android.os.Looper;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.preference.PreferenceManager;
import android.util.Log;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.ImageButton;
import android.widget.RelativeLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.github.houbb.opencc4j.util.ZhConverterUtil;
import com.whisperonnx.asr.Recorder;
import com.whisperonnx.asr.Whisper;
import com.whisperonnx.asr.WhisperResult;
import com.whisperonnx.utils.HapticFeedback;

public class WhisperInputMethodService extends InputMethodService {
    private static final String TAG = "WhisperInputMethodService";
    private ImageButton btnRecord;
    private ImageButton btnKeyboard;
    private ImageButton btnStop;
    private ImageButton btnTranslate;
    private ImageButton btnModeAuto;
    private ImageButton btnEnter;
    private ImageButton btnDel;
    private ImageButton btnLang1;
    private ImageButton btnLang2;
    private TextView tvStatus;
    private Recorder mRecorder = null;
    private Whisper mWhisper = null;
    private ProgressBar processingBar = null;
    private ProgressBar micLevelBar = null;
    private SharedPreferences sp = null;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Context mContext;
    private CountDownTimer countDownTimer;
    private static boolean translate = false;
    private boolean modeAuto = false;
    private boolean speechDetected = false;
    private RelativeLayout layoutButtons;

    @Override
    public void onCreate() {
        mContext = this;
        super.onCreate();
    }

    @Override
    public void onDestroy() {
        deinitModel();
        if (mRecorder != null && mRecorder.isInProgress()) {
            mRecorder.stop();
        }
        super.onDestroy();
    }

    @Override
    public void onStartInput(EditorInfo attribute, boolean restarting) {
        if (attribute.inputType == EditorInfo.TYPE_NULL) {
            Log.d(TAG, "Stopping recording (keeping model warm): onStartInput: inputType=" + attribute.inputType + ", package=" + attribute.packageName + ", fieldId=" + attribute.fieldId);
            if (mRecorder != null && mRecorder.isInProgress()) {
                mRecorder.stop();
            }
        }
    }

    @Override
    public void onStartInputView(EditorInfo attribute, boolean restarting){

        if (mWhisper == null)  initModel();

    }


    @SuppressLint("ClickableViewAccessibility")
    @Override
    public View onCreateInputView() {  //runs before onStartInputView
        sp = PreferenceManager.getDefaultSharedPreferences(this);

        String langCodeIME = sp.getString("language", "auto");

        if (!sp.contains("langSelected")){
            SharedPreferences.Editor editor = sp.edit();
            editor.putInt("langSelected",1);
            editor.putString("language1",langCodeIME);
            editor.putString("language2","auto");
            editor.commit();
        }

        View view = getLayoutInflater().inflate(R.layout.voice_service, null);

        ViewCompat.setOnApplyWindowInsetsListener(view, (v, windowInsets) -> {
            androidx.core.graphics.Insets insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
            ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) v.getLayoutParams();
            mlp.leftMargin = insets.left;
            mlp.bottomMargin = insets.bottom;
            mlp.rightMargin = insets.right;
            v.setLayoutParams(mlp);
            v.post(v::requestLayout);

            return WindowInsetsCompat.CONSUMED;
        });

        btnRecord = view.findViewById(R.id.btnRecord);
        btnKeyboard = view.findViewById(R.id.btnKeyboard);
        btnStop = view.findViewById(R.id.btnStop);
        btnTranslate = view.findViewById(R.id.btnTranslate);
        btnModeAuto = view.findViewById(R.id.btnModeAuto);
        btnEnter = view.findViewById(R.id.btnEnter);
        btnDel = view.findViewById(R.id.btnDel);
        btnLang1 = view.findViewById(R.id.btnLang1);
        btnLang2 = view.findViewById(R.id.btnLang2);
        int langSelected = sp.getInt("langSelected", 1);
        if (langSelected == 1) {
            btnLang1.setImageResource(R.drawable.ic_counter_1_on_36dp);
            btnLang2.setImageResource(R.drawable.ic_counter_2_off_36dp);
        } else {
            btnLang1.setImageResource(R.drawable.ic_counter_1_off_36dp);
            btnLang2.setImageResource(R.drawable.ic_counter_2_on_36dp);
        }

        processingBar = view.findViewById(R.id.processing_bar);
        micLevelBar = view.findViewById(R.id.mic_level_bar);
        tvStatus = view.findViewById(R.id.tv_status);
        btnTranslate.setImageResource(translate ? R.drawable.ic_english_on_36dp : R.drawable.ic_english_off_36dp);
        modeAuto = sp.getBoolean("imeModeAuto", false);
        btnModeAuto.setImageResource(modeAuto ? R.drawable.ic_auto_on_36dp : R.drawable.ic_auto_off_36dp);
        layoutButtons = view.findViewById(R.id.layout_buttons);
        checkRecordPermission();

        // Audio recording functionality
        mRecorder = new Recorder(this);
        mRecorder.setListener(new Recorder.RecorderListener() {
            @Override
            public void onUpdateReceived(String message) {
                if (message.equals(Recorder.MSG_RECORDING)) {
                    speechDetected = true;
                    handler.post(() -> {
                        btnRecord.setBackgroundResource(R.drawable.rounded_button_background_pressed);
                        if (micLevelBar != null) micLevelBar.setVisibility(View.VISIBLE);
                    });
                } else if (message.equals(Recorder.MSG_RECORDING_DONE)) {
                    speechDetected = false;
                    HapticFeedback.vibrate(mContext);
                    handler.post(() -> {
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
                    handler.post(() -> {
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
                    });
                }
            }

            @Override
            public void onAmplitude(float level) {
                handler.post(() -> {
                    if (micLevelBar != null && micLevelBar.getVisibility() == View.VISIBLE) {
                        micLevelBar.setProgress(Math.max(0, Math.min(100, (int) (level * 100))));
                    }
                });
            }
        });

        if (modeAuto) {
            layoutButtons.setVisibility(View.VISIBLE);
            btnStop.setVisibility(View.VISIBLE);
            HapticFeedback.vibrate(this);
            startRecording();
            startRecordingUi(true);
        }

        btnDel.setOnTouchListener(new View.OnTouchListener() {
            private Runnable initialDeleteRunnable;
            private Runnable repeatDeleteRunnable;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                if (event.getAction() == MotionEvent.ACTION_DOWN) {
                    getCurrentInputConnection().sendKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL));
                    // Post the initial delay of 500ms
                    initialDeleteRunnable = new Runnable() {
                        @Override
                        public void run() {
                            getCurrentInputConnection().sendKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL));
                            // Start repeating every 100ms
                            repeatDeleteRunnable = new Runnable() {
                                @Override
                                public void run() {
                                    getCurrentInputConnection().sendKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL));
                                    handler.postDelayed(this, 100);
                                }
                            };
                            handler.postDelayed(repeatDeleteRunnable, 100);
                        }
                    };
                    handler.postDelayed(initialDeleteRunnable, 500);
                } else if (event.getAction() == MotionEvent.ACTION_UP) {
                    // Remove both callbacks
                    if (initialDeleteRunnable != null) {
                        handler.removeCallbacks(initialDeleteRunnable);
                    }
                    if (repeatDeleteRunnable != null) {
                        handler.removeCallbacks(repeatDeleteRunnable);
                    }
                    initialDeleteRunnable = null;
                    repeatDeleteRunnable = null;
                }
                return true;
            }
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
                            handler.post(() -> {
                                tvStatus.setTextColor(0xFFFFFFFF);
                                tvStatus.setText(getString(R.string.please_wait));
                                tvStatus.setVisibility(View.VISIBLE);
                            });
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
                        handler.post(() -> {
                            tvStatus.setTextColor(0xFFFFFFFF);
                            tvStatus.setText(getString(R.string.please_wait));
                            tvStatus.setVisibility(View.VISIBLE);
                        });
                    }
                }
            } else if (event.getAction() == MotionEvent.ACTION_UP || event.getAction() == MotionEvent.ACTION_CANCEL) {
                // Released
                handler.post(() -> btnRecord.setBackgroundResource(R.drawable.rounded_button_background));
                if (mRecorder != null && mRecorder.isInProgress()) {
                    mRecorder.stop();
                }
            }
            return true;
        });

        btnKeyboard.setOnClickListener(v -> {
            if (mWhisper != null) stopTranscription();
            switchToPreviousInputMethod();
        });

        btnStop.setOnClickListener(v -> {
            if (mRecorder!=null) mRecorder.requestStopVad();
        });

        btnTranslate.setOnClickListener(v -> {
            translate = !translate;
            btnTranslate.setImageResource(translate ? R.drawable.ic_english_on_36dp : R.drawable.ic_english_off_36dp);
        });

        btnEnter.setOnClickListener(v -> {
            getCurrentInputConnection().sendKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER));
        });

        btnModeAuto.setOnClickListener(v -> {
            modeAuto = !modeAuto;
            SharedPreferences.Editor editor = sp.edit();
            editor.putBoolean("imeModeAuto", modeAuto);
            editor.apply();
            layoutButtons.setVisibility(View.VISIBLE);
            btnStop.setVisibility(modeAuto ? View.VISIBLE : View.GONE);
            btnModeAuto.setImageResource(modeAuto ? R.drawable.ic_auto_on_36dp : R.drawable.ic_auto_off_36dp);
            switchToPreviousInputMethod();
        });

        btnLang1.setOnClickListener(v -> {
            String lang = sp.getString("language1", "auto");
            SharedPreferences.Editor editor = sp.edit();
            editor.putInt("langSelected", 1);
            editor.putString("language", lang);
            editor.apply();
            btnLang1.setImageResource(R.drawable.ic_counter_1_on_36dp);
            btnLang2.setImageResource(R.drawable.ic_counter_2_off_36dp);
        });

        btnLang2.setOnClickListener(v -> {
            String lang = sp.getString("language2", "auto");
            SharedPreferences.Editor editor = sp.edit();
            editor.putInt("langSelected", 2);
            editor.putString("language", lang);
            editor.apply();
            btnLang1.setImageResource(R.drawable.ic_counter_1_off_36dp);
            btnLang2.setImageResource(R.drawable.ic_counter_2_on_36dp);
        });

        return view;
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
        handler.post(() -> {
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
                handler.post(() -> updateCountdownUi(millisLeft, speechDetected, auto));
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
    private void initModel() {

        mWhisper = new Whisper(this);
        mWhisper.loadModel();
        mWhisper.setListener(new Whisper.WhisperListener() {
            @Override
            public void onUpdateReceived(String message) {
            }

            @Override
            public void onResultReceived(WhisperResult whisperResult) {
                handler.post(() -> {
                    processingBar.setIndeterminate(false);
                    processingBar.setProgress(0);
                    if (micLevelBar != null) {
                        micLevelBar.setProgress(0);
                        micLevelBar.setVisibility(View.GONE);
                    }
                    btnRecord.setBackgroundResource(R.drawable.rounded_button_background);
                    tvStatus.setText("");
                    tvStatus.setVisibility(View.GONE);
                });

                String result = whisperResult.getResult();
                if (whisperResult.getLanguage().equals("zh")){
                    boolean simpleChinese = sp.getBoolean("simpleChinese",false);
                    result = simpleChinese ? ZhConverterUtil.toSimple(result) : ZhConverterUtil.toTraditional(result);
                }
                boolean commitSuccess = false;
                if (result.trim().length() > 0) commitSuccess = getCurrentInputConnection().commitText(result.trim() + " ",1);
                if (modeAuto && commitSuccess) handler.postDelayed(() -> switchToPreviousInputMethod(), 100);  //slightly delayed, otherwise some apps, e.g. WhatsApp, do not accept the committed text (commitText on inactive InputConnection)
            }
        });
    }

    private void startTranscription() {
        if (countDownTimer != null) { countDownTimer.cancel(); }
        handler.post(() -> {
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
            if (translate) mWhisper.setAction(ACTION_TRANSLATE);
            else mWhisper.setAction(ACTION_TRANSCRIBE);

            String langCode = sp.getString("language", "auto");
            Log.d("WhisperIME","default langCode " + langCode);
            mWhisper.setLanguage(langCode);
            mWhisper.start();
        }
    }

    private void stopTranscription() {
        handler.post(() -> processingBar.setIndeterminate(false));
        mWhisper.stop();
    }

    private boolean checkRecordPermission() {
        int permission = ContextCompat.checkSelfPermission(this, android.Manifest.permission.RECORD_AUDIO);
        if (permission != PackageManager.PERMISSION_GRANTED) {
            tvStatus.setVisibility(View.VISIBLE);
            tvStatus.setText(getString(R.string.need_record_audio_permission));
        }
        return (permission == PackageManager.PERMISSION_GRANTED);
    }

    private void deinitModel() {
        if (mWhisper != null) {
            mWhisper.unloadModel();
            mWhisper = null;
        }
    }
}