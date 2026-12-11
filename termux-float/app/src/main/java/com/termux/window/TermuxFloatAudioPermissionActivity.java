package com.termux.window;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;

import androidx.annotation.NonNull;

import com.termux.shared.logger.Logger;

/**
 * Transparent helper activity that requests RECORD_AUDIO permission for Termux:Float voice input.
 */
public class TermuxFloatAudioPermissionActivity extends Activity {

    private static final int AUDIO_PERMISSION_REQ_CODE = 4321;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
                checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startVoiceInService();
            finish();
            return;
        }

        requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, AUDIO_PERMISSION_REQ_CODE);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == AUDIO_PERMISSION_REQ_CODE) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startVoiceInService();
            } else {
                Logger.showToast(this, getString(R.string.voice_permission_denied), false);
            }
        }
        finish();
    }

    private void startVoiceInService() {
        Intent intent = new Intent(this, TermuxFloatService.class)
                .setAction(TermuxFloatService.ACTION_START_VOICE);
        startService(intent);
    }
}
