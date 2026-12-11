package com.termux.window;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.res.Resources;
import android.os.Build;
import android.os.IBinder;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import android.view.LayoutInflater;
import android.view.View;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.termux.shared.data.IntentUtils;
import com.termux.shared.logger.Logger;
import com.termux.shared.notification.NotificationUtils;
import com.termux.shared.shell.command.ExecutionCommand;
import com.termux.shared.termux.TermuxConstants;
import com.termux.shared.termux.TermuxConstants.TERMUX_FLOAT_APP.TERMUX_FLOAT_SERVICE;
import com.termux.shared.termux.shell.command.environment.TermuxShellEnvironment;
import com.termux.shared.termux.shell.command.runner.terminal.TermuxSession;
import com.termux.terminal.TerminalSession;

public class TermuxFloatService extends Service {

    private TermuxFloatView mFloatingWindow;

    private final List<TermuxSession> mSessions = new ArrayList<>();
    private int mCurrentSessionIndex = -1;

    private boolean mVisibleWindow = true;

    private static final String LOG_TAG = "TermuxFloatService";

    public static final String ACTION_START_VOICE = "com.termux.window.ACTION_START_VOICE";

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        runStartForeground();
        TermuxFloatApplication.setLogConfig(this, false);
        Logger.logVerbose(LOG_TAG, "onCreate");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Logger.logDebug(LOG_TAG, "onStartCommand");

        // Run again in case service is already started and onCreate() is not called
        runStartForeground();

        if (mFloatingWindow == null && !initializeFloatView())
            return Service.START_NOT_STICKY;

        String action = null;
        if (intent != null) {
            Logger.logVerboseExtended(LOG_TAG, "Received intent:\n" + IntentUtils.getIntentString(intent));
            action = intent.getAction();
        }

        if (action != null) {
            switch (action) {
                case TERMUX_FLOAT_SERVICE.ACTION_STOP_SERVICE:
                    actionStopService();
                    break;
                case TERMUX_FLOAT_SERVICE.ACTION_SHOW:
                    setVisible(true);
                    break;
                case TERMUX_FLOAT_SERVICE.ACTION_HIDE:
                    setVisible(false);
                    break;
                case ACTION_START_VOICE:
                    if (!mVisibleWindow) setVisible(true);
                    if (mFloatingWindow != null) mFloatingWindow.startVoiceInput();
                    break;
                default:
                    Logger.logError(LOG_TAG, "Invalid action: \"" + action + "\"");
                    break;
            }
        } else if (!mVisibleWindow) {
            // Show window if hidden when launched through launcher icon.
            setVisible(true);
        }

        return Service.START_NOT_STICKY;

    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        Logger.logVerbose(LOG_TAG, "onDestroy");

        if (mFloatingWindow != null)
            mFloatingWindow.closeFloatingWindow();

        runStopForeground();
    }
    /** Request to stop service. */
    public void requestStopService() {
        Logger.logDebug(LOG_TAG, "Requesting to stop service");
        runStopForeground();
        stopSelf();
    }

    /** Process action to stop service. */
    private void actionStopService() {
        List<TermuxSession> sessionsToKill;
        synchronized (this) {
            sessionsToKill = new ArrayList<>(mSessions);
            mSessions.clear();
            mCurrentSessionIndex = -1;
        }
        for (TermuxSession session : sessionsToKill) {
            if (session != null) {
                session.killIfExecuting(this, false);
            }
        }
        requestStopService();
    }

    /** Make service run in foreground mode. */
    private void runStartForeground() {
        setupNotificationChannel();
        startForeground(TermuxConstants.TERMUX_FLOAT_APP_NOTIFICATION_ID, buildNotification());
    }

    /** Make service leave foreground mode. */
    private void runStopForeground() {
        stopForeground(true);
    }



    private void setupNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;

        NotificationUtils.setupNotificationChannel(this, TermuxConstants.TERMUX_FLOAT_APP_NOTIFICATION_CHANNEL_ID,
                TermuxConstants.TERMUX_FLOAT_APP_NOTIFICATION_CHANNEL_NAME, NotificationManager.IMPORTANCE_LOW);
    }

    private Notification buildNotification() {
        final Resources res = getResources();

        final String notificationText = res.getString(mVisibleWindow ? R.string.notification_message_visible : R.string.notification_message_hidden);

        final String intentAction = mVisibleWindow ? TERMUX_FLOAT_SERVICE.ACTION_HIDE : TERMUX_FLOAT_SERVICE.ACTION_SHOW;
        Intent notificationIntent = new Intent(this, TermuxFloatService.class).setAction(intentAction);
        PendingIntent contentIntent = PendingIntent.getService(this, 0, notificationIntent,
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_IMMUTABLE : 0);

        // Build the notification
        Notification.Builder builder =  NotificationUtils.geNotificationBuilder(this,
                TermuxConstants.TERMUX_FLOAT_APP_NOTIFICATION_CHANNEL_ID, Notification.PRIORITY_LOW,
                TermuxConstants.TERMUX_FLOAT_APP_NAME, notificationText, null,
                contentIntent, null, NotificationUtils.NOTIFICATION_MODE_SILENT);
        if (builder == null)  return null;

        // No need to show a timestamp:
        builder.setShowWhen(false);

        // Set notification icon
        builder.setSmallIcon(R.mipmap.ic_service_notification);

        // Set background color for small notification icon
        builder.setColor(0xFF000000);

        // TermuxSessions are always ongoing
        builder.setOngoing(true);

        // Set Exit button action
        Intent exitIntent = new Intent(this, TermuxFloatService.class).setAction(TERMUX_FLOAT_SERVICE.ACTION_STOP_SERVICE);
        builder.addAction(android.R.drawable.ic_delete, res.getString(R.string.notification_action_exit),
                PendingIntent.getService(this, 0, exitIntent,
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_IMMUTABLE : 0));

        return builder.build();
    }



    @SuppressLint("InflateParams")
    private boolean initializeFloatView() {
        boolean floatWindowWasNull = false;
        if (mFloatingWindow == null) {
            mFloatingWindow = (TermuxFloatView) ((LayoutInflater)
                    getSystemService(Context.LAYOUT_INFLATER_SERVICE)).inflate(R.layout.activity_main, null);
            floatWindowWasNull = true;
        }

        mFloatingWindow.initFloatView(this);

        TermuxSession initialSession = addNewSession();
        if (initialSession == null)
            return false;

        try {
            mFloatingWindow.launchFloatingWindow();
        } catch (Exception e) {
            Logger.logStackTrace(LOG_TAG, e);
            // Settings.canDrawOverlays() does not work (always returns false, perhaps due to sharedUserId?).
            // So instead we catch the exception and prompt here.
            startActivity(new Intent(this, TermuxFloatPermissionActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            requestStopService();
            return false;
        }

        if (floatWindowWasNull)
            Logger.showToast(this, getString(R.string.initial_instruction_toast), true);

        return true;
    }

    private void setVisible(boolean newVisibility) {
        mVisibleWindow = newVisibility;
        mFloatingWindow.setVisibility(newVisibility ? View.VISIBLE : View.GONE);
        ((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE)).notify(TermuxConstants.TERMUX_FLOAT_APP_NOTIFICATION_ID, buildNotification());
    }



    /** Create a {@link TermuxSession}. */
    @Nullable
    public synchronized TermuxSession createTermuxSession(ExecutionCommand executionCommand, String sessionName) {
        if (executionCommand == null) return null;

        Logger.logDebug(LOG_TAG, "Creating \"" + executionCommand.getCommandIdAndLabelLogString() + "\" TermuxSession");

        if (ExecutionCommand.Runner.APP_SHELL.getName().equals(executionCommand.runner)) {
            Logger.logDebug(LOG_TAG, "Ignoring a background execution command passed to createTermuxSession()");
            return null;
        }

        if (Logger.getLogLevel() >= Logger.LOG_LEVEL_VERBOSE)
            Logger.logVerboseExtended(LOG_TAG, executionCommand.toString());

        executionCommand.shellName = sessionName;
        executionCommand.terminalTranscriptRows = mFloatingWindow.getProperties().getTerminalTranscriptRows();
        TermuxSession newTermuxSession = TermuxSession.execute(this, executionCommand,
                mFloatingWindow.getTermuxFloatSessionClient(), null, new TermuxShellEnvironment(),
                null, executionCommand.isPluginExecutionCommand);
        if (newTermuxSession == null) {
            Logger.logError(LOG_TAG, "Failed to execute new TermuxSession command for:\n" + executionCommand.getCommandIdAndLabelLogString());
            return null;
        }

        // Emulator won't be set at this point so colors won't be set by TermuxFloatSessionClient.checkForFontAndColors()
        mFloatingWindow.reloadViewStyling();

        return newTermuxSession;
    }

    /** Create and switch to a new tab session. */
    @Nullable
    public synchronized TermuxSession addNewSession() {
        if (mFloatingWindow == null) return null;

        String workingDirectory = mFloatingWindow.getProperties().getDefaultWorkingDirectory();
        TermuxSession currentSession = getTermuxSession();
        if (currentSession != null) {
            String currentCwd = currentSession.getTerminalSession().getCwd();
            if (currentCwd != null && !currentCwd.isEmpty()) {
                workingDirectory = currentCwd;
            }
        }

        TermuxSession newSession = createTermuxSession(
                new ExecutionCommand(0, null, null, null, workingDirectory, ExecutionCommand.Runner.TERMINAL_SESSION.getName(), false), null);
        if (newSession == null)
            return null;

        mSessions.add(newSession);
        switchToSession(mSessions.size() - 1);
        return newSession;
    }

    /** Switch active tab to the given index. */
    public synchronized void switchToSession(int index) {
        if (index < 0 || index >= mSessions.size()) return;
        mCurrentSessionIndex = index;

        if (mFloatingWindow != null) {
            TerminalSession terminalSession = mSessions.get(index).getTerminalSession();
            mFloatingWindow.getTerminalView().attachSession(terminalSession);
            mFloatingWindow.getTerminalView().onScreenUpdated();
            if (mFloatingWindow.getTermuxFloatSessionClient() != null) {
                mFloatingWindow.getTermuxFloatSessionClient().updateBackgroundColor();
            }
            mFloatingWindow.updateTabs();
        }
    }

    /** Switch to the next tab (wrapping around). */
    public synchronized void switchToNextSession() {
        if (mSessions.size() <= 1) return;
        switchToSession((mCurrentSessionIndex + 1) % mSessions.size());
    }

    /** Switch to the previous tab (wrapping around). */
    public synchronized void switchToPreviousSession() {
        if (mSessions.size() <= 1) return;
        switchToSession((mCurrentSessionIndex - 1 + mSessions.size()) % mSessions.size());
    }

    /** Close the tab at the given index, killing its process if still running. */
    public void closeSession(int index) {
        TermuxSession removed;
        synchronized (this) {
            if (index < 0 || index >= mSessions.size()) return;
            removed = removeSessionAtLocked(index);
        }
        if (removed != null) {
            removed.killIfExecuting(this, false);
        }
        if (getSessionsCount() == 0) {
            requestStopService();
        }
    }

    /** Handle a terminal session finishing on its own (e.g. user typed exit). */
    public void onSessionFinished(@NonNull TerminalSession finishedSession) {
        boolean shouldStop = false;
        synchronized (this) {
            int index = indexOfSessionLocked(finishedSession);
            if (index < 0) return;
            removeSessionAtLocked(index);
            if (mSessions.isEmpty()) {
                shouldStop = true;
            }
        }
        if (shouldStop) {
            requestStopService();
        }
    }

    private int indexOfSessionLocked(@NonNull TerminalSession terminalSession) {
        for (int i = 0; i < mSessions.size(); i++) {
            if (mSessions.get(i).getTerminalSession() == terminalSession) {
                return i;
            }
        }
        return -1;
    }

    private TermuxSession removeSessionAtLocked(int index) {
        TermuxSession removed = mSessions.remove(index);
        if (mSessions.isEmpty()) {
            mCurrentSessionIndex = -1;
            if (mFloatingWindow != null) {
                mFloatingWindow.updateTabs();
            }
            return removed;
        }

        if (index < mCurrentSessionIndex) {
            mCurrentSessionIndex--;
            if (mFloatingWindow != null) {
                mFloatingWindow.updateTabs();
            }
        } else if (index == mCurrentSessionIndex) {
            int nextIndex = Math.min(index, mSessions.size() - 1);
            switchToSession(nextIndex);
        } else {
            if (mFloatingWindow != null) {
                mFloatingWindow.updateTabs();
            }
        }
        return removed;
    }

    public synchronized List<TermuxSession> getSessions() {
        return Collections.unmodifiableList(new ArrayList<>(mSessions));
    }

    public synchronized int getSessionsCount() {
        return mSessions.size();
    }

    public synchronized int getCurrentSessionIndex() {
        return mCurrentSessionIndex;
    }

    public synchronized TermuxSession getTermuxSession() {
        if (mCurrentSessionIndex >= 0 && mCurrentSessionIndex < mSessions.size()) {
            return mSessions.get(mCurrentSessionIndex);
        }
        return null;
    }

    public synchronized TerminalSession getCurrentSession() {
        TermuxSession session = getTermuxSession();
        return session != null ? session.getTerminalSession() : null;
    }

}
