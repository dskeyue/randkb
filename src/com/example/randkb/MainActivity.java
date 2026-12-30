package com.example.randkb;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

public class MainActivity extends Activity {

    private TextView statusView;
    private int dp;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        dp = (int) getResources().getDisplayMetrics().density;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(20 * dp, 32 * dp, 20 * dp, 20 * dp);

        TextView title = new TextView(this);
        title.setText(R.string.app_name);
        title.setTextSize(24f);
        title.setTypeface(Typeface.DEFAULT_BOLD);

        TextView desc = new TextView(this);
        desc.setText(getString(R.string.guide_desc, getString(R.string.app_name)));
        desc.setTextSize(15f);
        desc.setPadding(0, 8 * dp, 0, 8 * dp);

        statusView = new TextView(this);
        statusView.setTextSize(15f);
        statusView.setPadding(0, 0, 0, 8 * dp);

        Button btnEnable = new Button(this);
        btnEnable.setText(R.string.enable_ime);
        btnEnable.setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)));

        Button btnPick = new Button(this);
        btnPick.setText(R.string.pick_ime);
        btnPick.setOnClickListener(v -> {
            InputMethodManager imm =
                    (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.showInputMethodPicker();
            }
        });

        Button btnSettings = new Button(this);
        btnSettings.setText(R.string.settings);
        btnSettings.setOnClickListener(v ->
                startActivity(new Intent(this, SettingsActivity.class)));

        root.addView(title);
        root.addView(desc);
        root.addView(statusView);
        addButton(root, btnEnable);
        addButton(root, btnPick);
        addButton(root, btnSettings);
        setContentView(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && statusView != null) {
            refreshStatus();
        }
    }

    private void addButton(LinearLayout root, Button button) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = 4 * dp;
        root.addView(button, lp);
    }

    private void refreshStatus() {
        boolean enabled = isImeEnabled();
        boolean selected = isImeSelected();
        String appName = getString(R.string.app_name);
        StringBuilder sb = new StringBuilder();
        sb.append(getString(R.string.status_prefix,
                getString(enabled ? R.string.status_enabled : R.string.status_disabled),
                selected ? getString(R.string.status_selected, appName)
                         : getString(R.string.status_not_selected, appName)));
        sb.append('\n');
        if (!enabled) {
            sb.append(getString(R.string.status_hint_enable, appName));
            if (Build.VERSION.SDK_INT >= 33) {
                sb.append(getString(R.string.status_hint_restricted_33, appName));
            }
        } else if (!selected) {
            sb.append(getString(R.string.status_hint_pick, appName));
        } else {
            sb.append(getString(R.string.status_hint_ready));
        }
        statusView.setText(sb.toString());
        boolean ready = enabled && selected;
        statusView.setTextColor(ready ? 0xFF2E7D32 : 0xFFB26A00);
    }

    private boolean isImeEnabled() {
        InputMethodManager imm =
                (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm == null) {
            return false;
        }
        ComponentName target = new ComponentName(this, RandomKeyboardService.class);
        try {
            List<InputMethodInfo> enabledList = imm.getEnabledInputMethodList();
            for (InputMethodInfo info : enabledList) {
                if (target.equals(info.getComponent())) {
                    return true;
                }
            }
        } catch (RuntimeException ignored) {
            // 个别系统在输入法列表不可用时返回空结果，按未启用处理。
        }
        return false;
    }

    private boolean isImeSelected() {
        try {
            String current = Settings.Secure.getString(getContentResolver(),
                    Settings.Secure.DEFAULT_INPUT_METHOD);
            if (current == null) {
                return false;
            }
            ComponentName currentComponent = ComponentName.unflattenFromString(current);
            return new ComponentName(this, RandomKeyboardService.class)
                    .equals(currentComponent);
        } catch (RuntimeException e) {
            return false;
        }
    }
}
