package com.phicomm.r1.xiaozhi;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Setup screen and button handler. The R1 has no display, so it is configured over ADB:
 *   am start -n com.phicomm.r1.xiaozhi/.MainActivity --es ota_url http://SERVER:8003/xiaozhi/ota/
 *   am start -n com.phicomm.r1.xiaozhi/.MainActivity --ez wake true
 */
public class MainActivity extends Activity {
    /** KeyEvent code of the button on top of the Phicomm R1. */
    private static final int KEYCODE_PHICOMM_OK = 275;

    private EditText otaUrl;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        TextView label = new TextView(this);
        label.setText("OTA URL (http://SERVER:8003/xiaozhi/ota/)");
        otaUrl = new EditText(this);
        otaUrl.setSingleLine(true);
        otaUrl.setText(Settings.otaUrl(this));
        Button save = new Button(this);
        save.setText("Save");
        save.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Settings.setOtaUrl(MainActivity.this, otaUrl.getText().toString());
            }
        });
        Button talk = new Button(this);
        talk.setText("Talk / Stop");
        talk.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                command(VoiceService.ACTION_TOGGLE, null);
            }
        });
        root.addView(label);
        root.addView(otaUrl);
        root.addView(save);
        root.addView(talk);
        setContentView(root);

        command(null, null);
        handle(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handle(intent);
    }

    private void handle(Intent intent) {
        String url = intent.getStringExtra("ota_url");
        if (url != null) {
            Settings.setOtaUrl(this, url);
            otaUrl.setText(Settings.otaUrl(this));
        }
        boolean wakeSettingsChanged = false;
        if (intent.hasExtra("wake_phrase")) {
            Settings.setWakePhrase(this, intent.getStringExtra("wake_phrase"));
            wakeSettingsChanged = true;
        }
        if (intent.hasExtra("wake_conf")) {
            Settings.setWakeConfidence(this, intent.getFloatExtra("wake_conf", 0.9f));
            wakeSettingsChanged = true;
        }
        if (intent.hasExtra("model_path")) {
            Settings.setModelPath(this, intent.getStringExtra("model_path"));
            wakeSettingsChanged = true;
        }
        if (wakeSettingsChanged) {
            command(VoiceService.ACTION_RELOAD_WAKE, null);
        }
        if (intent.getBooleanExtra("wake", false)) {
            command(VoiceService.ACTION_TOGGLE, intent.getStringExtra("test_wav"));
        }
    }

    private void command(String action, String testWav) {
        startService(new Intent(this, VoiceService.class)
                .setAction(action)
                .putExtra("test_wav", testWav));
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KEYCODE_PHICOMM_OK) {
            if (event.getRepeatCount() == 0) {
                command(VoiceService.ACTION_TOGGLE, null);
            }
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }
}
