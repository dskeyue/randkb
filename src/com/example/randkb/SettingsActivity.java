package com.example.randkb;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.os.Bundle;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

public class SettingsActivity extends Activity {

    private SharedPreferences prefs;

    private RadioGroup themeGroup;
    private CheckBox vibrateDigit;
    private CheckBox vibrateEnglish;
    private CheckBox vibrateBackspace;
    private CheckBox vibrateDone;
    private CheckBox soundSwitch;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);
        prefs = KeyboardPrefs.get(this);

        themeGroup = findViewById(R.id.theme_group);
        vibrateDigit = findViewById(R.id.vibrate_digit);
        vibrateEnglish = findViewById(R.id.vibrate_english);
        vibrateBackspace = findViewById(R.id.vibrate_backspace);
        vibrateDone = findViewById(R.id.vibrate_done);
        soundSwitch = findViewById(R.id.sound_key);

        bindInitialValues();
        attachListeners();
        setupVersionInfo();
    }

    private void bindInitialValues() {
        int theme = prefs.getInt(KeyboardPrefs.KEY_THEME,
                KeyboardPrefs.DEFAULT_THEME);
        int themeId = R.id.theme_system;
        if (theme == KeyboardPrefs.THEME_LIGHT) {
            themeId = R.id.theme_light;
        } else if (theme == KeyboardPrefs.THEME_DARK) {
            themeId = R.id.theme_dark;
        }
        themeGroup.check(themeId);

        vibrateDigit.setChecked(prefs.getBoolean(KeyboardPrefs.KEY_VIB_DIGIT,
                KeyboardPrefs.DEFAULT_VIB_DIGIT));
        vibrateEnglish.setChecked(prefs.getBoolean(KeyboardPrefs.KEY_VIB_ENGLISH,
                KeyboardPrefs.DEFAULT_VIB_ENGLISH));
        vibrateBackspace.setChecked(prefs.getBoolean(KeyboardPrefs.KEY_VIB_BACKSPACE,
                KeyboardPrefs.DEFAULT_VIB_BACKSPACE));
        vibrateDone.setChecked(prefs.getBoolean(KeyboardPrefs.KEY_VIB_DONE,
                KeyboardPrefs.DEFAULT_VIB_DONE));
        soundSwitch.setChecked(prefs.getBoolean(KeyboardPrefs.KEY_SOUND,
                KeyboardPrefs.DEFAULT_SOUND));
    }

    private void attachListeners() {
        themeGroup.setOnCheckedChangeListener((group, checkedId) -> {
            int theme;
            if (checkedId == R.id.theme_light) {
                theme = KeyboardPrefs.THEME_LIGHT;
            } else if (checkedId == R.id.theme_dark) {
                theme = KeyboardPrefs.THEME_DARK;
            } else {
                theme = KeyboardPrefs.THEME_SYSTEM;
            }
            prefs.edit().putInt(KeyboardPrefs.KEY_THEME, theme).apply();
        });

        vibrateDigit.setOnCheckedChangeListener((buttonView, isChecked) ->
                prefs.edit().putBoolean(KeyboardPrefs.KEY_VIB_DIGIT, isChecked).apply());
        vibrateEnglish.setOnCheckedChangeListener((buttonView, isChecked) ->
                prefs.edit().putBoolean(KeyboardPrefs.KEY_VIB_ENGLISH, isChecked).apply());
        vibrateBackspace.setOnCheckedChangeListener((buttonView, isChecked) ->
                prefs.edit().putBoolean(KeyboardPrefs.KEY_VIB_BACKSPACE, isChecked).apply());
        vibrateDone.setOnCheckedChangeListener((buttonView, isChecked) ->
                prefs.edit().putBoolean(KeyboardPrefs.KEY_VIB_DONE, isChecked).apply());
        soundSwitch.setOnCheckedChangeListener((buttonView, isChecked) ->
                prefs.edit().putBoolean(KeyboardPrefs.KEY_SOUND, isChecked).apply());

        Button resetButton = findViewById(R.id.reset_settings);
        resetButton.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle(R.string.reset_title)
                .setMessage(R.string.reset_message)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    KeyboardPrefs.reset(prefs);
                    Toast.makeText(this, R.string.reset_done, Toast.LENGTH_SHORT).show();
                    recreate();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show());
    }

    @SuppressWarnings("deprecation")
    private void setupVersionInfo() {
        TextView versionText = findViewById(R.id.version_text);
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            long versionCode = Build.VERSION.SDK_INT >= 28
                    ? info.getLongVersionCode() : info.versionCode;
            versionText.setText(getString(R.string.version_info,
                    info.versionName, versionCode));
        } catch (Exception e) {
            versionText.setText(R.string.app_name);
        }
    }
}
