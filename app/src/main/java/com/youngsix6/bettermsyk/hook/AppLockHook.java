package com.youngsix6.bettermsyk.hook;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Base64;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.lang.reflect.Member;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/** Process foreground lock and shared local credential for app-lock and account logout. */
final class AppLockHook {
    static final String KEY_ENABLED = "appLockEnabled";
    static final String KEY_REQUIRE_LOGOUT_PIN = "logoutPinRequired";
    static final String KEY_AUTO_UNLOCK = "appLockAutoUnlock";
    static final String KEY_GRACE_TIMEOUT_MS = "appLockGraceTimeoutMs";
    static final String KEY_PASSWORD_TYPE = "privacyPasswordType";
    static final String KEY_TIME_CONFIGURED = "timePasswordConfigured";
    static final String KEY_TIME_24_HOUR = "timePassword24Hour";
    static final String KEY_TIME_OFFSET_MINUTES = "timePasswordOffsetMinutes";
    static final String KEY_TIME_TOLERANCE_MINUTES = "timePasswordToleranceMinutes";
    static final String KEY_VOLUME_PASSWORD_LENGTH = "volumePasswordLength";

    private static final String TAG = "[BetterMSYK]";
    private static final String TARGET_PACKAGE = "com.zdsoft.newsquirrel";
    private static final String SP_FILE = "system_properties";
    private static final String KEY_PIN_SALT = "privacyPinSalt";
    private static final String KEY_PIN_HASH = "privacyPinHash";
    private static final String PASSWORD_TYPE_PIN = "pin";
    private static final String PASSWORD_TYPE_TIME = "time";
    private static final String PASSWORD_TYPE_VOLUME = "volume";
    private static final int PIN_ITERATIONS = 150_000;
    private static final int PIN_MIN_LENGTH = 6;
    private static final int PIN_MAX_LENGTH = 12;
    private static final int SECURE_FLAG = WindowManager.LayoutParams.FLAG_SECURE;

    private static final Object LIFECYCLE_LOCK = new Object();
    private static final AppLockSession SESSION = new AppLockSession();
    private static final Map<Activity, Boolean> STARTED = new WeakHashMap<>();
    private static final Map<Activity, LockCover> LOCK_COVERS = new WeakHashMap<>();
    private static final Map<Activity, VolumeLockState> VOLUME_LOCK_STATES =
            new WeakHashMap<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService PIN_EXECUTOR =
            Executors.newSingleThreadExecutor();
    private static final SecureRandom RANDOM = new SecureRandom();
    private static volatile boolean initialized;

    private AppLockHook() {
    }

    static void init(ClassLoader hostLoader) {
        if (initialized) {
            return;
        }
        initialized = true;
        try {
            XposedBridge.hookMethod(
                    CompatReflect.findMethodExact(Activity.class, "onStart"),
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (param.thisObject instanceof Activity) {
                                onActivityStart((Activity) param.thisObject);
                            }
                        }
                    });
            XposedBridge.hookMethod(
                    CompatReflect.findMethodExact(Activity.class, "onPostResume"),
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (param.thisObject instanceof Activity) {
                                enforceLock((Activity) param.thisObject);
                            }
                        }
                    });
            XposedBridge.hookMethod(
                    CompatReflect.findMethodExact(
                            Activity.class, "dispatchKeyEvent", KeyEvent.class),
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (param.thisObject instanceof Activity
                                    && handleVolumeKey((Activity) param.thisObject,
                                            (KeyEvent) param.args[0])) {
                                param.setResult(true);
                            }
                        }
                    });
            XposedBridge.hookMethod(
                    CompatReflect.findMethodExact(
                            Activity.class, "onKeyDown", int.class, KeyEvent.class),
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (param.thisObject instanceof Activity
                                    && handleVolumeKey((Activity) param.thisObject,
                                            (KeyEvent) param.args[1])) {
                                param.setResult(true);
                            }
                        }
                    });
            XposedBridge.hookMethod(
                    CompatReflect.findMethodExact(Activity.class, "onStop"),
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (param.thisObject instanceof Activity) {
                                onActivityStop((Activity) param.thisObject);
                            }
                        }
                    });
            XposedBridge.hookMethod(
                    CompatReflect.findMethodExact(Activity.class, "onDestroy"),
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (param.thisObject instanceof Activity) {
                                onActivityDestroyed((Activity) param.thisObject);
                            }
                        }
                    });
            XposedBridge.hookAllMethods(Activity.class, "setContentView", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.thisObject instanceof Activity) {
                        enforceLock((Activity) param.thisObject);
                    }
                }
            });
            hookLogoutMethod(hostLoader,
                    "com.zdsoft.newsquirrel.android.activity.student.PersonCenterStuActivity");
            hookLogoutMethod(hostLoader,
                    "com.zdsoft.newsquirrel.android.activity.teacher.PersonalCenterFragment");
            ModuleLog.log(TAG + " app lock and logout PIN hooks registered");
        } catch (Throwable error) {
            ModuleLog.log(TAG + " app lock init failed: "
                    + error.getClass().getSimpleName() + ": " + error.getMessage());
        }
    }

    static boolean hasCredential(Context context) {
        SharedPreferences preferences = preferences(context);
        if (isTimePassword(preferences)) {
            return preferences.getBoolean(KEY_TIME_CONFIGURED, false);
        }
        if (isVolumePassword(preferences)) {
            int length = preferences.getInt(KEY_VOLUME_PASSWORD_LENGTH, 0);
            return hasStaticPin(preferences)
                    && length >= 4 && length <= 12;
        }
        return hasStaticPin(preferences);
    }

    static String pinSummary(Context context) {
        SharedPreferences preferences = preferences(context);
        if (isTimePassword(preferences)) {
            return "当前密码类型：时间公式；点击验证当前密码后可切换为固定 PIN";
        }
        if (isVolumePassword(preferences)) {
            return "当前密码类型：音量暗码；点击验证当前暗码后可切换为固定 PIN";
        }
        return hasStaticPin(preferences)
                ? "当前密码类型：固定 PIN；点击验证当前密码后可修改"
                : "尚未设置密码；先设置固定 PIN，之后可切换为时间公式或音量暗码";
    }

    static String timePasswordSummary(Context context) {
        SharedPreferences preferences = preferences(context);
        if (!preferences.getBoolean(KEY_TIME_CONFIGURED, false)) {
            return "未设置；与固定 PIN、音量暗码三选一，按本地时钟生成四位密码";
        }
        boolean is24Hour = preferences.getBoolean(KEY_TIME_24_HOUR, true);
        int offset = preferences.getInt(KEY_TIME_OFFSET_MINUTES, 0);
        int tolerance = preferences.getInt(KEY_TIME_TOLERANCE_MINUTES, 1);
        return (is24Hour ? "24 小时制" : "12 小时制")
                + " · 偏移 " + (offset > 0 ? "+" : "") + offset
                + " 分钟 · 允许误差 ±" + tolerance + " 分钟"
                + (isTimePassword(preferences) ? " · 当前密码类型" : " · 已配置，当前未选中");
    }

    static boolean isTimePassword(SharedPreferences preferences) {
        return PASSWORD_TYPE_TIME.equals(
                preferences.getString(KEY_PASSWORD_TYPE, PASSWORD_TYPE_PIN));
    }

    static boolean isVolumePassword(SharedPreferences preferences) {
        return PASSWORD_TYPE_VOLUME.equals(
                preferences.getString(KEY_PASSWORD_TYPE, PASSWORD_TYPE_PIN));
    }

    static String volumePasswordSummary(Context context) {
        SharedPreferences preferences = preferences(context);
        int length = preferences.getInt(KEY_VOLUME_PASSWORD_LENGTH, 0);
        if (!hasStaticPin(preferences) || length < 4 || length > 12) {
            return "未设置；录入并重复一次 4–12 次音量上/下键序列";
        }
        return "已设置 " + length
                + " 次按键 · " + (isVolumePassword(preferences)
                        ? "当前密码类型，锁屏时显示纯白页"
                        : "当前未选中");
    }

    static int minimumCredentialLength(SharedPreferences preferences) {
        return isTimePassword(preferences) || isVolumePassword(preferences)
                ? 4 : PIN_MIN_LENGTH;
    }

    static int maximumCredentialLength(SharedPreferences preferences) {
        return isTimePassword(preferences) ? 4
                : isVolumePassword(preferences) ? 12 : PIN_MAX_LENGTH;
    }

    static void showTimePasswordEditor(Activity activity, Runnable onSaved) {
        confirmCredentialChange(activity, () -> editTimePassword(activity, onSaved));
    }

    private static void editTimePassword(Activity activity, Runnable onSaved) {
        if (activity == null || activity.isFinishing()) {
            return;
        }
        SharedPreferences preferences = preferences(activity);
        LinearLayout fields = dialogFields(activity);
        addDialogHint(activity, fields,
                "请试输一次新时间密码。该密码可从时钟推算，仅适合防误触，不宜用于保护敏感内容。");

        addDialogLabel(activity, fields, "时间显示制式");
        android.widget.RadioGroup formatGroup = new android.widget.RadioGroup(activity);
        formatGroup.setOrientation(android.widget.RadioGroup.HORIZONTAL);
        android.widget.RadioButton format12 = new android.widget.RadioButton(activity);
        format12.setText("12 小时制");
        format12.setId(View.generateViewId());
        android.widget.RadioButton format24 = new android.widget.RadioButton(activity);
        format24.setText("24 小时制");
        format24.setId(View.generateViewId());
        formatGroup.addView(format12);
        formatGroup.addView(format24);
        formatGroup.check(preferences.getBoolean(KEY_TIME_24_HOUR, true)
                ? format24.getId() : format12.getId());
        LinearLayout.LayoutParams formatLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        formatLp.topMargin = dp(activity, 2);
        fields.addView(formatGroup, formatLp);

        EditText offsetInput = addNumberField(activity, fields, "偏移分钟（-1440 至 1440）", true);
        offsetInput.setText(Integer.toString(preferences.getInt(KEY_TIME_OFFSET_MINUTES, 0)));
        EditText toleranceInput = addNumberField(
                activity, fields, "允许误差分钟（0 至 60）", false);
        toleranceInput.setText(Integer.toString(
                preferences.getInt(KEY_TIME_TOLERANCE_MINUTES, 1)));
        addDialogHint(activity, fields,
                "密码由本地当前时间加偏移分钟生成，日期不参与。12 小时制小时为 01–12，24 小时制为 00–23，分钟始终两位。确认时按所选规则输入此刻结果；误差范围只用于之后的验证。");
        EditText samplePassword = addPinField(
                activity, fields, "输入此刻公式生成的 4 位密码");
        samplePassword.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4)});
        TextView status = addDialogStatus(activity, fields);

        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(preferences.getBoolean(KEY_TIME_CONFIGURED, false)
                        ? "设置时间公式密码" : "启用时间公式密码")
                .setView(scrollFields(activity, fields))
                .setNegativeButton("取消", null)
                .setPositiveButton("验证并启用", null)
                .create();
        dialog.setOnShowListener(ignored -> {
            protectPinDialog(dialog);
            Button save = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            stylePrimaryButton(activity, save);
            styleSecondaryButton(activity, dialog.getButton(AlertDialog.BUTTON_NEGATIVE));
            save.setOnClickListener(view -> {
                int offset;
                int tolerance;
                try {
                    offset = Integer.parseInt(offsetInput.getText().toString().trim());
                    tolerance = Integer.parseInt(toleranceInput.getText().toString().trim());
                } catch (NumberFormatException error) {
                    status.setText("请填写有效的分钟数");
                    return;
                }
                if (offset < -1440 || offset > 1440) {
                    status.setText("偏移分钟需在 -1440 至 1440 之间");
                    return;
                }
                if (tolerance < 0 || tolerance > 60) {
                    status.setText("允许误差需在 0 至 60 分钟之间");
                    return;
                }
                String sample = samplePassword.getText().toString();
                if (sample.length() != 4 || !digitsOnly(sample)) {
                    status.setText("请先正确输入此刻按公式生成的 4 位密码");
                    return;
                }
                boolean is24Hour = formatGroup.getCheckedRadioButtonId() == format24.getId();
                if (!currentTimePassword(is24Hour, offset).equals(sample)) {
                    status.setText("试输密码不匹配，请核对当前时间、制式和偏移");
                    return;
                }
                preferences.edit()
                        .putBoolean(KEY_TIME_CONFIGURED, true)
                        .putBoolean(KEY_TIME_24_HOUR, is24Hour)
                        .putInt(KEY_TIME_OFFSET_MINUTES, offset)
                        .putInt(KEY_TIME_TOLERANCE_MINUTES, tolerance)
                        .putString(KEY_PASSWORD_TYPE, PASSWORD_TYPE_TIME)
                        .remove(KEY_VOLUME_PASSWORD_LENGTH)
                        .remove(KEY_PIN_SALT)
                        .remove(KEY_PIN_HASH)
                        .apply();
                dialog.dismiss();
                Toast.makeText(activity, "时间公式密码已启用", Toast.LENGTH_SHORT).show();
                if (onSaved != null) {
                    onSaved.run();
                }
            });
        });
        dialog.show();
    }

    static void showVolumePasswordEditor(Activity activity, Runnable onSaved) {
        confirmCredentialChange(activity, () -> editVolumePassword(activity, onSaved));
    }

    private static void editVolumePassword(Activity activity, Runnable onSaved) {
        if (activity == null || activity.isFinishing()) {
            return;
        }
        LinearLayout fields = dialogFields(activity);
        addDialogHint(activity, fields,
                "录入 4–12 次音量上/下键，再重复输入一遍确认。序列顺序和按键方向都会保存。");
        VolumeCapture capture = addVolumeCapture(activity, fields,
                "第一次输入音量暗码");
        TextView status = addDialogStatus(activity, fields);
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle("设置音量暗码")
                .setView(scrollFields(activity, fields))
                .setNegativeButton("取消", null)
                .setPositiveButton("下一步", null)
                .create();
        final String[] firstSequence = new String[1];
        final boolean[] confirming = new boolean[1];
        dialog.setOnKeyListener((ignored, keyCode, event) -> {
            if (!isVolumeKey(keyCode)) {
                return false;
            }
            if (event != null && event.getAction() == KeyEvent.ACTION_DOWN
                    && event.getRepeatCount() == 0) {
                appendVolumeKey(capture, keyCode);
            }
            return true;
        });
        dialog.setOnShowListener(ignored -> {
            protectPinDialog(dialog);
            Button save = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            stylePrimaryButton(activity, save);
            styleSecondaryButton(activity, dialog.getButton(AlertDialog.BUTTON_NEGATIVE));
            save.setOnClickListener(view -> {
                String entered = capture.sequence.toString();
                if (entered.length() < 4 || entered.length() > 12) {
                    status.setText("暗码需要 4 至 12 次音量键按压");
                    return;
                }
                if (!confirming[0]) {
                    firstSequence[0] = entered;
                    confirming[0] = true;
                    capture.sequence.setLength(0);
                    capture.prompt.setText("再输入一次相同的音量暗码");
                    capture.display.setText("尚未输入");
                    status.setText("");
                    save.setText("确认并启用");
                    return;
                }
                if (!entered.equals(firstSequence[0])) {
                    capture.sequence.setLength(0);
                    capture.display.setText("尚未输入");
                    status.setText("两次序列不一致，请重新输入确认序列");
                    return;
                }
                save.setEnabled(false);
                status.setText("正在保存…");
                PIN_EXECUTOR.execute(() -> {
                    PinCredential credential = createCredential(firstSequence[0]);
                    MAIN.post(() -> {
                        if (!dialog.isShowing() || activity.isFinishing()) {
                            return;
                        }
                        if (credential == null) {
                            status.setText("保存失败，请重试");
                            save.setEnabled(true);
                            return;
                        }
                        preferences(activity).edit()
                                .putString(KEY_PIN_SALT, credential.salt)
                                .putString(KEY_PIN_HASH, credential.hash)
                                .putInt(KEY_VOLUME_PASSWORD_LENGTH,
                                        firstSequence[0].length())
                                .putString(KEY_PASSWORD_TYPE, PASSWORD_TYPE_VOLUME)
                                .apply();
                        dialog.dismiss();
                        Toast.makeText(activity, "音量暗码已启用", Toast.LENGTH_SHORT).show();
                        if (onSaved != null) {
                            onSaved.run();
                        }
                    });
                });
            });
        });
        dialog.show();
    }

    private static boolean hasStaticPin(SharedPreferences preferences) {
        return !preferences.getString(KEY_PIN_SALT, "").isEmpty()
                && !preferences.getString(KEY_PIN_HASH, "").isEmpty();
    }

    static long graceTimeoutMs(SharedPreferences preferences) {
        return Math.max(0L, preferences.getLong(KEY_GRACE_TIMEOUT_MS, 0L));
    }

    static String formatGraceTimeout(long timeoutMs) {
        if (timeoutMs <= 0L) {
            return "立即重新验证";
        }
        if (timeoutMs % 60_000L == 0L) {
            return (timeoutMs / 60_000L) + " 分钟";
        }
        return (timeoutMs / 1_000L) + " 秒";
    }

    static void showPinEditor(Activity activity, Runnable onSaved) {
        if (activity == null || activity.isFinishing()) {
            return;
        }
        SharedPreferences preferences = preferences(activity);
        boolean existingCredential = hasCredential(activity);
        boolean currentIsVolume = existingCredential && isVolumePassword(preferences);
        LinearLayout fields = dialogFields(activity);
        addDialogHint(activity, fields, existingCredential
                ? (currentIsVolume
                        ? "固定 PIN、时间公式密码、音量暗码三选一。先按当前音量暗码，再切换为固定 PIN。"
                        : "固定 PIN、时间公式密码、音量暗码三选一。先验证当前生效密码，再切换为固定 PIN。")
                : "设置一个 6–12 位数字固定 PIN；它将成为当前唯一生效的密码。");
        EditText currentPin = existingCredential && !currentIsVolume
                ? addPinField(activity, fields, "当前有效密码") : null;
        VolumeCapture currentVolumeCapture = currentIsVolume
                ? addVolumeCapture(activity, fields, "当前音量暗码") : null;
        if (currentPin != null) {
            currentPin.setFilters(new InputFilter[]{new InputFilter.LengthFilter(
                    maximumCredentialLength(preferences))});
        }
        EditText newPin = addPinField(activity, fields, "新 PIN（6–12 位数字）");
        EditText confirmPin = addPinField(activity, fields, "再次输入新 PIN");
        TextView status = addDialogStatus(activity, fields);

        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(existingCredential ? "切换为固定 PIN" : "设置固定 PIN")
                .setView(scrollFields(activity, fields))
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", null)
                .create();
        if (currentIsVolume) {
            listenForVolumeCapture(dialog, currentVolumeCapture);
        }
        dialog.setOnShowListener(ignored -> {
            protectPinDialog(dialog);
            Button save = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            stylePrimaryButton(activity, save);
            styleSecondaryButton(activity, dialog.getButton(AlertDialog.BUTTON_NEGATIVE));
            save.setOnClickListener(view -> {
                String next = newPin.getText().toString();
                String confirmation = confirmPin.getText().toString();
                if (!validPin(next)) {
                    status.setText("PIN 需要是 6 至 12 位数字");
                    return;
                }
                if (!next.equals(confirmation)) {
                    status.setText("两次输入的 PIN 不一致");
                    return;
                }
                String old = !existingCredential ? ""
                        : currentIsVolume ? currentVolumeCapture.sequence.toString()
                        : currentPin.getText().toString();
                save.setEnabled(false);
                status.setText("正在保存…");
                PIN_EXECUTOR.execute(() -> {
                    boolean oldMatches = !existingCredential
                            || verifyCredential(preferences, old);
                    PinCredential credential = oldMatches ? createCredential(next) : null;
                    MAIN.post(() -> {
                        if (!dialog.isShowing() || activity.isFinishing()) {
                            return;
                        }
                        if (!oldMatches) {
                            status.setText("当前有效密码不正确");
                            save.setEnabled(true);
                            return;
                        }
                        if (credential == null) {
                            status.setText("PIN 保存失败，请重试");
                            save.setEnabled(true);
                            return;
                        }
                        preferences.edit()
                                .putString(KEY_PIN_SALT, credential.salt)
                                .putString(KEY_PIN_HASH, credential.hash)
                                .putString(KEY_PASSWORD_TYPE, PASSWORD_TYPE_PIN)
                                .remove(KEY_VOLUME_PASSWORD_LENGTH)
                                .apply();
                        dialog.dismiss();
                        Toast.makeText(activity, "固定 PIN 已设为当前密码", Toast.LENGTH_SHORT).show();
                        if (onSaved != null) {
                            onSaved.run();
                        }
                    });
                });
            });
        });
        dialog.show();
    }

    static void onAppLockChanged(boolean enabled) {
        synchronized (LIFECYCLE_LOCK) {
            SESSION.reset(!enabled);
        }
        if (enabled) {
            enforceAllStartedActivities();
        } else {
            removeAllLockCovers();
        }
    }

    private static void enforceLock(Activity activity) {
        if (!isTarget(activity)) {
            return;
        }
        SharedPreferences preferences = preferences(activity);
        boolean enabled = preferences.getBoolean(KEY_ENABLED, false);
        boolean locked;
        synchronized (LIFECYCLE_LOCK) {
            locked = enabled && hasCredential(activity) && !SESSION.isAuthenticated();
        }
        if (locked) {
            installLockCover(activity);
        } else {
            removeLockCover(activity);
        }
    }

    private static void onActivityStart(Activity activity) {
        if (!isTarget(activity)) {
            return;
        }
        synchronized (LIFECYCLE_LOCK) {
            if (STARTED.isEmpty()) {
                SESSION.enterForeground(
                        SystemClock.elapsedRealtime(), graceTimeoutMs(preferences(activity)));
            }
            STARTED.put(activity, Boolean.TRUE);
        }
        enforceLock(activity);
    }

    private static void onActivityStop(Activity activity) {
        if (!isTarget(activity)) {
            return;
        }
        synchronized (LIFECYCLE_LOCK) {
            if (STARTED.remove(activity) != null && STARTED.isEmpty()) {
                SESSION.leaveForeground(
                        SystemClock.elapsedRealtime(), activity.isChangingConfigurations());
            }
        }
        synchronized (VOLUME_LOCK_STATES) {
            VOLUME_LOCK_STATES.remove(activity);
        }
        invalidateCoverVerification(activity);
    }

    private static void onActivityDestroyed(Activity activity) {
        if (!isTarget(activity)) {
            return;
        }
        onActivityStop(activity);
        removeLockCover(activity);
    }

    private static void enforceAllStartedActivities() {
        ArrayList<Activity> activities;
        synchronized (LIFECYCLE_LOCK) {
            activities = new ArrayList<>(STARTED.keySet());
        }
        for (Activity activity : activities) {
            if (activity != null) {
                enforceLock(activity);
            }
        }
    }

    private static void installLockCover(Activity activity) {
        if (activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        LockCover existing;
        synchronized (LOCK_COVERS) {
            existing = LOCK_COVERS.get(activity);
        }
        if (existing != null && !existing.stopped && existing.view.getParent() != null) {
            if (existing.view.getParent() instanceof ViewGroup) {
                protectBehindCover((ViewGroup) existing.view.getParent(), existing);
            }
            return;
        }
        View content = activity.findViewById(android.R.id.content);
        if (!(content instanceof ViewGroup)) {
            return;
        }

        if (isVolumePassword(preferences(activity))) {
            View whiteCover = new View(activity);
            whiteCover.setClickable(true);
            whiteCover.setFocusableInTouchMode(true);
            whiteCover.setBackgroundColor(Color.WHITE);
            whiteCover.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            addLockCover(activity, (ViewGroup) content, new LockCover(whiteCover));
            synchronized (VOLUME_LOCK_STATES) {
                VOLUME_LOCK_STATES.put(activity, new VolumeLockState(
                        preferences(activity).getInt(KEY_VOLUME_PASSWORD_LENGTH, 0)));
            }
            return;
        }

        FrameLayout cover = new FrameLayout(activity);
        cover.setClickable(true);
        cover.setFocusableInTouchMode(true);
        cover.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xffeaf2ec, 0xfff7f9f7}));
        LockCover state = new LockCover(cover);
        int accent = accentColor(activity);

        LinearLayout panel = new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER_HORIZONTAL);
        panel.setPadding(dp(activity, 28), dp(activity, 26),
                dp(activity, 28), dp(activity, 28));
        GradientDrawable panelBackground = new GradientDrawable();
        panelBackground.setColor(Color.WHITE);
        panelBackground.setCornerRadius(dp(activity, 24));
        panelBackground.setStroke(dp(activity, 1), 0xffe1eae3);
        panel.setElevation(dp(activity, 6));
        panel.setBackground(panelBackground);

        TextView badge = new TextView(activity);
        SharedPreferences credentialPreferences = preferences(activity);
        boolean timePassword = isTimePassword(credentialPreferences);
        badge.setText(timePassword ? "时间公式" : "固定 PIN");
        badge.setTextSize(12);
        badge.setTextColor(accent);
        badge.setTypeface(Typeface.DEFAULT_BOLD);
        badge.setGravity(Gravity.CENTER);
        badge.setPadding(dp(activity, 16), dp(activity, 7),
                dp(activity, 16), dp(activity, 7));
        GradientDrawable badgeBackground = new GradientDrawable();
        badgeBackground.setColor(softAccent(accent));
        badgeBackground.setCornerRadius(dp(activity, 20));
        badge.setBackground(badgeBackground);
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        badgeLp.bottomMargin = dp(activity, 16);
        panel.addView(badge, badgeLp);

        TextView title = new TextView(activity);
        title.setText("应用已锁定");
        title.setTextColor(0xff26392c);
        title.setTextSize(24);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        panel.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView message = new TextView(activity);
        message.setText(timePassword
                ? "输入当前时间公式密码以继续使用"
                : "输入固定 PIN 以继续使用");
        message.setTextColor(0xff627267);
        message.setTextSize(14);
        message.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams messageLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        messageLp.topMargin = dp(activity, 8);
        panel.addView(message, messageLp);

        EditText pinInput = newPinInput(activity,
                timePassword ? "输入 4 位时间密码" : "输入固定 PIN");
        pinInput.setFilters(new InputFilter[]{new InputFilter.LengthFilter(
                maximumCredentialLength(credentialPreferences))});
        LinearLayout.LayoutParams inputLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        inputLp.topMargin = dp(activity, 20);
        panel.addView(pinInput, inputLp);

        TextView status = new TextView(activity);
        status.setTextColor(0xffb3261e);
        status.setTextSize(13);
        status.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statusLp.topMargin = dp(activity, 10);
        status.setMinHeight(dp(activity, 20));
        panel.addView(status, statusLp);

        Button unlock = new Button(activity);
        unlock.setText("解锁");
        stylePrimaryButton(activity, unlock);
        LinearLayout.LayoutParams unlockLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        unlockLp.topMargin = dp(activity, 6);
        panel.addView(unlock, unlockLp);
        boolean autoUnlock = preferences(activity).getBoolean(KEY_AUTO_UNLOCK, false);
        if (autoUnlock) {
            unlock.setVisibility(View.GONE);
        }
        unlock.setOnClickListener(view -> verifyLockPin(
                activity, state, pinInput, status, unlock));
        pinInput.setOnEditorActionListener((view, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                verifyLockPin(activity, state, pinInput, status, unlock);
                return true;
            }
            return false;
        });
        if (autoUnlock) {
            final Runnable[] pendingCheck = new Runnable[1];
            pinInput.addTextChangedListener(new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence value, int start, int count, int after) {
                }

                @Override
                public void onTextChanged(CharSequence value, int start, int before, int count) {
                    if (pendingCheck[0] != null) {
                        MAIN.removeCallbacks(pendingCheck[0]);
                        pendingCheck[0] = null;
                    }
                    status.setText("");
                    if (value.length() < minimumCredentialLength(
                            preferences(activity))) {
                        return;
                    }
                    String candidate = value.toString();
                    pendingCheck[0] = () -> {
                        if (!isActiveCover(activity, state) || !unlock.isEnabled()
                                || !candidate.equals(pinInput.getText().toString())) {
                            return;
                        }
                        status.setText("正在验证…");
                        verifyCredentialAsync(preferences(activity), candidate, valid -> {
                            if (!isActiveCover(activity, state)
                                    || !candidate.equals(pinInput.getText().toString())) {
                                return;
                            }
                            if (valid) {
                                completeUnlock();
                            } else {
                                status.setText(timePassword
                                        ? "时间密码不匹配，请核对当前时间和偏移"
                                        : "PIN 不匹配，可继续输入或修改");
                            }
                        });
                    };
                    MAIN.postDelayed(pendingCheck[0], 300L);
                }

                @Override
                public void afterTextChanged(Editable value) {
                }
            });
        }

        FrameLayout.LayoutParams panelLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER);
        panelLp.leftMargin = dp(activity, 24);
        panelLp.rightMargin = dp(activity, 24);
        cover.addView(scrollFields(activity, panel), panelLp);
        addLockCover(activity, (ViewGroup) content, state);
    }

    private static void verifyLockPin(
            Activity activity, LockCover cover, EditText input, TextView status, Button button) {
        if (!isActiveCover(activity, cover) || !button.isEnabled()) {
            return;
        }
        String candidate = input.getText().toString();
        SharedPreferences preferences = preferences(activity);
        if (!validCredential(preferences, candidate)) {
            status.setText(isTimePassword(preferences)
                    ? "请输入 4 位时间公式密码" : "请输入 6 至 12 位数字 PIN");
            return;
        }
        button.setEnabled(false);
        status.setText("正在验证…");
        verifyCredentialAsync(preferences, candidate, valid -> {
            if (!isActiveCover(activity, cover)) {
                return;
            }
            button.setEnabled(true);
            if (!candidate.equals(input.getText().toString())) {
                status.setText("");
                return;
            }
            if (valid) {
                completeUnlock();
            } else {
                input.setText("");
                status.setText("密码不正确，请重试");
            }
        });
    }

    private static void removeAllLockCovers() {
        ArrayList<LockCover> covers;
        synchronized (LOCK_COVERS) {
            covers = new ArrayList<>(LOCK_COVERS.values());
            LOCK_COVERS.clear();
        }
        synchronized (VOLUME_LOCK_STATES) {
            VOLUME_LOCK_STATES.clear();
        }
        for (LockCover cover : covers) {
            detachCover(cover);
        }
    }

    private static void removeLockCover(Activity activity) {
        LockCover cover;
        synchronized (LOCK_COVERS) {
            cover = LOCK_COVERS.remove(activity);
        }
        synchronized (VOLUME_LOCK_STATES) {
            VOLUME_LOCK_STATES.remove(activity);
        }
        detachCover(cover);
    }

    private static boolean handleVolumeKey(Activity activity, KeyEvent event) {
        if (!isTarget(activity) || event == null || !isVolumeKey(event.getKeyCode())) {
            return false;
        }
        LockCover cover;
        synchronized (LOCK_COVERS) {
            cover = LOCK_COVERS.get(activity);
        }
        SharedPreferences preferences = preferences(activity);
        if (!isActiveCover(activity, cover) || !isVolumePassword(preferences)) {
            return false;
        }
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
            VolumeLockState state;
            String candidate = null;
            synchronized (VOLUME_LOCK_STATES) {
                state = VOLUME_LOCK_STATES.get(activity);
                if (state == null) {
                    state = new VolumeLockState(
                            preferences.getInt(KEY_VOLUME_PASSWORD_LENGTH, 0));
                    VOLUME_LOCK_STATES.put(activity, state);
                }
                if (!state.checking && state.expectedLength >= 4
                        && state.expectedLength <= 12) {
                    state.sequence.append(volumeKeyCharacter(event.getKeyCode()));
                    if (state.sequence.length() == state.expectedLength) {
                        state.checking = true;
                        candidate = state.sequence.toString();
                    }
                }
            }
            if (candidate != null) {
                String submitted = candidate;
                verifyCredentialAsync(preferences, submitted, valid -> {
                    if (!isActiveCover(activity, cover)) {
                        return;
                    }
                    if (valid) {
                        completeUnlock();
                    } else {
                        synchronized (VOLUME_LOCK_STATES) {
                            VolumeLockState current = VOLUME_LOCK_STATES.get(activity);
                            if (current != null) {
                                current.sequence.setLength(0);
                                current.checking = false;
                            }
                        }
                    }
                });
            }
        }
        return true;
    }

    private static boolean isVolumeKey(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_VOLUME_UP
                || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN;
    }

    private static char volumeKeyCharacter(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_VOLUME_UP ? 'U' : 'D';
    }

    private static void addLockCover(Activity activity, ViewGroup content, LockCover cover) {
        removeLockCover(activity);
        content.addView(cover.view, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        protectBehindCover(content, cover);
        cover.view.requestFocus();
        synchronized (LOCK_COVERS) {
            LOCK_COVERS.put(activity, cover);
        }
    }

    private static void protectBehindCover(ViewGroup content, LockCover cover) {
        float elevation = 0f;
        for (int i = 0; i < content.getChildCount(); i++) {
            View sibling = content.getChildAt(i);
            if (sibling == cover.view) {
                continue;
            }
            elevation = Math.max(elevation, sibling.getZ());
            int importance = sibling.getImportantForAccessibility();
            if (importance != View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS) {
                cover.originalAccessibility.put(sibling, importance);
                sibling.setImportantForAccessibility(
                        View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            }
        }
        cover.view.setElevation(elevation + dp(content.getContext(), 24));
    }

    private static boolean isActiveCover(Activity activity, LockCover cover) {
        if (cover == null || cover.stopped || cover.view.getParent() == null
                || activity.isFinishing() || activity.isDestroyed()) {
            return false;
        }
        synchronized (LOCK_COVERS) {
            return LOCK_COVERS.get(activity) == cover;
        }
    }

    private static void invalidateCoverVerification(Activity activity) {
        synchronized (LOCK_COVERS) {
            LockCover cover = LOCK_COVERS.get(activity);
            if (cover != null) {
                cover.stopped = true;
            }
        }
    }

    private static void completeUnlock() {
        synchronized (LIFECYCLE_LOCK) {
            SESSION.reset(true);
        }
        removeAllLockCovers();
    }

    private static void detachCover(LockCover cover) {
        if (cover == null) {
            return;
        }
        if (cover.view.getParent() instanceof ViewGroup) {
            ((ViewGroup) cover.view.getParent()).removeView(cover.view);
        }
        for (Map.Entry<View, Integer> entry : cover.originalAccessibility.entrySet()) {
            View sibling = entry.getKey();
            if (sibling.getImportantForAccessibility()
                    == View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS) {
                sibling.setImportantForAccessibility(entry.getValue());
            }
        }
        cover.originalAccessibility.clear();
    }

    private static void confirmCredentialChange(Activity activity, Runnable onSuccess) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        if (hasCredential(activity)) {
            confirmCredential(activity, "验证当前密码", onSuccess);
        } else {
            onSuccess.run();
        }
    }

    static void confirmCredential(Activity activity, String titleText, Runnable onSuccess) {
        if (activity == null || activity.isFinishing() || !hasCredential(activity)) {
            return;
        }
        SharedPreferences preferences = preferences(activity);
        if (isVolumePassword(preferences)) {
            showVolumeVerificationDialog(activity, titleText, onSuccess);
            return;
        }
        boolean timePassword = isTimePassword(preferences);
        LinearLayout fields = dialogFields(activity);
        addDialogHint(activity, fields, "输入当前生效的密码后继续。");
        EditText input = addPinField(activity, fields,
                timePassword ? "4 位时间公式密码" : "固定 PIN");
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(
                maximumCredentialLength(preferences))});
        TextView status = addDialogStatus(activity, fields);
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(titleText)
                .setView(scrollFields(activity, fields))
                .setNegativeButton("取消", null)
                .setPositiveButton("验证", null)
                .create();
        dialog.setOnShowListener(ignored -> {
            protectPinDialog(dialog);
            Button verify = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            stylePrimaryButton(activity, verify);
            styleSecondaryButton(activity, dialog.getButton(AlertDialog.BUTTON_NEGATIVE));
            verify.setOnClickListener(view -> {
                String candidate = input.getText().toString();
                if (!validCredential(preferences, candidate)) {
                    status.setText(timePassword
                            ? "请输入 4 位时间公式密码" : "请输入 6 至 12 位数字 PIN");
                    return;
                }
                verify.setEnabled(false);
                status.setText("正在验证…");
                verifyCredentialAsync(preferences, candidate, valid -> {
                    if (!dialog.isShowing() || activity.isFinishing()) {
                        return;
                    }
                    if (valid) {
                        dialog.dismiss();
                        onSuccess.run();
                    } else {
                        input.setText("");
                        status.setText("密码不正确，请重试");
                        verify.setEnabled(true);
                    }
                });
            });
        });
        dialog.show();
    }

    private static void showVolumeVerificationDialog(
            Activity activity, String titleText, Runnable onSuccess) {
        SharedPreferences preferences = preferences(activity);
        int expectedLength = preferences.getInt(KEY_VOLUME_PASSWORD_LENGTH, 0);
        if (expectedLength < 4 || expectedLength > 12) {
            return;
        }
        LinearLayout fields = dialogFields(activity);
        addDialogHint(activity, fields, "按下当前音量暗码以继续，不显示按键内容。");
        TextView status = addDialogStatus(activity, fields);
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(titleText)
                .setView(fields)
                .setNegativeButton("取消", null)
                .create();
        StringBuilder sequence = new StringBuilder(expectedLength);
        final boolean[] checking = new boolean[1];
        dialog.setOnKeyListener((ignored, keyCode, event) -> {
            if (!isVolumeKey(keyCode)) {
                return false;
            }
            if (event != null && event.getAction() == KeyEvent.ACTION_DOWN
                    && event.getRepeatCount() == 0 && !checking[0]) {
                sequence.append(volumeKeyCharacter(keyCode));
                if (sequence.length() == expectedLength) {
                    checking[0] = true;
                    String candidate = sequence.toString();
                    verifyCredentialAsync(preferences, candidate, valid -> {
                        if (!dialog.isShowing() || activity.isFinishing()) {
                            return;
                        }
                        if (valid) {
                            dialog.dismiss();
                            onSuccess.run();
                        } else {
                            sequence.setLength(0);
                            checking[0] = false;
                            status.setText("暗码不正确，请重试");
                        }
                    });
                }
            }
            return true;
        });
        dialog.setOnShowListener(ignored -> {
            protectPinDialog(dialog);
            styleSecondaryButton(activity, dialog.getButton(AlertDialog.BUTTON_NEGATIVE));
        });
        dialog.show();
    }

    private static void hookLogoutMethod(ClassLoader loader, String className) {
        Class<?> target = XposedHelpers.findClassIfExists(className, loader);
        if (target == null) {
            ModuleLog.log(TAG + " logout PIN target not found: " + className);
            return;
        }
        try {
            XposedBridge.hookMethod(
                    CompatReflect.findMethodExact(target, "logout"),
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            Object receiver = param.thisObject;
                            Activity activity = activityOf(receiver);
                            if (activity == null) {
                                return;
                            }
                            SharedPreferences preferences = preferences(activity);
                            if (!preferences.getBoolean(KEY_REQUIRE_LOGOUT_PIN, false)) {
                                return;
                            }
                            param.setResult(null);
                            if (!hasCredential(activity)) {
                                Toast.makeText(activity,
                                        "请先在隐私设置中设置密码",
                                        Toast.LENGTH_LONG).show();
                                return;
                            }
                            Member method = param.method;
                            Object[] args = param.args.clone();
                            String title = isTimePassword(preferences)
                                    ? "退出账户验证时间公式密码"
                                    : isVolumePassword(preferences)
                                            ? "退出账户音量暗码验证"
                                            : "退出账户验证固定 PIN";
                            confirmCredential(activity, title, () -> {
                                try {
                                    XposedBridge.invokeOriginalMethod(method, receiver, args);
                                } catch (Throwable error) {
                                    ModuleLog.log(TAG + " verified logout failed: "
                                            + error.getClass().getSimpleName());
                                }
                            });
                        }
                    });
            ModuleLog.log(TAG + " logout PIN hook registered: " + target.getSimpleName());
        } catch (Throwable error) {
            ModuleLog.log(TAG + " logout PIN hook failed for " + target.getSimpleName()
                    + ": " + error.getClass().getSimpleName());
        }
    }

    private static Activity activityOf(Object receiver) {
        if (receiver instanceof Activity) {
            return (Activity) receiver;
        }
        try {
            Object activity = XposedHelpers.callMethod(receiver, "getActivity");
            return activity instanceof Activity ? (Activity) activity : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void verifyCredentialAsync(
            SharedPreferences preferences, String candidate, PinResult callback) {
        PIN_EXECUTOR.execute(() -> {
            boolean valid = verifyCredential(preferences, candidate);
            MAIN.post(() -> callback.onResult(valid));
        });
    }

    private static boolean verifyCredential(
            SharedPreferences preferences, String candidate) {
        if (!validCredential(preferences, candidate)) {
            return false;
        }
        if (!isTimePassword(preferences)) {
            return verifyPin(preferences, candidate);
        }
        if (!preferences.getBoolean(KEY_TIME_CONFIGURED, false)) {
            return false;
        }
        int tolerance = Math.max(0, Math.min(60,
                preferences.getInt(KEY_TIME_TOLERANCE_MINUTES, 1)));
        int offset = Math.max(-1440, Math.min(1440,
                preferences.getInt(KEY_TIME_OFFSET_MINUTES, 0)));
        boolean is24Hour = preferences.getBoolean(KEY_TIME_24_HOUR, true);
        Calendar now = Calendar.getInstance();
        int minuteOfDay = now.get(Calendar.HOUR_OF_DAY) * 60
                + now.get(Calendar.MINUTE) + offset;
        for (int delta = -tolerance; delta <= tolerance; delta++) {
            if (candidate.equals(timePasswordForMinute(
                    minuteOfDay + delta, is24Hour))) {
                return true;
            }
        }
        return false;
    }

    private static String timePasswordForMinute(int minuteOfDay, boolean is24Hour) {
        int normalized = ((minuteOfDay % 1440) + 1440) % 1440;
        int hour = normalized / 60;
        int minute = normalized % 60;
        if (!is24Hour) {
            hour %= 12;
            if (hour == 0) {
                hour = 12;
            }
        }
        return String.format(Locale.US, "%02d%02d", hour, minute);
    }

    private static String currentTimePassword(boolean is24Hour, int offset) {
        Calendar now = Calendar.getInstance();
        int minuteOfDay = now.get(Calendar.HOUR_OF_DAY) * 60
                + now.get(Calendar.MINUTE) + offset;
        return timePasswordForMinute(minuteOfDay, is24Hour);
    }

    private static boolean verifyPin(SharedPreferences preferences, String candidate) {
        try {
            String saltValue = preferences.getString(KEY_PIN_SALT, "");
            String hashValue = preferences.getString(KEY_PIN_HASH, "");
            if (saltValue.isEmpty() || hashValue.isEmpty()) {
                return false;
            }
            byte[] salt = Base64.decode(saltValue, Base64.NO_WRAP);
            byte[] expected = Base64.decode(hashValue, Base64.NO_WRAP);
            byte[] actual = derive(candidate, salt);
            boolean matches = MessageDigest.isEqual(expected, actual);
            java.util.Arrays.fill(actual, (byte) 0);
            java.util.Arrays.fill(expected, (byte) 0);
            java.util.Arrays.fill(salt, (byte) 0);
            return matches;
        } catch (Throwable error) {
            ModuleLog.log(TAG + " PIN verification failed: "
                    + error.getClass().getSimpleName());
            return false;
        }
    }

    private static PinCredential createCredential(String pin) {
        try {
            byte[] salt = new byte[16];
            RANDOM.nextBytes(salt);
            byte[] hash = derive(pin, salt);
            PinCredential credential = new PinCredential(
                    Base64.encodeToString(salt, Base64.NO_WRAP),
                    Base64.encodeToString(hash, Base64.NO_WRAP));
            java.util.Arrays.fill(salt, (byte) 0);
            java.util.Arrays.fill(hash, (byte) 0);
            return credential;
        } catch (Throwable error) {
            ModuleLog.log(TAG + " PIN creation failed: "
                    + error.getClass().getSimpleName());
            return null;
        }
    }

    private static byte[] derive(String pin, byte[] salt) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(
                pin.toCharArray(), salt, PIN_ITERATIONS, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(spec).getEncoded();
        } finally {
            spec.clearPassword();
        }
    }

    private static boolean validPin(String pin) {
        if (pin == null || pin.length() < PIN_MIN_LENGTH || pin.length() > PIN_MAX_LENGTH) {
            return false;
        }
        for (int index = 0; index < pin.length(); index++) {
            if (pin.charAt(index) < '0' || pin.charAt(index) > '9') {
                return false;
            }
        }
        return true;
    }

    private static boolean validCredential(
            SharedPreferences preferences, String candidate) {
        if (candidate == null) {
            return false;
        }
        if (isVolumePassword(preferences)) {
            int expectedLength = preferences.getInt(KEY_VOLUME_PASSWORD_LENGTH, 0);
            if (candidate.length() != expectedLength || expectedLength < 4
                    || expectedLength > 12) {
                return false;
            }
            for (int index = 0; index < candidate.length(); index++) {
                char key = candidate.charAt(index);
                if (key != 'U' && key != 'D') {
                    return false;
                }
            }
            return true;
        }
        int min = minimumCredentialLength(preferences);
        int max = maximumCredentialLength(preferences);
        if (candidate.length() < min || candidate.length() > max) {
            return false;
        }
        return digitsOnly(candidate);
    }

    private static boolean digitsOnly(String value) {
        if (value == null || value.isEmpty()) {
            return false;
        }
        for (int index = 0; index < value.length(); index++) {
            if (value.charAt(index) < '0' || value.charAt(index) > '9') {
                return false;
            }
        }
        return true;
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(SP_FILE, Context.MODE_PRIVATE);
    }

    private static boolean isTarget(Activity activity) {
        return activity != null && TARGET_PACKAGE.equals(activity.getPackageName());
    }

    private static LinearLayout dialogFields(Activity activity) {
        LinearLayout fields = new LinearLayout(activity);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(dp(activity, 24), dp(activity, 8),
                dp(activity, 24), dp(activity, 4));
        return fields;
    }

    private static View scrollFields(Activity activity, LinearLayout fields) {
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(fields);
        return scroll;
    }

    private static void addDialogHint(
            Activity activity, LinearLayout parent, String message) {
        TextView hint = new TextView(activity);
        hint.setText(message);
        hint.setTextColor(0xff65756a);
        hint.setTextSize(13);
        hint.setLineSpacing(0, 1.12f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(activity, 8);
        parent.addView(hint, lp);
    }

    private static TextView addDialogLabel(
            Activity activity, LinearLayout parent, String message) {
        TextView label = new TextView(activity);
        label.setText(message);
        label.setTextColor(0xff26392c);
        label.setTextSize(14);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(activity, 8);
        parent.addView(label, lp);
        return label;
    }

    private static VolumeCapture addVolumeCapture(
            Activity activity, LinearLayout parent, String promptText) {
        TextView prompt = new TextView(activity);
        prompt.setText(promptText);
        prompt.setTextColor(0xff26392c);
        prompt.setTextSize(14);
        prompt.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams promptLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        promptLp.topMargin = dp(activity, 8);
        parent.addView(prompt, promptLp);

        TextView display = new TextView(activity);
        display.setText("尚未输入");
        display.setTextColor(0xff26392c);
        display.setTextSize(20);
        display.setGravity(Gravity.CENTER);
        display.setMinHeight(dp(activity, 52));
        display.setPadding(dp(activity, 10), dp(activity, 10),
                dp(activity, 10), dp(activity, 10));
        display.setBackground(pinInputBackground(activity, false));
        LinearLayout.LayoutParams displayLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        displayLp.topMargin = dp(activity, 6);
        parent.addView(display, displayLp);

        Button clear = new Button(activity);
        clear.setText("清空序列");
        styleSecondaryButton(activity, clear);
        LinearLayout.LayoutParams clearLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clearLp.gravity = Gravity.END;
        clearLp.topMargin = dp(activity, 4);
        parent.addView(clear, clearLp);
        VolumeCapture capture = new VolumeCapture(prompt, display);
        clear.setOnClickListener(view -> {
            capture.sequence.setLength(0);
            display.setText("尚未输入");
        });
        return capture;
    }

    private static void listenForVolumeCapture(Dialog dialog, VolumeCapture capture) {
        dialog.setOnKeyListener((ignored, keyCode, event) -> {
            if (!isVolumeKey(keyCode)) {
                return false;
            }
            if (event != null && event.getAction() == KeyEvent.ACTION_DOWN
                    && event.getRepeatCount() == 0) {
                appendVolumeKey(capture, keyCode);
            }
            return true;
        });
    }

    private static void appendVolumeKey(VolumeCapture capture, int keyCode) {
        if (capture.sequence.length() >= 12) {
            return;
        }
        capture.sequence.append(volumeKeyCharacter(keyCode));
        StringBuilder visible = new StringBuilder(capture.sequence.length() * 2);
        for (int index = 0; index < capture.sequence.length(); index++) {
            if (index > 0) {
                visible.append(' ');
            }
            visible.append(capture.sequence.charAt(index) == 'U' ? '↑' : '↓');
        }
        capture.display.setText(visible.toString());
    }

    private static EditText addNumberField(
            Activity activity, LinearLayout parent, String hint, boolean signed) {
        EditText input = new EditText(activity);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_NUMBER
                | (signed ? InputType.TYPE_NUMBER_FLAG_SIGNED : 0));
        input.setImeOptions(EditorInfo.IME_ACTION_DONE);
        input.setHint(hint);
        input.setTextColor(0xff26392c);
        input.setHintTextColor(0xff89978d);
        input.setTextSize(16);
        input.setGravity(Gravity.CENTER);
        input.setPadding(dp(activity, 16), dp(activity, 11),
                dp(activity, 16), dp(activity, 11));
        input.setBackground(pinInputBackground(activity, false));
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(signed ? 5 : 2)});
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(activity, 7);
        parent.addView(input, lp);
        return input;
    }

    private static EditText addPinField(
            Activity activity, LinearLayout parent, String hint) {
        EditText input = newPinInput(activity, hint);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(activity, 8);
        parent.addView(input, lp);
        return input;
    }

    private static EditText newPinInput(Activity activity, String hint) {
        EditText input = new EditText(activity);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setImeOptions(EditorInfo.IME_ACTION_DONE);
        input.setHint(hint);
        input.setTextColor(0xff26392c);
        input.setHintTextColor(0xff89978d);
        input.setTextSize(20);
        input.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        input.setGravity(Gravity.CENTER);
        input.setLetterSpacing(0.16f);
        input.setPadding(dp(activity, 16), dp(activity, 14),
                dp(activity, 16), dp(activity, 14));
        input.setBackground(pinInputBackground(activity, false));
        input.setOnFocusChangeListener((view, focused) ->
                view.setBackground(pinInputBackground(activity, focused)));
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(PIN_MAX_LENGTH)});
        return input;
    }

    private static GradientDrawable pinInputBackground(Context context, boolean focused) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(0xfffbfcfb);
        background.setCornerRadius(dp(context, 13));
        background.setStroke(dp(context, focused ? 2 : 1),
                focused ? accentColor(context) : 0xffd8e2da);
        return background;
    }

    private static void stylePrimaryButton(Activity activity, Button button) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(accentColor(activity));
        background.setCornerRadius(dp(activity, 13));
        button.setBackground(background);
        button.setTextColor(Color.WHITE);
        button.setTextSize(16);
        button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setAllCaps(false);
        button.setMinHeight(dp(activity, 48));
        button.setPadding(dp(activity, 20), dp(activity, 8),
                dp(activity, 20), dp(activity, 8));
    }

    private static void styleSecondaryButton(Activity activity, Button button) {
        if (button == null) {
            return;
        }
        GradientDrawable background = new GradientDrawable();
        background.setColor(softAccent(accentColor(activity)));
        background.setCornerRadius(dp(activity, 13));
        button.setBackground(background);
        button.setTextColor(accentColor(activity));
        button.setTextSize(15);
        button.setAllCaps(false);
        button.setMinHeight(dp(activity, 48));
    }

    private static int accentColor(Context context) {
        return ThemeColorHook.readPalette(context).accent;
    }

    private static int softAccent(int accent) {
        return Color.rgb(
                255 - Math.round((255 - Color.red(accent)) * 0.12f),
                255 - Math.round((255 - Color.green(accent)) * 0.12f),
                255 - Math.round((255 - Color.blue(accent)) * 0.12f));
    }

    private static TextView addDialogStatus(Activity activity, LinearLayout parent) {
        TextView status = new TextView(activity);
        status.setTextColor(0xffb3261e);
        status.setTextSize(13);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(activity, 6);
        parent.addView(status, lp);
        return status;
    }

    private static void protectPinDialog(AlertDialog dialog) {
        if (dialog.getWindow() != null) {
            dialog.getWindow().addFlags(SECURE_FLAG);
        }
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    private interface PinResult {
        void onResult(boolean valid);
    }

    private static final class VolumeCapture {
        final StringBuilder sequence = new StringBuilder();
        final TextView prompt;
        final TextView display;

        VolumeCapture(TextView prompt, TextView display) {
            this.prompt = prompt;
            this.display = display;
        }
    }

    private static final class VolumeLockState {
        final StringBuilder sequence = new StringBuilder();
        final int expectedLength;
        boolean checking;

        VolumeLockState(int expectedLength) {
            this.expectedLength = expectedLength;
        }
    }

    private static final class LockCover {
        final View view;
        final Map<View, Integer> originalAccessibility = new IdentityHashMap<>();
        boolean stopped;

        LockCover(View view) {
            this.view = view;
        }
    }

    private static final class PinCredential {
        final String salt;
        final String hash;

        PinCredential(String salt, String hash) {
            this.salt = salt;
            this.hash = hash;
        }
    }
}
