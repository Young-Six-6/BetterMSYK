package com.youngsix6.bettermsyk.hook;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.view.Window;
import android.view.WindowManager;

import java.util.Map;
import java.util.WeakHashMap;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** Applies optional recents-preview and screen-capture privacy to host activities. */
final class RecentsPrivacyHook {
    static final String KEY_HIDE_RECENTS = "hideRecentsPreviewEnabled";
    static final String KEY_BLOCK_CAPTURE = "blockScreenCaptureEnabled";

    private static final String TAG = "[BetterMSYK]";
    private static final String TARGET_PACKAGE = "com.zdsoft.newsquirrel";
    private static final String SP_FILE = "system_properties";
    private static final int SECURE_FLAG = WindowManager.LayoutParams.FLAG_SECURE;
    private static final Map<Activity, ActivityState> STATES = new WeakHashMap<>();
    private static volatile boolean initialized;

    private RecentsPrivacyHook() {
    }

    static void init() {
        if (initialized) {
            return;
        }
        initialized = true;
        try {
            XposedBridge.hookMethod(
                    CompatReflect.findMethodExact(Activity.class, "onCreate", Bundle.class),
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (param.thisObject instanceof Activity) {
                                apply((Activity) param.thisObject);
                            }
                        }
                    });
            XposedBridge.hookMethod(
                    CompatReflect.findMethodExact(Activity.class, "onPostResume"),
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (param.thisObject instanceof Activity) {
                                apply((Activity) param.thisObject);
                            }
                        }
                    });
            XposedBridge.hookMethod(
                    CompatReflect.findMethodExact(Activity.class, "onDestroy"),
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (param.thisObject instanceof Activity) {
                                synchronized (STATES) {
                                    STATES.remove((Activity) param.thisObject);
                                }
                            }
                        }
                    });
            ModuleLog.log(TAG + " recents privacy hooks registered");
        } catch (Throwable error) {
            ModuleLog.log(TAG + " recents privacy hook init failed: "
                    + error.getClass().getSimpleName() + ": " + error.getMessage());
        }
    }

    static boolean supportsRecentsOnlyPrivacy() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU;
    }

    static String enabledRecentsSummary() {
        return supportsRecentsOnlyPrivacy()
                ? "隐藏多任务页预览，使用系统占位画面，不影响其它截图场景"
                : "旧系统通过 FLAG_SECURE 隐藏预览，同时阻止截图、录屏和投屏";
    }

    static String disabledRecentsSummary() {
        return "多任务页正常显示应用内容预览";
    }

    static void apply(Activity activity) {
        if (activity == null || !TARGET_PACKAGE.equals(activity.getPackageName())
                || activity.getWindow() == null) {
            return;
        }
        try {
            SharedPreferences preferences = activity.getSharedPreferences(
                    SP_FILE, Activity.MODE_PRIVATE);
            boolean hideRecents = preferences.getBoolean(KEY_HIDE_RECENTS, false);
            boolean blockCapture = preferences.getBoolean(KEY_BLOCK_CAPTURE, false);
            boolean secure = blockCapture
                    || (hideRecents && !supportsRecentsOnlyPrivacy());
            Window window = activity.getWindow();
            ActivityState state = stateFor(activity);

            applySecureFlag(window, state, secure);
            if (supportsRecentsOnlyPrivacy() && (hideRecents || state.recentsManaged)) {
                activity.setRecentsScreenshotEnabled(!hideRecents);
                state.recentsManaged = hideRecents;
            }
        } catch (Throwable error) {
            ModuleLog.log(TAG + " recents privacy apply failed: "
                    + error.getClass().getSimpleName() + ": " + error.getMessage());
        }
    }

    private static ActivityState stateFor(Activity activity) {
        synchronized (STATES) {
            ActivityState state = STATES.get(activity);
            if (state == null) {
                state = new ActivityState();
                STATES.put(activity, state);
            }
            return state;
        }
    }

    private static void applySecureFlag(
            Window window, ActivityState state, boolean secure) {
        boolean currentSecure = (window.getAttributes().flags & SECURE_FLAG) != 0;
        if (secure) {
            if (!state.secureManaged) {
                state.originallySecure = currentSecure;
                state.secureManaged = true;
            }
            if (!currentSecure) {
                window.addFlags(SECURE_FLAG);
            }
        } else if (state.secureManaged) {
            if (state.originallySecure) {
                window.addFlags(SECURE_FLAG);
            } else {
                window.clearFlags(SECURE_FLAG);
            }
            state.secureManaged = false;
        }
    }

    private static final class ActivityState {
        boolean secureManaged;
        boolean originallySecure;
        boolean recentsManaged;
    }
}
