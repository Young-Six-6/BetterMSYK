package com.youngsix6.bettermsyk.hook;

import android.app.Activity;
import android.app.UiModeManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.content.res.ColorStateList;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.View;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.TextView;
import android.widget.EditText;
import android.widget.ImageView;

import androidx.webkit.WebSettingsCompat;
import androidx.webkit.WebViewFeature;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * App-local forced dark mode for the target application's light-themed views.
 * Android's per-app night mode selects the night configuration; Force Dark is
 * explicitly enabled on the target view tree and WebViews.
 */
public final class DarkModeHook {

    private static final String TAG = "[BetterMSYK]";
    private static final String TARGET_PACKAGE = "com.zdsoft.newsquirrel";
    private static final String REPORT_CARD_DETAIL =
            "com.zdsoft.newsquirrel.android.activity.student.StudentReportCardDetailActivity";
    private static final String REPORT_SOFTWARE_LAYER = "bettermsyk.reportSoftwareLayer";
    private static final String WISDOM_BACKGROUND = "bettermsyk.wisdomBackground";
    private static final String WISDOM_ROOT = "bettermsyk.wisdomRoot";
    private static final String WISDOM_TEXT = "bettermsyk.wisdomText";
    private static final String RESULT_ICON_FILTER = "bettermsyk.resultIconFilter";
    private static final String TEACHER_HOME_ART = "bettermsyk.teacherHomeArt";
    static final int TEACHER_ART_DIM = 0xff454d55;
    private static final String TEACHER_SHORTCUT_ART = "bettermsyk.teacherShortcutArt";
    private static final String TEACHER_HOME_TABS = "bettermsyk.teacherHomeTabs";
    private static final String TEACHER_RESULT_ROW = "bettermsyk.teacherResultRow";
    private static final String TEACHER_ROW_SHADOW = "bettermsyk.teacherRowShadow";
    private static final String CLASSROOM_ROOT = "bettermsyk.classroomRoot";
    private static final String CLASSROOM_CHIP_COLOR = "bettermsyk.classroomChipColor";
    private static final String CLASSROOM_TAB_BACKGROUND = "bettermsyk.classroomTabBackground";
    private static final String TEACHER_DRAFT_ACTION = "bettermsyk.teacherDraftAction";
    private static final String HOMEWORK_CARD = "bettermsyk.homeworkCard";
    private static final String LOGIN_BACKGROUND = "bettermsyk.loginBackground";
    private static final String LOGIN_INPUT_COLORS = "bettermsyk.loginInputColors";
    private static final String HOMEWORK_CARD_BACKGROUND = "bettermsyk.homeworkCardBackground";
    private static final class HomeworkCardStyle {
        final Drawable background;
        final Drawable foreground;

        HomeworkCardStyle(View card) {
            background = card.getBackground();
            foreground = card.getForeground();
        }
    }
    private static final String SP_FILE = "system_properties";
    static final String KEY_FORCE_DARK = "forceDarkModeEnabled";
    static final String KEY_FOLLOW_SYSTEM = "forceDarkFollowSystem";
    private static final String KEY_SYSTEM_DARK = "forceDarkSystemState";
    private static volatile boolean hooksInitialized;
    private static volatile String lastDiagnostic = "";
    private static final ColorMatrixColorFilter PDF_DARK_FILTER =
            new ColorMatrixColorFilter(new float[]{
                    -0.86f, 0, 0, 0, 250,
                    0, -0.86f, 0, 0, 250,
                    0, 0, -0.86f, 0, 250,
                    0, 0, 0, 1, 0
            });
    private static final String PDF_DISPLAY_STATE = "bettermsyk.pdfDisplayState";

    private static final class PdfDisplayState {
        final Drawable background;
        final int layerType;

        PdfDisplayState(View view) {
            background = view.getBackground();
            layerType = view.getLayerType();
        }
    }

    private DarkModeHook() {
    }

    public static void init(ClassLoader hostLoader) {
        if (hooksInitialized) {
            return;
        }
        hooksInitialized = true;
        try {
            hookPdfDrawing(hostLoader);
        } catch (Throwable t) {
            ModuleLog.log(TAG + " PDF dark hook failed: " + t.getClass().getSimpleName());
        }
        try {
            hookHomeworkCards();
            hookTeacherResultPages(hostLoader);
            hookClassroomTabs(hostLoader);
        } catch (Throwable t) {
            ModuleLog.log(TAG + " homework card dark hook failed: " + t.getClass().getSimpleName());
        }
        try {
            Class<?> wisdom = XposedHelpers.findClass(
                    "com.zdsoft.newsquirrel.android.fragment.studentNewVersion.homepage.StudentWisdomFragment",
                    hostLoader);
            XposedBridge.hookAllMethods(wisdom, "onCreateView", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.getResult() instanceof View) {
                        View root = (View) param.getResult();
                        XposedHelpers.setAdditionalInstanceField(root, WISDOM_ROOT, Boolean.TRUE);
                        root.post(() -> ThemeArtworkTint.markWisdom(root));
                        applyToViewTree(root, isEnabled(root.getContext()));
                        root.getViewTreeObserver().addOnPreDrawListener(() -> {
                            if (root.isShown()) {
                                applyWisdomBackgrounds(root, isEnabled(root.getContext()));
                            }
                            return true;
                        });
                        ModuleLog.log(TAG + " wisdom palette attached");
                    }
                }
            });
        } catch (Throwable t) {
            ModuleLog.log(TAG + " wisdom dark hook failed: " + t.getClass().getSimpleName());
        }
        try {
            hookViewRootForceDark();
        } catch (Throwable t) {
            XposedBridge.log(TAG + " ViewRoot force-dark hook failed: "
                    + t.getClass().getSimpleName() + ": " + t.getMessage());
        }
        try {
            hookWebViews();
        } catch (Throwable t) {
            XposedBridge.log(TAG + " WebView dark hooks failed: "
                    + t.getClass().getSimpleName() + ": " + t.getMessage());
        }
        try {
            XposedBridge.hookAllMethods(
                    Activity.class, "onCreate", new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            enableHardwareAccelerationIfNeeded(param.thisObject);
                        }
                    });
            XposedBridge.hookAllMethods(
                    Activity.class, "onResume", new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            applyIfTarget(param.thisObject);
                        }
                    });
            XposedBridge.hookAllMethods(
                    Activity.class, "onConfigurationChanged",
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            applyIfTarget(param.thisObject);
                        }
                    });
            XposedBridge.hookAllMethods(
                    Activity.class, "onPostResume", new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            applyIfTarget(param.thisObject);
                        }
                    });
            XposedBridge.hookAllMethods(
                    Activity.class, "setContentView", new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            applyIfTarget(param.thisObject);
                        }
                    });
            XposedBridge.log(TAG + " DarkModeHook lifecycle hooks registered.");
        } catch (Throwable t) {
            XposedBridge.log(TAG + " DarkModeHook init failed: "
                    + t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    private static void hookViewRootForceDark() throws Throwable {
        Class<?> viewRootClass = XposedHelpers.findClass(
                "android.view.ViewRootImpl", null);
        XposedBridge.hookAllMethods(
                viewRootClass, "updateForceDarkMode", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        forceRendererDarkMode(param.thisObject);
                    }
                });
        XposedBridge.log(TAG + " ViewRoot force-dark renderer hook registered.");
    }

    private static void hookTeacherResultPages(ClassLoader hostLoader) {
        String[] pages = {
                ".android.activity.teacher.homework.correcting.HomeworkCorrectingFragmentTeacher",
                ".android.activity.teacher.homework.result.HomeworkResultFragmentTeacher",
                ".android.activity.teacher.homework.grade.GradeHomeworkFragment"
        };
        for (String name : pages) {
            Class<?> page = XposedHelpers.findClassIfExists(TARGET_PACKAGE + name, hostLoader);
            if (page == null) {
                continue;
            }
            XposedBridge.hookAllMethods(page, "onCreateView", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (!(param.getResult() instanceof View)) {
                        return;
                    }
                    View root = (View) param.getResult();
                    XposedHelpers.setAdditionalInstanceField(root, WISDOM_ROOT, Boolean.TRUE);
                    root.post(() -> {
                        if (root.isAttachedToWindow()) {
                            applyWisdomBackgrounds(root, isEnabled(root.getContext()));
                        }
                    });
                    ModuleLog.log(TAG + " teacher result palette attached: " + page.getSimpleName());
                }
            });
        }
    }

    private static void hookClassroomTabs(ClassLoader hostLoader) {
        Class<?> classroom = XposedHelpers.findClassIfExists(
                TARGET_PACKAGE + ".android.activity.teacher.classroom.ClassRoomFragmentTeacher",
                hostLoader);
        if (classroom == null) {
            return;
        }
        XposedHelpers.findAndHookMethod(classroom, "onClick", View.class, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                View clicked = (View) param.args[0];
                if (clicked == null || !(isHostView(clicked, "btn_classroom_normal")
                        || isHostView(clicked, "btn_classroom_faraway"))) {
                    return;
                }
                Object root = XposedHelpers.callMethod(param.thisObject, "getView");
                if (root instanceof View) {
                    View view = (View) root;
                    applyWisdomBackgrounds(view, isEnabled(view.getContext()));
                }
            }
        });
    }

    private static void hookHomeworkCards() {
        XposedHelpers.findAndHookMethod(LayoutInflater.class, "inflate",
                int.class, ViewGroup.class, boolean.class, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (Boolean.TRUE.equals(param.args[2])
                                || !(param.getResult() instanceof View)) {
                            return;
                        }
                        View item = (View) param.getResult();
                        if (!TARGET_PACKAGE.equals(item.getContext().getPackageName())) {
                            return;
                        }
                        String layout;
                        try {
                            layout = item.getResources().getResourceEntryName((int) param.args[0]);
                        } catch (android.content.res.Resources.NotFoundException e) {
                            return;
                        }
                        View card;
                        ThemeArtworkTint.markLayout(item, layout);
                        ThemeWidgetTint.apply(item, isEnabled(item.getContext()));
                        if ("fragment_teacher_main_new".equals(layout)) {
                            markTeacherHomeArtwork(item);
                        }
                        if ("fragment_teacher_classroom".equals(layout)) {
                            XposedHelpers.setAdditionalInstanceField(item, CLASSROOM_ROOT, Boolean.TRUE);
                            XposedHelpers.setAdditionalInstanceField(item, TEACHER_HOME_ART, Boolean.TRUE);
                        }
                        switch (layout) {
                            case "fragment_teacher_classroom":
                            case "fragment_teacher_main":
                            case "fragment_teacher_main_new":
                            case "fragment_teacher_main_homework_result":
                            case "fragment_teacher_main_homework_unreview":
                            case "fragment_teacher_gardener":
                            case "fragment_teacher_topic_circle":
                            case "fragment_teacher_homework_result":
                            case "fragment_grade_homework":
                            case "fragment_teacher_main_homework_result_parent":
                            case "item_teacher_topic_circle":
                            case "item_teacher_main_homework_unreview":
                            case "teacher_homework_content_finished_item":
                            case "teacher_homework_content_correcting_item":
                            case "teacher_homework_result_item":
                            case "item_grade_homework_report":
                            case "teacher_homework_content_result_group_item":
                            case "teacher_homework_content_result_student_item":
                            case "t_hw_adpt_daifabu_item":
                                if ("t_hw_adpt_daifabu_item".equals(layout)) {
                                    markTeacherDraftActions(item);
                                }
                                if ("teacher_homework_content_correcting_item".equals(layout)
                                        || "item_grade_homework_report".equals(layout)) {
                                    XposedHelpers.setAdditionalInstanceField(
                                            item, TEACHER_RESULT_ROW, Boolean.TRUE);
                                }
                                XposedHelpers.setAdditionalInstanceField(item, WISDOM_ROOT, Boolean.TRUE);
                                applyWisdomBackgrounds(item, isEnabled(item.getContext()));
                                return;
                            case "item_new_homework":
                            case "item_new_homework_tab":
                            case "item_dpg_homework_tab":
                                card = item instanceof ViewGroup ? ((ViewGroup) item).getChildAt(0) : null;
                                break;
                            case "item_ddz_homework_tab":
                            case "item_yjs_homework_tab":
                            case "item_student_score_homework":
                                card = item;
                                break;
                            default:
                                return;
                        }
                        if (card != null) {
                            XposedHelpers.setAdditionalInstanceField(card, HOMEWORK_CARD, Boolean.TRUE);
                            applyHomeworkCard(card, isEnabled(card.getContext()));
                        }
                    }
                });
    }

    private static void applyHomeworkCard(View card, boolean enabled) {
        Object original = XposedHelpers.getAdditionalInstanceField(card, HOMEWORK_CARD_BACKGROUND);
        if (!enabled && original instanceof HomeworkCardStyle) {
            HomeworkCardStyle style = (HomeworkCardStyle) original;
            card.setBackground(style.background);
            card.setForeground(style.foreground);
            XposedHelpers.removeAdditionalInstanceField(card, HOMEWORK_CARD_BACKGROUND);
        } else if (enabled && original == null && card.getBackground() instanceof GradientDrawable) {
            Drawable background = card.getBackground();
            Drawable.ConstantState state = background.getConstantState();
            if (state != null) {
                GradientDrawable dark =
                        (GradientDrawable) state.newDrawable(card.getResources()).mutate();
                dark.setColor(0xff212424);
                dark.setStroke(0, Color.TRANSPARENT);
                GradientDrawable outline =
                        (GradientDrawable) state.newDrawable(card.getResources()).mutate();
                outline.setColor(Color.TRANSPARENT);
                int strokeWidth = Math.max(1, Math.round(card.getResources().getDisplayMetrics().density));
                outline.setStroke(strokeWidth, 0xff4d5357);
                XposedHelpers.setAdditionalInstanceField(
                        card, HOMEWORK_CARD_BACKGROUND, new HomeworkCardStyle(card));
                card.setBackground(dark);
                card.setForeground(card.getForeground() == null ? outline
                        : new android.graphics.drawable.LayerDrawable(
                                new Drawable[]{card.getForeground(), outline}));
            }
        }
    }

    private static void hookPdfDrawing(ClassLoader hostLoader) {
        Class<?> pdf = XposedHelpers.findClass(
                "com.github.barteksc.pdfviewer.PDFView", hostLoader);
        XposedBridge.hookAllMethods(pdf, "onDraw", new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                View view = (View) param.thisObject;
                boolean enabled = isEnabled(view.getContext());
                applyPdfSurface(view, enabled);
                Object pagePaint = enabled ? XposedHelpers.getObjectField(view, "paint") : null;
                if (pagePaint instanceof Paint) {
                    Paint paint = (Paint) pagePaint;
                    param.setObjectExtra("pdfPaint", paint);
                    param.setObjectExtra("pdfFilter", paint.getColorFilter());
                    paint.setColorFilter(PDF_DARK_FILTER);
                }
            }

            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                Paint paint = (Paint) param.getObjectExtra("pdfPaint");
                if (paint != null) {
                    paint.setColorFilter((ColorFilter) param.getObjectExtra("pdfFilter"));
                }
            }
        });
    }

    private static void applyPdfSurface(View view, boolean enabled) {
        PdfDisplayState state = (PdfDisplayState) XposedHelpers
                .getAdditionalInstanceField(view, PDF_DISPLAY_STATE);
        if (view.isForceDarkAllowed()) {
            view.setForceDarkAllowed(false);
        }
        if (enabled && state == null) {
            XposedHelpers.setAdditionalInstanceField(
                    view, PDF_DISPLAY_STATE, new PdfDisplayState(view));
            view.setLayerType(View.LAYER_TYPE_NONE, null);
            view.setBackground(new ColorDrawable(0xff1f1f1f));
            view.invalidate();
        } else if (!enabled && state != null) {
            XposedHelpers.removeAdditionalInstanceField(view, PDF_DISPLAY_STATE);
            view.setLayerType(state.layerType, null);
            view.setBackground(state.background);
            view.invalidate();
        }
    }

    private static void hookWebViews() {
        XposedBridge.hookAllConstructors(
                WebView.class, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        configureWebView((WebView) param.thisObject);
                    }
                });
        XC_MethodHook beforeLoad = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                configureWebView((WebView) param.thisObject);
            }
        };
        XposedBridge.hookAllMethods(WebView.class, "loadUrl", beforeLoad);
        XposedBridge.hookAllMethods(
                WebView.class, "loadData", beforeLoad);
        XposedBridge.hookAllMethods(
                WebView.class, "loadDataWithBaseURL", beforeLoad);
        XposedBridge.hookAllMethods(WebView.class, "postUrl", beforeLoad);
        XposedBridge.log(TAG + " WebView dark-mode hooks registered.");
    }

    private static void configureWebView(WebView webView) {
        try {
            Context context = webView.getContext();
            if (!TARGET_PACKAGE.equals(context.getPackageName())) {
                return;
            }
            WebSettings settings = webView.getSettings();
            boolean enabled = isEnabled(context);
            // Select the API using the host app's target SDK.
            int targetSdk = context.getApplicationInfo().targetSdkVersion;
            if (targetSdk >= Build.VERSION_CODES.TIRAMISU) {
                if (WebViewFeature.isFeatureSupported(
                        WebViewFeature.ALGORITHMIC_DARKENING)) {
                    WebSettingsCompat.setAlgorithmicDarkeningAllowed(
                            settings, enabled);
                }
            } else if (WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK)) {
                if (enabled && WebViewFeature.isFeatureSupported(
                        WebViewFeature.FORCE_DARK_STRATEGY)) {
                    // Prefer Chromium's user-agent darkening over the default
                    // web-theme-only strategy, which leaves authored light CSS.
                    WebSettingsCompat.setForceDarkStrategy(
                            settings,
                            WebSettingsCompat
                                    .DARK_STRATEGY_USER_AGENT_DARKENING_ONLY);
                }
                WebSettingsCompat.setForceDark(settings, enabled
                        ? WebSettingsCompat.FORCE_DARK_ON
                        : WebSettingsCompat.FORCE_DARK_OFF);
            }
        } catch (Throwable t) {
            ModuleLog.log(TAG + " WebView dark configuration failed: "
                    + t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    /**
     * AppCompat.Light in the target APK does not declare the framework theme
     * forceDarkAllowed attribute. View flags alone therefore cannot enable the
     * renderer-wide Force Dark pass. Override the per-window renderer setting
     * after the framework recalculates it for uiMode/theme changes.
     */
    private static void forceRendererDarkMode(Object viewRoot) {
        try {
            Object rawContext = XposedHelpers.getObjectField(viewRoot, "mContext");
            if (!(rawContext instanceof Context)) {
                return;
            }
            Context context = (Context) rawContext;
            if (!TARGET_PACKAGE.equals(context.getPackageName())) {
                return;
            }

            int nightMode = context.getResources().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK;
            boolean enabled = isEnabled(context)
                    && nightMode == Configuration.UI_MODE_NIGHT_YES;
            Object attachInfo = XposedHelpers.getObjectField(
                    viewRoot, "mAttachInfo");
            Object renderer = XposedHelpers.getObjectField(
                    attachInfo, "mThreadedRenderer");
            if (renderer == null) {
                logRendererState("renderer=null night=" + nightMode
                        + " enabled=" + enabled);
                return;
            }

            boolean changed = Boolean.TRUE.equals(
                    XposedHelpers.callMethod(renderer, "setForceDark", enabled));
            if (changed) {
                Object rootView = XposedHelpers.callMethod(viewRoot, "getView");
                XposedHelpers.callMethod(viewRoot, "invalidateWorld", rootView);
            }
            logRendererState("rendererForceDark=" + enabled
                    + " changed=" + changed + " night=" + nightMode);
        } catch (Throwable t) {
            ModuleLog.log(TAG + " renderer forced dark failed: "
                    + t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    private static void logRendererState(String state) {
        if (!state.equals(lastDiagnostic)) {
            lastDiagnostic = state;
            ModuleLog.log(TAG + " " + state);
        }
    }

    static boolean isEnabled(Context context) {
        if (followsSystem(context)) {
            return (context.getResources().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        }
        return preferences(context).getBoolean(KEY_FORCE_DARK, false);
    }

    static boolean followsSystem(Context context) {
        return preferences(context).getBoolean(KEY_FOLLOW_SYSTEM, false);
    }

    static boolean isDisplayPreference(String key) {
        return KEY_FORCE_DARK.equals(key) || KEY_FOLLOW_SYSTEM.equals(key)
                || KEY_SYSTEM_DARK.equals(key);
    }

    static boolean setFollowSystem(Activity activity, boolean follow) {
        return changeMode(activity, KEY_FOLLOW_SYSTEM, follow);
    }

    /** Applies the app-local mode and persists the module switch state. */
    static boolean setEnabled(Context context, boolean enabled) {
        return changeMode(context, KEY_FORCE_DARK, enabled);
    }

    private static boolean changeMode(Context context, String key, boolean value) {
        if (context == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            ModuleLog.log(TAG + " forced dark requires Android 12 or later");
            return false;
        }

        SharedPreferences preferences = preferences(context);
        boolean existed = preferences.contains(key);
        boolean previous = preferences.getBoolean(key, false);
        boolean previousEnabled = isEnabled(context);
        boolean persisted = preferences.edit().putBoolean(key, value).commit();
        if (!persisted) {
            ModuleLog.log(TAG + " failed to persist forced dark setting");
        } else if (applyMode(context, null)) {
            return true;
        }
        SharedPreferences.Editor rollback = preferences.edit();
        if (existed) {
            rollback.putBoolean(key, previous);
        } else {
            rollback.remove(key);
        }
        if (!rollback.commit()) {
            ModuleLog.log(TAG + " failed to persist restored dark setting");
        }
        if (persisted && !applyMode(context, previousEnabled)) {
            ModuleLog.log(TAG + " failed to restore application night mode or view state");
        }
        return false;
    }

    private static boolean applyMode(Context context, Boolean rollbackEnabled) {
        try {
            UiModeManager uiModeManager =
                    (UiModeManager) context.getSystemService(Context.UI_MODE_SERVICE);
            if (uiModeManager == null) {
                throw new IllegalStateException("UiModeManager unavailable");
            }
            boolean follow = followsSystem(context);
            boolean manual = preferences(context).getBoolean(KEY_FORCE_DARK, false);
            int mode = follow ? UiModeManager.MODE_NIGHT_AUTO
                    : manual ? UiModeManager.MODE_NIGHT_YES : UiModeManager.MODE_NIGHT_NO;
            uiModeManager.setApplicationNightMode(mode);
            boolean enabled = rollbackEnabled != null ? rollbackEnabled : isEnabled(context);
            if (context instanceof Activity) {
                Activity activity = (Activity) context;
                applyToActivity(activity, enabled);
                if (!follow && rollbackEnabled == null && enabled && activity.getWindow() != null
                        && !activity.getWindow().getDecorView()
                        .isHardwareAccelerated()) {
                    // Force Dark is not rendered by software-only windows.
                    // Recreate once so onCreate can request a hardware window
                    // before the Activity installs its content view.
                    activity.recreate();
                }
            }
            ModuleLog.log(TAG + " forced dark "
                    + (enabled ? "enabled" : "disabled"));
            return true;
        } catch (Throwable t) {
            ModuleLog.log(TAG + " set forced dark failed: "
                    + t.getClass().getSimpleName() + ": " + t.getMessage());
            return false;
        }
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(SP_FILE, Context.MODE_PRIVATE);
    }

    private static void enableHardwareAccelerationIfNeeded(Object instance) {
        if (!(instance instanceof Activity)
                || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return;
        }
        Activity activity = (Activity) instance;
        try {
            if (!TARGET_PACKAGE.equals(activity.getPackageName())
                    || !isEnabled(activity)) {
                return;
            }
            Window window = activity.getWindow();
            if (window != null) {
                window.addFlags(
                        WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED);
                ModuleLog.log(TAG + " requested hardware window for forced dark: "
                        + activity.getClass().getName());
            }
        } catch (Throwable t) {
            ModuleLog.log(TAG + " hardware window request failed: "
                    + t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    private static void applyIfTarget(Object instance) {
        if (!(instance instanceof Activity)) {
            return;
        }
        Activity activity = (Activity) instance;
        try {
            if (!TARGET_PACKAGE.equals(activity.getPackageName())) {
                return;
            }
            applyToActivity(activity, isEnabled(activity));
        } catch (Throwable t) {
            ModuleLog.log(TAG + " apply forced dark failed: "
                    + t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    private static void applyToActivity(Activity activity, boolean enabled) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q
                || activity.isFinishing() || activity.getWindow() == null) {
            return;
        }
        View decor = activity.getWindow().getDecorView();
        if (followsSystem(activity)) {
            preferences(activity).edit().putBoolean(KEY_SYSTEM_DARK, enabled).apply();
        }
        applyReportCardLayer(activity, enabled);
        applyToViewTree(decor, enabled);
        applyLoginPalette(activity, enabled);
        TypedValue lightThemeValue = new TypedValue();
        boolean hasLightTheme = activity.getTheme().resolveAttribute(
                android.R.attr.isLightTheme, lightThemeValue, true);
        boolean lightTheme = hasLightTheme && lightThemeValue.data != 0;
        int nightMode = activity.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK;
        String diagnostic = "activity=" + activity.getClass().getSimpleName()
                + " enabled=" + enabled
                + " uiNight=" + nightMode
                + " isLightTheme=" + lightTheme
                + " rootForceDark=" + decor.isForceDarkAllowed()
                + " hwAccel=" + decor.isHardwareAccelerated();
        if (!diagnostic.equals(lastDiagnostic)) {
            lastDiagnostic = diagnostic;
            ModuleLog.log(TAG + " force-dark state " + diagnostic);
        }
        // Activity.onResume is reached through super.onResume(), before the
        // concrete Activity finishes its own callback. Reapply after that
        // callback and after any content replacement has reached the UI queue.
        decor.post(() -> {
            if (!activity.isFinishing() && !activity.isDestroyed()
                    && activity.getWindow() != null) {
                boolean currentEnabled = isEnabled(activity);
                applyReportCardLayer(activity, currentEnabled);
                View currentDecor = activity.getWindow().getDecorView();
                applyToViewTree(currentDecor, currentEnabled);
                applyLoginPalette(activity, currentEnabled);
                ThemeColorHook.applyNavigation(activity, currentEnabled);
                ThemeArtworkTint.apply(activity, currentEnabled);
                ThemeWidgetTint.apply(currentDecor, currentEnabled);
            }
        });
    }

    private static void applyLoginPalette(Activity activity, boolean enabled) {
        if (!(TARGET_PACKAGE + ".android.activity.LoginActivity")
                .equals(activity.getClass().getName())) {
            return;
        }
        View root = activity.findViewById(activity.getResources().getIdentifier(
                "layout_root", "id", TARGET_PACKAGE));
        if (root == null) {
            return;
        }
        Object original = XposedHelpers.getAdditionalInstanceField(root, LOGIN_BACKGROUND);
        Drawable background = root.getBackground();
        if (enabled && original == null && background != null
                && background.getConstantState() != null) {
            Drawable dark = background.getConstantState()
                    .newDrawable(root.getResources()).mutate();
            dark.setColorFilter(0xff252d36, PorterDuff.Mode.MULTIPLY);
            XposedHelpers.setAdditionalInstanceField(root, LOGIN_BACKGROUND, background);
            root.setBackground(dark);
        } else if (!enabled && original instanceof Drawable) {
            root.setBackground((Drawable) original);
            XposedHelpers.removeAdditionalInstanceField(root, LOGIN_BACKGROUND);
        }
        applyLoginInputColors(root, enabled);
    }

    private static void applyLoginInputColors(View view, boolean enabled) {
        if (view instanceof EditText) {
            EditText input = (EditText) view;
            Object original = XposedHelpers.getAdditionalInstanceField(input, LOGIN_INPUT_COLORS);
            if (enabled) {
                if (original == null) {
                    XposedHelpers.setAdditionalInstanceField(input, LOGIN_INPUT_COLORS,
                            new ColorStateList[]{input.getTextColors(), input.getHintTextColors()});
                    input.setTextColor(0xfff2f4f6);
                    input.setHintTextColor(0xffaeb9c5);
                }
                input.setForceDarkAllowed(false);
            } else if (original instanceof ColorStateList[]) {
                ColorStateList[] colors = (ColorStateList[]) original;
                input.setTextColor(colors[0]);
                input.setHintTextColor(colors[1]);
                XposedHelpers.removeAdditionalInstanceField(input, LOGIN_INPUT_COLORS);
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int index = 0; index < group.getChildCount(); index++) {
                applyLoginInputColors(group.getChildAt(index), enabled);
            }
        }
    }

    private static void applyReportCardLayer(Activity activity, boolean enabled) {
        if (!REPORT_CARD_DETAIL.equals(activity.getClass().getName())) {
            return;
        }
        int scrollId = activity.getResources().getIdentifier(
                "scroll_view", "id", TARGET_PACKAGE);
        View scroll = activity.findViewById(scrollId);
        if (scroll == null) {
            return;
        }
        if (enabled && scroll.getLayerType() == View.LAYER_TYPE_SOFTWARE) {
            XposedHelpers.setAdditionalInstanceField(
                    scroll, REPORT_SOFTWARE_LAYER, Boolean.TRUE);
            scroll.setLayerType(View.LAYER_TYPE_NONE, null);
        } else if (!enabled && XposedHelpers.removeAdditionalInstanceField(
                scroll, REPORT_SOFTWARE_LAYER) != null
                && scroll.getLayerType() == View.LAYER_TYPE_NONE) {
            scroll.setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        }
    }

    private static void applyToViewTree(View view, boolean enabled) {
        if (Boolean.TRUE.equals(XposedHelpers.getAdditionalInstanceField(view, HOMEWORK_CARD))) {
            applyHomeworkCard(view, enabled);
        }
        if (Boolean.TRUE.equals(XposedHelpers.getAdditionalInstanceField(view, WISDOM_ROOT))) {
            applyWisdomBackgrounds(view, enabled);
            return;
        }
        view.setForceDarkAllowed(enabled);
        if (view instanceof WebView) {
            configureWebView((WebView) view);
        }
        if ("com.github.barteksc.pdfviewer.PDFView".equals(view.getClass().getName())) {
            applyPdfSurface(view, enabled);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int index = 0; index < group.getChildCount(); index++) {
                applyToViewTree(group.getChildAt(index), enabled);
            }
        }
    }

    private static void applyWisdomBackgrounds(View view, boolean enabled) {
        if (Boolean.TRUE.equals(XposedHelpers.getAdditionalInstanceField(view, CLASSROOM_ROOT))) {
            applyClassroomTabs(view, enabled);
        }
        if (view.getClass().getName().equals(TARGET_PACKAGE + ".android.customview.CheckTextGroupView")
                && (isHostView(view, "subject_group") || isHostView(view, "grade_group"))) {
            applyClassroomChipText(view, enabled);
        }
        if (Boolean.TRUE.equals(XposedHelpers.getAdditionalInstanceField(view, TEACHER_RESULT_ROW))) {
            applyTeacherResultShadow(view, enabled);
        }
        if (view instanceof ImageView && Boolean.TRUE.equals(
                XposedHelpers.getAdditionalInstanceField(view, TEACHER_SHORTCUT_ART))) {
            applyTeacherShortcutArt((ImageView) view, enabled);
        }
        boolean homeTabs = view.getClass().getName().equals(
                "com.google.android.material.tabs.TabLayout")
                && view.getId() != View.NO_ID && view.getId() != 0
                && view.getId() == view.getResources().getIdentifier("tab_homework", "id", TARGET_PACKAGE);
        if (homeTabs) {
            applyTeacherHomeTabs(view, enabled);
        }
        if (view.isForceDarkAllowed()) {
            view.setForceDarkAllowed(false);
        }
        Object original = XposedHelpers.getAdditionalInstanceField(view, WISDOM_BACKGROUND);
        if (!enabled && original instanceof Drawable) {
            view.setBackground((Drawable) original);
            XposedHelpers.removeAdditionalInstanceField(view, WISDOM_BACKGROUND);
        } else if (enabled && original == null) {
            Drawable background = view.getBackground();
            Integer color = null;
            if (background instanceof ColorDrawable) {
                color = ((ColorDrawable) background).getColor();
            } else if (background instanceof GradientDrawable
                    && ((GradientDrawable) background).getColor() != null) {
                color = ((GradientDrawable) background).getColor().getDefaultColor();
            }
            int questionCard = view.getResources().getIdentifier(
                    "question_close_rl", "id", TARGET_PACKAGE);
            int caseCard = view.getResources().getIdentifier(
                    "typical_case_close_rl", "id", TARGET_PACKAGE);
            boolean closedCard = view.getId() != View.NO_ID && view.getId() != 0
                    && (view.getId() == questionCard || view.getId() == caseCard);
            android.view.ViewParent parent = view.getParent();
            boolean resultCard = parent instanceof View
                    && parent.getClass().getName().endsWith(".ShadowContainer")
                    && (containsHostView(view, "progress_avg1")
                    || containsHostView(view, "teacher_homework_content_correcting_item_progress"));
            if (background != null && Boolean.TRUE.equals(
                    XposedHelpers.getAdditionalInstanceField(view, TEACHER_DRAFT_ACTION))) {
                StateListDrawable action = new StateListDrawable();
                action.addState(new int[]{android.R.attr.state_pressed}, new ColorDrawable(0xff374d60));
                action.addState(new int[]{android.R.attr.state_focused}, new ColorDrawable(0xff374d60));
                action.addState(new int[0], new ColorDrawable(0xff2b333a));
                XposedHelpers.setAdditionalInstanceField(view, WISDOM_BACKGROUND, background);
                view.setBackground(action);
            } else if (background != null && Boolean.TRUE.equals(
                    XposedHelpers.getAdditionalInstanceField(view, TEACHER_HOME_ART))
                    && background.getConstantState() != null) {
                Drawable dark = background.getConstantState()
                        .newDrawable(view.getResources()).mutate();
                dark.setColorFilter(TEACHER_ART_DIM, PorterDuff.Mode.MULTIPLY);
                XposedHelpers.setAdditionalInstanceField(view, WISDOM_BACKGROUND, background);
                view.setBackground(dark);
            } else if (background != null && (homeTabs || view.getClass().getName().equals(
                    "com.google.android.material.appbar.AppBarLayout"))) {
                XposedHelpers.setAdditionalInstanceField(view, WISDOM_BACKGROUND, background);
                view.setBackground(new ColorDrawable(homeTabs ? 0xff292c2f : 0xff181818));
            } else if (background != null && (closedCard || resultCard || isLightNeutral(color))) {
                Drawable.ConstantState state = background.getConstantState();
                if (state != null || resultCard) {
                    Drawable replacement;
                    if (resultCard) {
                        GradientDrawable surface = new GradientDrawable();
                        surface.setCornerRadius(12 * view.getResources().getDisplayMetrics().density);
                        replacement = surface;
                    } else {
                        replacement = state.newDrawable(view.getResources()).mutate();
                    }
                    int darkColor = closedCard || resultCard || color == Color.WHITE
                            ? 0xff292c2f : 0xff181818;
                    if (replacement instanceof GradientDrawable) {
                        ((GradientDrawable) replacement).setColor(darkColor);
                    } else if (replacement instanceof ColorDrawable) {
                        ((ColorDrawable) replacement).setColor(darkColor);
                    } else {
                        replacement.setTint(darkColor);
                    }
                    XposedHelpers.setAdditionalInstanceField(view, WISDOM_BACKGROUND, background);
                    view.setBackground(replacement);
                }
            }
        }
        if (view instanceof TextView) {
            applyWisdomText((TextView) view, enabled);
        } else if (view instanceof ImageView && isResultSearchControl(view, "_im")) {
            applyResultSearchIcon((ImageView) view, enabled);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int index = 0; index < group.getChildCount(); index++) {
                applyWisdomBackgrounds(group.getChildAt(index), enabled);
            }
        }
    }

    private static boolean isHostView(View view, String name) {
        int id = view.getId();
        return id != View.NO_ID && id != 0
                && id == view.getResources().getIdentifier(name, "id", TARGET_PACKAGE);
    }

    private static void markTeacherDraftActions(View item) {
        for (String name : new String[]{"ll_push", "ll_more", "ll_import_material", "ll_withdraw"}) {
            View action = findHostView(item, name);
            if (action != null) {
                XposedHelpers.setAdditionalInstanceField(action, TEACHER_DRAFT_ACTION, Boolean.TRUE);
            }
        }
    }

    private static void applyClassroomTabs(View root, boolean enabled) {
        View remoteList = findHostView(root, "rv_classroom_farawayPCF");
        boolean remote = remoteList != null && remoteList.getVisibility() == View.VISIBLE;
        applyClassroomTab(findHostView(root, "btn_classroom_normal"), enabled && remote);
        applyClassroomTab(findHostView(root, "btn_classroom_faraway"), enabled && !remote);
    }

    private static View findHostView(View root, String name) {
        int id = root.getResources().getIdentifier(name, "id", TARGET_PACKAGE);
        return id == 0 ? null : root.findViewById(id);
    }

    private static void applyClassroomTab(View tab, boolean darken) {
        if (tab == null) {
            return;
        }
        Object saved = XposedHelpers.getAdditionalInstanceField(tab, CLASSROOM_TAB_BACKGROUND);
        Drawable current = tab.getBackground();
        if (saved instanceof Drawable[]) {
            Drawable[] backgrounds = (Drawable[]) saved;
            if (current == backgrounds[1]) {
                if (!darken) {
                    tab.setBackground(backgrounds[0]);
                    XposedHelpers.removeAdditionalInstanceField(tab, CLASSROOM_TAB_BACKGROUND);
                }
                return;
            }
            XposedHelpers.removeAdditionalInstanceField(tab, CLASSROOM_TAB_BACKGROUND);
        }
        if (darken && current != null && current.getConstantState() != null) {
            Drawable tinted = current.getConstantState().newDrawable(tab.getResources()).mutate();
            tinted.setColorFilter(0xff394855, PorterDuff.Mode.MULTIPLY);
            XposedHelpers.setAdditionalInstanceField(
                    tab, CLASSROOM_TAB_BACKGROUND, new Drawable[]{current, tinted});
            tab.setBackground(tinted);
        }
    }

    private static void applyClassroomChipText(View view, boolean enabled) {
        String field = "unCheckedTextColor";
        Object saved = XposedHelpers.getAdditionalInstanceField(view, CLASSROOM_CHIP_COLOR);
        if (enabled && saved == null) {
            XposedHelpers.setAdditionalInstanceField(
                    view, CLASSROOM_CHIP_COLOR, XposedHelpers.getIntField(view, field));
            XposedHelpers.setIntField(view, field, 0xffe0e4e9);
            view.invalidate();
        } else if (!enabled && saved instanceof Integer) {
            XposedHelpers.setIntField(view, field, (Integer) saved);
            XposedHelpers.removeAdditionalInstanceField(view, CLASSROOM_CHIP_COLOR);
            view.invalidate();
        }
    }

    private static void applyTeacherResultShadow(View card, boolean enabled) {
        Object saved = XposedHelpers.getAdditionalInstanceField(card, TEACHER_ROW_SHADOW);
        if (enabled && saved == null && XposedHelpers.getBooleanField(card, "drawShadow")) {
            XposedHelpers.callMethod(card, "setDrawShadow", false);
            XposedHelpers.setAdditionalInstanceField(card, TEACHER_ROW_SHADOW, card.getLayerType());
            card.setLayerType(View.LAYER_TYPE_NONE, null);
        } else if (!enabled && saved instanceof Integer) {
            card.setLayerType((Integer) saved, null);
            XposedHelpers.callMethod(card, "setDrawShadow", true);
            XposedHelpers.removeAdditionalInstanceField(card, TEACHER_ROW_SHADOW);
        }
    }

    private static void applyTeacherShortcutArt(ImageView view, boolean enabled) {
        Object saved = XposedHelpers.getAdditionalInstanceField(view, RESULT_ICON_FILTER);
        if (enabled && saved == null) {
            XposedHelpers.setAdditionalInstanceField(view, RESULT_ICON_FILTER,
                    new ColorFilter[]{view.getColorFilter()});
            view.setColorFilter(0xff737981, PorterDuff.Mode.MULTIPLY);
        } else if (!enabled && saved instanceof ColorFilter[]) {
            view.setColorFilter(((ColorFilter[]) saved)[0]);
            XposedHelpers.removeAdditionalInstanceField(view, RESULT_ICON_FILTER);
        }
    }

    private static void applyTeacherHomeTabs(View tabs, boolean enabled) {
        Object saved = XposedHelpers.getAdditionalInstanceField(tabs, TEACHER_HOME_TABS);
        if (enabled && saved == null) {
            ColorStateList colors = (ColorStateList) XposedHelpers.callMethod(tabs, "getTabTextColors");
            XposedHelpers.setAdditionalInstanceField(tabs, TEACHER_HOME_TABS, new ColorStateList[]{colors});
            XposedHelpers.callMethod(tabs, "setTabTextColors", 0xffe0e4e9, 0xff40aaff);
        } else if (!enabled && saved instanceof ColorStateList[]) {
            XposedHelpers.callMethod(tabs, "setTabTextColors", (Object) ((ColorStateList[]) saved)[0]);
            XposedHelpers.removeAdditionalInstanceField(tabs, TEACHER_HOME_TABS);
        }
    }

    private static boolean containsHostView(View view, String name) {
        int id = view.getResources().getIdentifier(name, "id", TARGET_PACKAGE);
        return id != 0 && view.findViewById(id) != null;
    }

    private static boolean isResultSearchControl(View view, String suffix) {
        int id = view.getId();
        if (id == View.NO_ID || id == 0) {
            return false;
        }
        android.content.res.Resources res = view.getResources();
        return id == res.getIdentifier("hw_page_search_type" + suffix, "id", TARGET_PACKAGE)
                || id == res.getIdentifier("hw_page_search_sub_and_class" + suffix, "id", TARGET_PACKAGE)
                || id == res.getIdentifier("hw_page_search_str" + suffix, "id", TARGET_PACKAGE);
    }

    private static void applyResultSearchIcon(ImageView view, boolean enabled) {
        ColorFilter filter = view.getColorFilter();
        Object saved = XposedHelpers.getAdditionalInstanceField(view, RESULT_ICON_FILTER);
        if (enabled && saved == null) {
            XposedHelpers.setAdditionalInstanceField(view, RESULT_ICON_FILTER, new ColorFilter[]{filter});
            view.setColorFilter(0xffbfc5cc);
        } else if (!enabled && saved instanceof ColorFilter[]) {
            view.setColorFilter(((ColorFilter[]) saved)[0]);
            XposedHelpers.removeAdditionalInstanceField(view, RESULT_ICON_FILTER);
        }
    }

    private static void markTeacherHomeArtwork(View root) {
        if (!(root instanceof ViewGroup)) {
            return;
        }
        String[] shortcuts = {"fl_class_homework", "fl_grade_homework",
                "fl_add_material", "fl_add_beike", "fl_message"};
        for (String shortcut : shortcuts) {
            int id = root.getResources().getIdentifier(shortcut, "id", TARGET_PACKAGE);
            View container = id == 0 ? null : root.findViewById(id);
            if (container instanceof ViewGroup) {
                View artwork = ((ViewGroup) container).getChildAt(0);
                if (artwork instanceof ImageView) {
                    XposedHelpers.setAdditionalInstanceField(artwork, TEACHER_SHORTCUT_ART, Boolean.TRUE);
                }
            }
        }
        View left = ((ViewGroup) root).getChildAt(0);
        View timetable = ((ViewGroup) root).getChildAt(1);
        if (left instanceof ViewGroup) {
            View header = ((ViewGroup) left).getChildAt(0);
            if (header != null) {
                XposedHelpers.setAdditionalInstanceField(header, TEACHER_HOME_ART, Boolean.TRUE);
            }
        }
        if (timetable instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) timetable;
            for (int index = 0; index < 2; index++) {
                View artwork = group.getChildAt(index);
                if (artwork instanceof android.widget.ImageView) {
                    XposedHelpers.setAdditionalInstanceField(artwork, TEACHER_HOME_ART, Boolean.TRUE);
                }
            }
        }
    }

    private static boolean isLightNeutral(Integer color) {
        if (color == null || Color.alpha(color) != 255) {
            return false;
        }
        int red = Color.red(color);
        int green = Color.green(color);
        int blue = Color.blue(color);
        return Math.min(red, Math.min(green, blue)) >= 225
                && Math.max(red, Math.max(green, blue))
                - Math.min(red, Math.min(green, blue)) <= 12;
    }

    private static void applyWisdomText(TextView view, boolean enabled) {
        Object original = XposedHelpers.getAdditionalInstanceField(view, WISDOM_TEXT);
        if (!enabled && original instanceof ColorStateList) {
            view.setTextColor((ColorStateList) original);
            XposedHelpers.removeAdditionalInstanceField(view, WISDOM_TEXT);
        } else if (enabled && original == null) {
            ColorStateList colors = view.getTextColors();
            if (isResultSearchControl(view, "_tx")) {
                int[] selected = {android.R.attr.state_selected};
                XposedHelpers.setAdditionalInstanceField(view, WISDOM_TEXT, colors);
                view.setTextColor(new ColorStateList(new int[][]{selected, new int[0]},
                        new int[]{0xff40aaff, 0xffe0e4e9}));
                return;
            }
            int color = colors.getDefaultColor();
            if (color == Color.BLACK || color == 0xff333333
                    || color == 0xff666666 || color == 0xff999999) {
                XposedHelpers.setAdditionalInstanceField(view, WISDOM_TEXT, colors);
                view.setTextColor(color == 0xff666666 || color == 0xff999999
                        ? 0xffbdbdbd : 0xffeeeeee);
            }
        }
    }
}
