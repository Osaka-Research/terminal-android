package com.termux.window;

import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import com.termux.terminal.TerminalSession;

/**
 * Repeats a configured key or custom text into a Termux:Float terminal session at a fixed interval.
 */
public class TermuxFloatMacroController {

    private static final String[] KEY_LABELS = {
            "Enter", "Space", "Tab", "y\u21B5", "Up", "Down", "Esc", "Custom"
    };
    private static final String[] KEY_VALUES = {
            "\r", " ", "\t", "y\r", "\u001b[A", "\u001b[B", "\u001b", null
    };
    private static final int CUSTOM_KEY_INDEX = KEY_LABELS.length - 1;

    private static final long[] INTERVALS_MS = {
            500, 1000, 2000, 3000, 5000, 10000, 15000, 30000, 60000
    };
    private static final String[] INTERVAL_LABELS = {
            "0.5s", "1s", "2s", "3s", "5s", "10s", "15s", "30s", "60s"
    };

    private final TermuxFloatService mService;
    private final TermuxFloatView mView;
    private final Button mMacroButton;
    private final View mMacroControls;
    private final TextView mKeyButton;
    private final EditText mCustomInput;
    private final TextView mIntervalLabel;
    private final TextView mToggleButton;

    private final Handler mHandler = new Handler(Looper.getMainLooper());

    private int mKeyIndex = 0; // Default: Enter
    private int mIntervalIndex = 3; // Default: 3s
    private boolean mIsRunning = false;
    private TerminalSession mTargetSession;

    private final Runnable mTickRunnable = new Runnable() {
        @Override
        public void run() {
            if (!mIsRunning) return;

            if (mTargetSession == null || !mTargetSession.isRunning()) {
                stop();
                return;
            }

            String payload = getCurrentPayload();
            if (payload != null && !payload.isEmpty()) {
                mTargetSession.write(payload);
            }

            mHandler.postDelayed(this, INTERVALS_MS[mIntervalIndex]);
        }
    };

    public TermuxFloatMacroController(TermuxFloatService service, TermuxFloatView view,
                                      Button macroButton, View macroControls) {
        mService = service;
        mView = view;
        mMacroButton = macroButton;
        mMacroControls = macroControls;

        mKeyButton = macroControls.findViewById(R.id.macro_key_button);
        mCustomInput = macroControls.findViewById(R.id.macro_custom_input);
        mIntervalLabel = macroControls.findViewById(R.id.macro_interval_label);
        mToggleButton = macroControls.findViewById(R.id.macro_toggle_button);
        TextView minusButton = macroControls.findViewById(R.id.macro_interval_minus);
        TextView plusButton = macroControls.findViewById(R.id.macro_interval_plus);
        TextView hideButton = macroControls.findViewById(R.id.macro_hide_button);

        mKeyButton.setOnClickListener(v -> {
            mKeyIndex = (mKeyIndex + 1) % KEY_LABELS.length;
            updateUi();
        });

        mCustomInput.setOnClickListener(v -> {
            mView.changeFocus(true);
            mCustomInput.requestFocus();
        });

        minusButton.setOnClickListener(v -> {
            if (mIntervalIndex > 0) {
                mIntervalIndex--;
                updateUi();
            }
        });

        plusButton.setOnClickListener(v -> {
            if (mIntervalIndex < INTERVALS_MS.length - 1) {
                mIntervalIndex++;
                updateUi();
            }
        });

        mToggleButton.setOnClickListener(v -> {
            if (mIsRunning) {
                stop();
            } else {
                start();
            }
        });

        hideButton.setOnClickListener(v -> setBarVisible(false));

        updateUi();
    }

    public void toggleBar() {
        if (mMacroControls == null) return;
        boolean visible = mMacroControls.getVisibility() == View.VISIBLE;
        setBarVisible(!visible);
    }

    public void setBarVisible(boolean visible) {
        if (mMacroControls != null) {
            mMacroControls.setVisibility(visible ? View.VISIBLE : View.GONE);
        }
    }

    public boolean isRunning() {
        return mIsRunning;
    }

    public void start() {
        TerminalSession session = mService != null ? mService.getCurrentSession() : null;
        if (session == null || !session.isRunning()) return;

        String payload = getCurrentPayload();
        if (payload == null || payload.isEmpty()) return;

        mTargetSession = session;
        mIsRunning = true;
        updateUi();

        mHandler.removeCallbacks(mTickRunnable);
        mHandler.post(mTickRunnable);
    }

    public void stop() {
        mIsRunning = false;
        mTargetSession = null;
        mHandler.removeCallbacks(mTickRunnable);
        updateUi();
    }

    public void cleanup() {
        mIsRunning = false;
        mTargetSession = null;
        mHandler.removeCallbacks(mTickRunnable);
    }

    private String getCurrentPayload() {
        if (mKeyIndex == CUSTOM_KEY_INDEX) {
            CharSequence cs = mCustomInput != null ? mCustomInput.getText() : null;
            if (cs == null) return "";
            return cs.toString().replace("\\n", "\r").replace("\\r", "\r").replace("\\t", "\t");
        }
        return KEY_VALUES[mKeyIndex];
    }

    private void updateUi() {
        if (mKeyButton != null) {
            mKeyButton.setText(KEY_LABELS[mKeyIndex]);
        }
        if (mCustomInput != null) {
            mCustomInput.setVisibility(mKeyIndex == CUSTOM_KEY_INDEX ? View.VISIBLE : View.GONE);
        }
        if (mIntervalLabel != null) {
            mIntervalLabel.setText(INTERVAL_LABELS[mIntervalIndex]);
        }
        if (mToggleButton != null) {
            mToggleButton.setText(mIsRunning ? R.string.macro_stop : R.string.macro_start);
            mToggleButton.setTextColor(mIsRunning ? 0xFF4CAF50 : 0xFFFFFFFF);
        }
        if (mMacroButton != null) {
            mMacroButton.setBackgroundResource(mIsRunning ? R.drawable.ic_macro_active_icon : R.drawable.ic_macro_icon);
        }
    }
}
