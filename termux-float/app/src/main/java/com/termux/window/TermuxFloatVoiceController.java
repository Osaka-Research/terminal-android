package com.termux.window;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.widget.Button;

import com.termux.shared.logger.Logger;
import com.termux.terminal.TerminalSession;

import java.util.ArrayList;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Handles continuous voice dictation directly into the active Termux:Float terminal session.
 * Saying "done" (either alone or at the end of an utterance) presses Enter and stops listening.
 */
public class TermuxFloatVoiceController {

    private static final String LOG_TAG = "TermuxFloatVoiceController";

    private static final Pattern EXACT_DONE_PATTERN = Pattern.compile("(?i)^done[.!?]*$");
    private static final Pattern TRAILING_DONE_PATTERN = Pattern.compile("(?i)^(.*?)\\s+done[.!?]*$");

    private final TermuxFloatService mService;
    private final TermuxFloatView mView;
    private final Button mVoiceButton;
    private final Handler mMainHandler = new Handler(Looper.getMainLooper());

    private SpeechRecognizer mSpeechRecognizer;
    private boolean mIsListening = false;
    private boolean mHasWrittenInSession = false;

    private final Runnable mRestartRunnable = this::startRecognizerSession;

    public TermuxFloatVoiceController(TermuxFloatService service, TermuxFloatView view, Button voiceButton) {
        mService = service;
        mView = view;
        mVoiceButton = voiceButton;
    }

    public boolean isListening() {
        return mIsListening;
    }

    public void toggle() {
        if (mIsListening) {
            stopListening();
        } else {
            startListening();
        }
    }

    public void startListening() {
        mMainHandler.post(() -> {
            Context context = mView.getContext();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
                    context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                Intent permIntent = new Intent(context, TermuxFloatAudioPermissionActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(permIntent);
                return;
            }

            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                Logger.showToast(context, context.getString(R.string.voice_not_available), false);
                return;
            }

            mIsListening = true;
            mHasWrittenInSession = false;
            updateButtonState();
            Logger.showToast(context, context.getString(R.string.voice_listening), false);
            startRecognizerSession();
        });
    }

    public void stopListening() {
        mMainHandler.post(() -> {
            mMainHandler.removeCallbacks(mRestartRunnable);
            mIsListening = false;
            mHasWrittenInSession = false;
            if (mSpeechRecognizer != null) {
                try {
                    mSpeechRecognizer.cancel();
                } catch (Exception e) {
                    Logger.logStackTrace(LOG_TAG, e);
                }
            }
            updateButtonState();
        });
    }

    public void cleanup() {
        mMainHandler.removeCallbacks(mRestartRunnable);
        mIsListening = false;
        mHasWrittenInSession = false;
        if (mSpeechRecognizer != null) {
            try {
                mSpeechRecognizer.destroy();
            } catch (Exception e) {
                Logger.logStackTrace(LOG_TAG, e);
            }
            mSpeechRecognizer = null;
        }
    }

    private void ensureRecognizer() {
        if (mSpeechRecognizer != null) return;

        mSpeechRecognizer = SpeechRecognizer.createSpeechRecognizer(mView.getContext());
        mSpeechRecognizer.setRecognitionListener(new RecognitionListener() {
            @Override
            public void onReadyForSpeech(Bundle params) {
            }

            @Override
            public void onBeginningOfSpeech() {
            }

            @Override
            public void onRmsChanged(float rmsdB) {
            }

            @Override
            public void onBufferReceived(byte[] buffer) {
            }

            @Override
            public void onEndOfSpeech() {
            }

            @Override
            public void onError(int error) {
                if (!mIsListening) return;

                if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                    scheduleRestart(200);
                } else if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) {
                    try {
                        if (mSpeechRecognizer != null) mSpeechRecognizer.cancel();
                    } catch (Exception ignored) {
                    }
                    scheduleRestart(350);
                } else {
                    Logger.logError(LOG_TAG, "SpeechRecognizer error: " + error);
                    stopListening();
                }
            }

            @Override
            public void onResults(Bundle results) {
                if (!mIsListening) return;

                ArrayList<String> matches = results != null
                        ? results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        : null;
                if (matches != null && !matches.isEmpty()) {
                    handleRecognizedText(matches.get(0));
                } else {
                    scheduleRestart(150);
                }
            }

            @Override
            public void onPartialResults(Bundle partialResults) {
            }

            @Override
            public void onEvent(int eventType, Bundle params) {
            }
        });
    }

    private void startRecognizerSession() {
        if (!mIsListening) return;

        ensureRecognizer();
        if (mSpeechRecognizer == null) {
            stopListening();
            return;
        }

        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault());
        intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false);
        intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);

        try {
            mSpeechRecognizer.startListening(intent);
        } catch (Exception e) {
            Logger.logStackTrace(LOG_TAG, e);
            stopListening();
        }
    }

    private void scheduleRestart(long delayMs) {
        mMainHandler.removeCallbacks(mRestartRunnable);
        if (mIsListening) {
            mMainHandler.postDelayed(mRestartRunnable, delayMs);
        }
    }

    private void handleRecognizedText(String rawText) {
        if (rawText == null) {
            scheduleRestart(150);
            return;
        }
        String trimmed = rawText.trim();
        if (trimmed.isEmpty()) {
            scheduleRestart(150);
            return;
        }

        if (EXACT_DONE_PATTERN.matcher(trimmed).matches()) {
            sendEnter();
            stopListening();
            return;
        }

        Matcher trailingDone = TRAILING_DONE_PATTERN.matcher(trimmed);
        if (trailingDone.matches()) {
            String prefix = trailingDone.group(1);
            if (prefix != null && !prefix.trim().isEmpty()) {
                writeTextToTerminal(prefix.trim());
            }
            sendEnter();
            stopListening();
            return;
        }

        writeTextToTerminal(trimmed);
        scheduleRestart(150);
    }

    private void writeTextToTerminal(String text) {
        TerminalSession session = mService != null ? mService.getCurrentSession() : null;
        if (session != null && session.isRunning()) {
            String toWrite = mHasWrittenInSession ? (" " + text) : text;
            session.write(toWrite);
            mHasWrittenInSession = true;
        }
    }

    private void sendEnter() {
        TerminalSession session = mService != null ? mService.getCurrentSession() : null;
        if (session != null && session.isRunning()) {
            session.write("\r");
        }
    }

    private void updateButtonState() {
        if (mVoiceButton != null) {
            mVoiceButton.setBackgroundResource(mIsListening ? R.drawable.ic_voice_active_icon : R.drawable.ic_voice_icon);
        }
    }
}
