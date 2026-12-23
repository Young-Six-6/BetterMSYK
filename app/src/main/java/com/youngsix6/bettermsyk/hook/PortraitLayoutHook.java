package com.youngsix6.bettermsyk.hook;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.os.Bundle;
import android.graphics.Rect;
import android.graphics.Canvas;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.TextView;
import android.widget.CompoundButton;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

final class PortraitLayoutHook {
    static final String KEY = "followSystemPortrait";
    private static final String HOST = "com.zdsoft.newsquirrel";
    private static final String DIRECTION = "bettermsyk.originalOrientation";
    private static final String GRID_SPAN = "bettermsyk.originalGridSpan";
    private static final String GRID_OWNER = "bettermsyk.portraitGridOwner";
    private static final String OBSERVED_LAYOUT = "bettermsyk.portraitLayoutObserved";
    private static final String GRID_OBSERVER = "bettermsyk.portraitGridObserver";
    private static final String PDF_WIDTH = "bettermsyk.portraitPdfWidth";
    private static final Set<String> ACTIVITIES = Set.of(
            "StudentMainActivity", "TeacherMainActivity", "LoginActivity",
            "PersonCenterStuActivity", "AboutMsykActivity", "StudentHomeworkDetailActivity",
            "StudentDtkHwDetailActivity", "StudentReportCardDetailActivity",
            "CompositionPersonalReportActivity");
    private static final Set<String> ROTATION_SENSITIVE = Set.of(
            "classroom", "live", "player", "video", "camera", "capture", "record",
            "scan", "fullscreen", "crop", "ink", "screen", "guide", "splash", "launch");
    private static final Set<String> GRIDS = Set.of(
            "rec_hw_tab", "homework_score_rec", "composition_rec",
            "teacher_homework_recycler", "teacher_homework_recycler_class",
            "teacher_homework_recycler_group", "teacher_homework_recycler_student");
    private static final Set<String> CARDS = Set.of(
            "item_new_homework", "item_new_homework_tab", "item_dpg_homework_tab",
            "item_ddz_homework_tab", "item_yjs_homework_tab", "item_student_score_homework",
            "item_grade_homework_report", "teacher_homework_content_correcting_item",
            "t_hw_adpt_daifabu_item");

    private PortraitLayoutHook() {}

    static void init(ClassLoader loader) {
        try {
            hookLayouts(loader);
        } catch (RuntimeException error) {
            logFailure("layout setup", error);
        }
        try {
            hookGrids(loader);
        } catch (RuntimeException error) {
            logFailure("grid setup", error);
        }
        try {
            hookHomeworkPdf(loader);
        } catch (RuntimeException error) {
            logFailure("homework PDF setup", error);
        }
    }

    private static void hookHomeworkPdf(ClassLoader loader) {
        Class<?> pdf = CompatReflect.findClass("com.github.barteksc.pdfviewer.PDFView", loader);
        XposedBridge.hookMethod(CompatReflect.findMethodExact(pdf, "onDraw", Canvas.class),
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        View view = (View) param.thisObject;
                        Object old = XposedHelpers.getAdditionalInstanceField(view, PDF_WIDTH);
                        boolean narrow = portrait(view);
                        if (!narrow && old == null) {
                            return;
                        }
                        int width = view.getWidth();
                        if (width <= 0 || (narrow && Integer.valueOf(width).equals(old))) {
                            return;
                        }
                        View ancestor = view;
                        while (ancestor != null) {
                            if (ancestor == find(ancestor, "stu_dtk_layout")
                                    || ancestor == find(ancestor, "fl_content")) {
                                break;
                            }
                            ancestor = ancestor.getParent() instanceof View
                                    ? (View) ancestor.getParent() : null;
                        }
                        if (ancestor == null || !"SHOWN".equals(String.valueOf(
                                XposedHelpers.getObjectField(view, "state")))) {
                            return;
                        }
                        if (narrow) {
                            XposedHelpers.setAdditionalInstanceField(view, PDF_WIDTH, width);
                        } else {
                            XposedHelpers.removeAdditionalInstanceField(view, PDF_WIDTH);
                        }
                        view.post(() -> {
                            if (view.isAttachedToWindow() && view.getWidth() == width && portrait(view) == narrow) {
                                int page = (Integer) CompatReflect.callMethod(view, "getCurrentPage");
                                CompatReflect.callMethod(view, "fitToWidth", page);
                            }
                        });
                    }
                });
    }

    private static void hookLayouts(ClassLoader loader) {
        XC_MethodHook orientation = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                updateOrientation((Activity) param.thisObject);
            }
        };
        XposedBridge.hookMethod(CompatReflect.findMethodExact(
                Activity.class, "onCreate", Bundle.class), orientation);
        XposedBridge.hookMethod(CompatReflect.findMethodExact(
                Activity.class, "onResume"), orientation);
        XposedBridge.hookMethod(CompatReflect.findMethodExact(
                Activity.class, "onConfigurationChanged", Configuration.class),
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        Activity activity = (Activity) param.thisObject;
                        if (!supportsRotation(activity) || activity.getWindow() == null) {
                            return;
                        }
                        View decor = activity.getWindow().getDecorView();
                        decor.postDelayed(() -> refreshObservedLayouts(decor), 180);
                    }
                });
        XposedBridge.hookMethod(CompatReflect.findMethodExact(
                View.class, "dispatchConfigurationChanged", Configuration.class),
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        View view = (View) param.thisObject;
                        Object refresh = XposedHelpers.getAdditionalInstanceField(view, OBSERVED_LAYOUT);
                        if (refresh instanceof Runnable) {
                            view.post((Runnable) refresh);
                        }
                    }
                });
        XposedBridge.hookMethod(CompatReflect.findMethodExact(
                Activity.class, "setRequestedOrientation", int.class), new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                Activity activity = (Activity) param.thisObject;
                if (supportsRotation(activity) && enabled(activity)) {
                    int requested = (Integer) param.args[0];
                    if (requested != ActivityInfo.SCREEN_ORIENTATION_USER) {
                        XposedHelpers.setAdditionalInstanceField(activity, DIRECTION, requested);
                        param.args[0] = ActivityInfo.SCREEN_ORIENTATION_USER;
                    }
                }
            }
        });
        hookPageSwitches(loader);
        XposedBridge.hookMethod(CompatReflect.findMethodExact(
                CompoundButton.class, "setChecked", boolean.class), new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                if (!Boolean.TRUE.equals(param.args[0])) {
                    return;
                }
                View button = (View) param.thisObject;
                button.post(() -> refreshObservedLayouts(button.getRootView()));
            }
        });
        XposedBridge.hookMethod(CompatReflect.findMethodExact(LayoutInflater.class,
                "inflate", int.class, ViewGroup.class, boolean.class), new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                if (Boolean.TRUE.equals(param.args[2]) && param.args[1] instanceof ViewGroup) {
                    param.setObjectExtra(OBSERVED_LAYOUT,
                            ((ViewGroup) param.args[1]).getChildCount());
                }
            }

            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                if (!(param.getResult() instanceof View)) {
                    return;
                }
                View root = (View) param.getResult();
                Object start = param.getObjectExtra(OBSERVED_LAYOUT);
                if (start instanceof Integer && param.args[1] instanceof ViewGroup) {
                    ViewGroup parent = (ViewGroup) param.args[1];
                    if (parent.getChildCount() != (Integer) start + 1) {
                        return;
                    }
                    root = parent.getChildAt((Integer) start);
                }
                try {
                    if (!HOST.equals(root.getContext().getPackageName())) {
                        return;
                    }
                    String name = root.getResources().getResourceEntryName((int) param.args[0]);
                    if ("item_student_score_homework".equals(name) && enabled(root.getContext())
                            && root.getLayoutParams() != null) {
                        // Let the grid measure the card to its span, including after rotation.
                        root.getLayoutParams().width = ViewGroup.LayoutParams.MATCH_PARENT;
                    }
                    if (isSupportedLayout(name)) {
                        observeLayout(root, name);
                    }
                } catch (RuntimeException error) {
                    logFailure("inflate", error);
                }
            }
        });
    }

    private static void hookPageSwitches(ClassLoader loader) {
        try {
            Class<?> pager = CompatReflect.findClass(
                    "androidx.viewpager.widget.ViewPager", loader);
            for (java.lang.reflect.Method method : pager.getDeclaredMethods()) {
                if (!"setCurrentItem".equals(method.getName())) {
                    continue;
                }
                XposedBridge.hookMethod(method, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        View view = (View) param.thisObject;
                        view.post(() -> refreshObservedLayouts(view.getRootView()));
                    }
                });
            }
        } catch (RuntimeException error) {
            logFailure("page switch setup", error);
        }
    }

    private static void refreshObservedLayouts(View view) {
        Object refresh = XposedHelpers.getAdditionalInstanceField(view, OBSERVED_LAYOUT);
        if (refresh instanceof Runnable) {
            ((Runnable) refresh).run();
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int index = 0; index < group.getChildCount(); index++) {
                refreshObservedLayouts(group.getChildAt(index));
            }
        }
    }

    private static boolean enabled(Context context) {
        return context.getSharedPreferences("system_properties", Context.MODE_PRIVATE)
                .getBoolean(KEY, false);
    }

    private static boolean portrait(View view) {
        if (!enabled(view.getContext())) {
            return false;
        }
        View window = view.getRootView();
        if (view.isAttachedToWindow() && window.getWidth() > 0 && window.getHeight() > 0) {
            return window.getWidth() < window.getHeight();
        }
        return view.getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_PORTRAIT;
    }

    private static void updateOrientation(Activity activity) {
        if (!supportsRotation(activity)) {
            return;
        }
        try {
            Object original = XposedHelpers.getAdditionalInstanceField(activity, DIRECTION);
            if (enabled(activity)) {
                int requested = activity.getRequestedOrientation();
                if (requested != ActivityInfo.SCREEN_ORIENTATION_USER) {
                    activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_USER);
                    XposedHelpers.setAdditionalInstanceField(activity, DIRECTION, requested);
                }
            } else if (!enabled(activity) && original instanceof Integer) {
                activity.setRequestedOrientation((Integer) original);
                XposedHelpers.removeAdditionalInstanceField(activity, DIRECTION);
            }
        } catch (RuntimeException error) {
            logFailure("orientation", error);
        }
    }

    private static boolean supportsRotation(Activity activity) {
        if (!HOST.equals(activity.getPackageName())) {
            return false;
        }
        Class<?> type = activity.getClass();
        if (ACTIVITIES.contains(type.getSimpleName())) {
            return true;
        }
        String name = type.getName();
        if (!name.startsWith(HOST + ".android.activity.")) {
            return false;
        }
        String route = name.substring((HOST + ".android.activity.").length())
                .toLowerCase(Locale.ROOT);
        for (String excluded : ROTATION_SENSITIVE) {
            if (route.contains(excluded)) {
                return false;
            }
        }
        // Extend orientation support to ordinary screens whose host layout was locked
        // to a landscape variant; preserve deliberate portrait and sensor policies.
        Object original = XposedHelpers.getAdditionalInstanceField(activity, DIRECTION);
        if (original instanceof Integer) {
            return true;
        }
        int requested = activity.getRequestedOrientation();
        return requested == ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                || requested == ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                || requested == ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
                || requested == ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE;
    }

    private static boolean isSupportedLayout(String name) {
        switch (name) {
            case "activity_student_main":
            case "activity_main_teacher":
            case "activity_login":
            case "fragment_student_main":
            case "fragment_teacher_main_new":
            case "fragment_student_wisdom":
            case "fragment_teacher_gardener":
            case "fragment_student_homework":
            case "fragment_teacher_homework":
            case "fragment_teacher_classroom":
            case "activity_student_homework_detail":
            case "activity_stu_dtk_hw_detail":
            case "activity_student_report_card_detail":
                return true;
            default:
                return CARDS.contains(name);
        }
    }

    private static void observeLayout(View root, String name) {
        if (XposedHelpers.getAdditionalInstanceField(root, OBSERVED_LAYOUT) != null) {
            return;
        }
        LayoutState state = new LayoutState();
        Runnable refresh = () -> {
            boolean narrow = portrait(root);
            Configuration config = root.getResources().getConfiguration();
            int width = narrow ? config.screenWidthDp : 0;
            int height = narrow ? config.screenHeightDp : 0;
            if (state.width == width && state.height == height) {
                return;
            }
            state.restore();
            state.width = width;
            state.height = height;
            if (narrow) {
                try {
                    reflow(root, name, state, dp(root, width));
                } catch (RuntimeException error) {
                    state.restore();
                    logFailure(name, error);
                }
            }
            // A ViewPager page can be laid out with cached measurements on return.
            root.forceLayout();
            requestAncestorLayout(root);
        };
        XposedHelpers.setAdditionalInstanceField(root, OBSERVED_LAYOUT, refresh);
        root.addOnLayoutChangeListener((view, l, t, r, b, oldL, oldT, oldR, oldB) ->
                root.post(refresh));
        if (name.equals("fragment_student_main") || name.equals("fragment_teacher_main_new")) {
            // ViewPager can keep an offscreen page measured at its previous width.
            ViewTreeObserver.OnPreDrawListener check = () -> {
                if (root.isShown() && portrait(root) != (state.width != 0)) {
                    refresh.run();
                    return false;
                }
                return true;
            };
            root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override
                public void onViewAttachedToWindow(View view) {
                    view.getViewTreeObserver().addOnPreDrawListener(check);
                }

                @Override
                public void onViewDetachedFromWindow(View view) {
                    view.getViewTreeObserver().removeOnPreDrawListener(check);
                }
            });
            if (root.isAttachedToWindow()) {
                root.getViewTreeObserver().addOnPreDrawListener(check);
            }
        }
        root.post(refresh);
    }

    private static void requestAncestorLayout(View root) {
        View view = root;
        while (view.getParent() instanceof View) {
            View parent = (View) view.getParent();
            parent.forceLayout();
            parent.requestLayout();
            view = parent;
        }
        root.requestLayout();
    }

    private static void reflow(View root, String name, LayoutState state, int windowWidth) {
        switch (name) {
            case "activity_student_main":
                studentNavigation(root, state);
                return;
            case "activity_main_teacher":
                teacherNavigation(root, state);
                return;
            case "fragment_student_main":
                if (root instanceof LinearLayout) {
                    LinearLayout home = (LinearLayout) root;
                    stackPanels(home, state, windowWidth);
                    if (home.getChildAt(0) instanceof FrameLayout) {
                        FrameLayout summary = (FrameLayout) home.getChildAt(0);
                        for (int i = 0; i < summary.getChildCount(); i++) {
                            View child = summary.getChildAt(i);
                            if (child instanceof LinearLayout) {
                                widen(child, state);
                                fitHomeStats((LinearLayout) child, state, windowWidth);
                            }
                        }
                    }
                }
                return;
            case "fragment_teacher_main_new":
            case "fragment_student_wisdom":
            case "fragment_teacher_gardener":
                if (root instanceof LinearLayout) {
                    stackPanels((LinearLayout) root, state, windowWidth);
                }
                return;
            case "fragment_student_homework":
                homeworkFilters(root, state);
                return;
            case "fragment_teacher_homework":
                widen(find(root, "rl_homework"), state);
                widen(find(root, "fl_grade_homework"), state);
                View grade = find(root, "tv_to_grade");
                View tabs = find(root, "teacher_homework_tab_layout");
                if (grade != null && tabs != null
                        && tabs.getLayoutParams() instanceof RelativeLayout.LayoutParams) {
                    RelativeLayout.LayoutParams tabParams = (RelativeLayout.LayoutParams) copy(tabs);
                    tabParams.addRule(RelativeLayout.START_OF, grade.getId());
                    state.set(tabs, tabParams);
                }
                return;
            case "fragment_teacher_classroom":
                clampWidth(find(root, "subject_grade_relative_layout"), state, windowWidth - dp(root, 24));
                return;
            case "activity_student_report_card_detail":
                clampChildren(root, state, windowWidth);
                return;
            case "activity_login":
                if (root instanceof ViewGroup) {
                    int width = Math.min(windowWidth - dp(root, 32), dp(root, 480));
                    ViewGroup form = (ViewGroup) root;
                    for (int index = 0; index < form.getChildCount(); index++) {
                        clampWidth(form.getChildAt(index), state, width);
                    }
                    View logo = find(root, "login_logo_frame");
                    if (logo != null && logo.getLayoutParams() instanceof RelativeLayout.LayoutParams) {
                        RelativeLayout.LayoutParams params = (RelativeLayout.LayoutParams) copy(logo);
                        params.topMargin = dp(root, 32);
                        params.height = Math.min(params.height, dp(root, 110));
                        state.set(logo, params);
                    }
                }
                return;
            case "activity_student_homework_detail":
            case "activity_stu_dtk_hw_detail":
                homeworkDetail(root, state, name.equals("activity_stu_dtk_hw_detail"));
                return;
            default:
                if (CARDS.contains(name)) {
                    widen(root, state);
                    if (root instanceof FrameLayout) {
                        widen(((FrameLayout) root).getChildAt(0), state);
                    }
                    View progress = find(root, "progress_new_hw");
                    View number = find(root, "tv_new_hw_submit_num");
                    if (progress != null && number != null
                            && progress.getParent() instanceof ViewGroup
                            && progress.getParent().getClass().getName().equals(
                                    "androidx.constraintlayout.widget.ConstraintLayout")) {
                        ViewGroup.LayoutParams bar = copy(progress);
                        ViewGroup.LayoutParams count = copy(number);
                        bar.width = 0;
                        CompatReflect.setIntField(bar, "rightToLeft", number.getId());
                        CompatReflect.setIntField(count, "leftToRight", -1);
                        if (number.getParent() instanceof ViewGroup) {
                            ViewGroup row = (ViewGroup) number.getParent();
                            for (int i = 0; i < row.getChildCount(); i++) {
                                View suffix = row.getChildAt(i);
                                if (suffix instanceof TextView && suffix.getId() == View.NO_ID
                                        && CompatReflect.getIntField(suffix.getLayoutParams(),
                                                "leftToRight") == number.getId()) {
                                    ViewGroup.LayoutParams tail = copy(suffix);
                                    CompatReflect.setIntField(tail, "leftToRight", -1);
                                    CompatReflect.setIntField(tail, "rightToRight", 0);
                                    ((ViewGroup.MarginLayoutParams) tail).rightMargin = dp(root, 16);
                                    CompatReflect.setIntField(count, "rightToLeft", View.generateViewId());
                                    int generatedId = CompatReflect.getIntField(count, "rightToLeft");
                                    suffix.setId(generatedId);
                                    state.undo.add(() -> suffix.setId(View.NO_ID));
                                    state.set(progress, bar);
                                    state.set(number, count);
                                    state.set(suffix, tail);
                                    break;
                                }
                            }
                        }
                    }
                }
        }
    }

    private static void studentNavigation(View root, LayoutState state) {
        View nav = find(root, "radioGroupTab");
        View content = find(root, "viewPager");
        if (!(nav instanceof LinearLayout) || content == null) {
            return;
        }
        View line = find(root, "line_content");
        constrain(nav, state, 0, dp(nav, 58), true, 0);
        constrain(content, state, 0, 0, false, nav.getId());
        if (line != null) {
            constrain(line, state, 0, dp(nav, 1), false, nav.getId());
        }
        layoutNavigation((LinearLayout) nav, state);
    }

    private static void constrain(View view, LayoutState state, int width,
                                  int height, boolean bottom, int anchor) {
        ViewGroup.LayoutParams params = copy(view);
        params.width = width;
        params.height = height;
        CompatReflect.setIntField(params, "leftToLeft", 0);
        CompatReflect.setIntField(params, "leftToRight", -1);
        CompatReflect.setIntField(params, "rightToRight", 0);
        CompatReflect.setIntField(params, "rightToLeft", -1);
        CompatReflect.setIntField(params, "topToTop", bottom ? -1 : 0);
        CompatReflect.setIntField(params, "bottomToBottom", bottom ? 0 : -1);
        CompatReflect.setIntField(params, "bottomToTop", bottom ? -1 : anchor);
        state.set(view, params);
    }

    private static void teacherNavigation(View root, LayoutState state) {
        View nav = find(root, "teacher_main_left_menu");
        View content = find(root, "teacher_main_framelayout");
        if (!(nav instanceof LinearLayout) || content == null
                || !(nav.getParent() instanceof LinearLayout)) {
            return;
        }
        LinearLayout parent = (LinearLayout) nav.getParent();
        state.orient(parent, LinearLayout.VERTICAL);
        // The original menu is the first child. Place it after content in portrait.
        int index = parent.indexOfChild(nav);
        ViewGroup.LayoutParams original = nav.getLayoutParams();
        parent.removeView(nav);
        parent.addView(nav, new LinearLayout.LayoutParams(-1, dp(nav, 58)));
        state.undo.add(() -> {
            parent.removeView(nav);
            parent.addView(nav, index, original);
        });
        state.set(content, new LinearLayout.LayoutParams(-1, 0, 1f));
        layoutNavigation((LinearLayout) nav, state);
    }

    private static void layoutNavigation(LinearLayout nav, LayoutState state) {
        state.orient(nav, LinearLayout.HORIZONTAL);
        for (int index = 0; index < nav.getChildCount(); index++) {
            View child = nav.getChildAt(index);
            if (!(child instanceof LinearLayout) || ((LinearLayout) child).getChildCount() < 3) {
                continue;
            }
            LinearLayout bar = (LinearLayout) child;
            state.set(bar, new LinearLayout.LayoutParams(0, -1, 1f));
            state.orient(bar, LinearLayout.HORIZONTAL);
            for (int i = 0; i < bar.getChildCount(); i++) {
                View entry = bar.getChildAt(i);
                state.set(entry, new LinearLayout.LayoutParams(0, -1, 1f));
                if (!(entry instanceof ViewGroup)) {
                    continue;
                }
                ViewGroup controls = (ViewGroup) entry;
                for (int j = 0; j < controls.getChildCount(); j++) {
                    View control = controls.getChildAt(j);
                    ViewGroup.LayoutParams params = copy(control);
                    if (control instanceof TextView) {
                        TextView label = (TextView) control;
                        float oldSize = label.getTextSize();
                        state.undo.add(() -> label.setTextSize(0, oldSize));
                        label.setTextSize(11);
                        if (params instanceof FrameLayout.LayoutParams) {
                            ((FrameLayout.LayoutParams) params).gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
                            ((FrameLayout.LayoutParams) params).topMargin = 0;
                            ((FrameLayout.LayoutParams) params).bottomMargin = dp(nav, 5);
                        } else if (params instanceof LinearLayout.LayoutParams) {
                            ((LinearLayout.LayoutParams) params).topMargin = dp(nav, 2);
                        }
                    } else {
                        params.width = dp(nav, 32);
                        params.height = dp(nav, 32);
                        if (params instanceof FrameLayout.LayoutParams) {
                            FrameLayout.LayoutParams icon = (FrameLayout.LayoutParams) params;
                            icon.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
                            icon.topMargin = dp(nav, 5);
                            icon.bottomMargin = 0;
                        }
                    }
                    state.set(control, params);
                }
            }
        }
    }

    private static void stackPanels(LinearLayout root, LayoutState state, int width) {
        if (root.getChildCount() != 2) {
            return;
        }
        state.orient(root, LinearLayout.VERTICAL);
        for (int index = 0; index < 2; index++) {
            View panel = root.getChildAt(index);
            state.set(panel, new LinearLayout.LayoutParams(-1, 0, index == 0 ? 1.2f : 1f));
            clampChildren(panel, state, width);
        }
    }

    private static void fitHomeStats(LinearLayout summary, LayoutState state, int width) {
        View middle = find(summary, "ly_finish_homework");
        if (middle == null || !(middle.getParent() instanceof ViewGroup)) {
            return;
        }
        ViewGroup row = (ViewGroup) middle.getParent();
        int tileWidth = Math.max(1, (width - row.getPaddingLeft() - row.getPaddingRight()
                - dp(summary, 40)) / 3);
        for (int i = 0; i < row.getChildCount(); i++) {
            View tile = row.getChildAt(i);
            if (tile instanceof LinearLayout) {
                state.width(tile, tileWidth);
            }
        }
    }

    private static void clampChildren(View panel, LayoutState state, int width) {
        if (!(panel instanceof ViewGroup)) {
            return;
        }
        ViewGroup group = (ViewGroup) panel;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            clampWidth(child, state, width);
            if (child.getLayoutParams() != null && child.getLayoutParams().width == -1
                    && !"androidx.recyclerview.widget.RecyclerView".equals(child.getClass().getName())) {
                clampChildren(child, state, width);
            }
        }
    }

    private static void homeworkFilters(View root, LayoutState state) {
        View filters = find(root, "right_ll");
        View subjects = find(root, "rc_subject");
        View pager = find(root, "pager_content");
        if (filters == null || subjects == null || pager == null
                || !(filters.getParent() instanceof ViewGroup)
                || !(pager.getLayoutParams() instanceof FrameLayout.LayoutParams)) {
            return;
        }
        View bar = (View) filters.getParent();
        int row = Math.max(dp(root, 44), bar.getLayoutParams().height);
        ViewGroup.LayoutParams barParams = copy(bar);
        barParams.height = row * 2;
        state.set(bar, barParams);
        ViewGroup.LayoutParams subjectParams = copy(subjects);
        subjectParams.height = row;
        CompatReflect.setIntField(subjectParams, "rightToLeft", -1);
        CompatReflect.setIntField(subjectParams, "rightToRight", 0);
        state.set(subjects, subjectParams);
        ViewGroup.LayoutParams filterParams = copy(filters);
        CompatReflect.setIntField(filterParams, "topToTop", -1);
        CompatReflect.setIntField(filterParams, "topToBottom", subjects.getId());
        state.set(filters, filterParams);
        FrameLayout.LayoutParams list = (FrameLayout.LayoutParams) copy(pager);
        list.topMargin = ((FrameLayout.LayoutParams) barParams).topMargin + row * 2;
        state.set(pager, list);
    }

    private static void homeworkDetail(View root, LayoutState state, boolean card) {
        View panel = find(root, card ? "rl_do_area" : "rl_option");
        View paper = find(root, card ? "student_dtk_stem_fragment" : "fl_content");
        if (panel == null || paper == null
                || !(panel.getLayoutParams() instanceof RelativeLayout.LayoutParams)) {
            return;
        }
        while (paper.getParent() instanceof View && paper.getParent() != root) {
            paper = (View) paper.getParent();
        }
        if (!(paper.getLayoutParams() instanceof RelativeLayout.LayoutParams)) {
            return;
        }
        RelativeLayout.LayoutParams answer = (RelativeLayout.LayoutParams) copy(panel);
        answer.width = -1;
        int screenHeightDp = root.getResources().getConfiguration().screenHeightDp;
        int panelHeightDp = card
                ? Math.max(200, Math.min(340, screenHeightDp / 3))
                : Math.max(200, Math.min(240, screenHeightDp / 5));
        answer.height = dp(root, panelHeightDp);
        answer.topMargin = 0;
        answer.removeRule(RelativeLayout.ALIGN_PARENT_END);
        answer.removeRule(RelativeLayout.ALIGN_PARENT_RIGHT);
        answer.addRule(RelativeLayout.ALIGN_PARENT_START);
        answer.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM);
        state.set(panel, answer);
        View.OnLayoutChangeListener keepPanelWidth = (v, l, t, r, b, ol, ot, or, ob) -> {
            ViewGroup.LayoutParams current = panel.getLayoutParams();
            if (portrait(panel) && current.width != -1) {
                current.width = -1;
                panel.requestLayout();
            }
        };
        panel.addOnLayoutChangeListener(keepPanelWidth);
        state.undo.add(() -> panel.removeOnLayoutChangeListener(keepPanelWidth));
        RelativeLayout.LayoutParams body = (RelativeLayout.LayoutParams) copy(paper);
        body.width = -1;
        body.height = -1;
        body.rightMargin = 0;
        body.setMarginEnd(0);
        body.removeRule(RelativeLayout.START_OF);
        body.removeRule(RelativeLayout.LEFT_OF);
        body.addRule(RelativeLayout.ABOVE, panel.getId());
        state.set(paper, body);
    }

    private static void hookGrids(ClassLoader loader) {
        Class<?> recycler = CompatReflect.findClass("androidx.recyclerview.widget.RecyclerView", loader);
        Class<?> manager = CompatReflect.findClass(
                "androidx.recyclerview.widget.RecyclerView$LayoutManager", loader);
        hookGridSpacing(loader, recycler);
        XposedBridge.hookMethod(CompatReflect.findMethodExact(
                recycler, "setLayoutManager", manager), new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                View list = (View) param.thisObject;
                Object grid = param.args[0];
                if (grid == null || !grid.getClass().getName().endsWith(".GridLayoutManager")
                        || !isHomeworkGrid(list)) {
                    return;
                }
                try {
                    Object spans = CompatReflect.callMethod(grid, "getSpanSizeLookup");
                    XposedHelpers.setAdditionalInstanceField(spans, GRID_OWNER, new WeakReference<>(grid));
                    hookSpanSize(spans.getClass());
                    if (XposedHelpers.getAdditionalInstanceField(list, GRID_OBSERVER) == null) {
                        list.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) ->
                                list.post(() -> updateGrid(list)));
                        XposedHelpers.setAdditionalInstanceField(list, GRID_OBSERVER, Boolean.TRUE);
                    }
                    list.post(() -> updateGrid(list));
                } catch (RuntimeException error) {
                    logFailure("grid", error);
                }
            }
        });
    }

    private static void hookGridSpacing(ClassLoader loader, Class<?> recycler) {
        try {
            Class<?> decoration = CompatReflect.findClass(
                    HOST + ".android.customview.GridSpaceItemDecoration", loader);
            Class<?> state = CompatReflect.findClass(
                    "androidx.recyclerview.widget.RecyclerView$State", loader);
            XposedBridge.hookMethod(CompatReflect.findMethodExact(decoration, "getItemOffsets",
                    Rect.class, View.class, recycler, state), new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    View list = (View) param.args[2];
                    if (isHomeworkGrid(list) && portrait(list)) {
                        Rect insets = (Rect) param.args[0];
                        insets.left = insets.right = dp(list, 8);
                    }
                }
            });
        } catch (RuntimeException error) {
            logFailure("grid spacing", error);
        }
    }

    private static void hookSpanSize(Class<?> type) {
        if (XposedHelpers.getAdditionalStaticField(type, GRID_SPAN) != null) {
            return;
        }
        XposedBridge.hookMethod(CompatReflect.findMethodExact(type, "getSpanSize", int.class),
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        Object owner = XposedHelpers.getAdditionalInstanceField(param.thisObject, GRID_OWNER);
                        Object grid = owner instanceof WeakReference<?> ? ((WeakReference<?>) owner).get() : null;
                        if (grid != null && XposedHelpers.getAdditionalInstanceField(grid, GRID_SPAN) != null) {
                            param.setResult(1);
                        }
                    }
                });
        XposedHelpers.setAdditionalStaticField(type, GRID_SPAN, Boolean.TRUE);
    }

    private static boolean isHomeworkGrid(View list) {
        if (!HOST.equals(list.getContext().getPackageName()) || list.getId() == View.NO_ID
                || list.getId() == 0) {
            return false;
        }
        try {
            return GRIDS.contains(list.getResources().getResourceEntryName(list.getId()));
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private static void updateGrid(View list) {
        try {
            Object grid = CompatReflect.callMethod(list, "getLayoutManager");
            if (grid == null || !grid.getClass().getName().endsWith(".GridLayoutManager")) {
                return;
            }
            int current = (Integer) CompatReflect.callMethod(grid, "getSpanCount");
            Object saved = XposedHelpers.getAdditionalInstanceField(grid, GRID_SPAN);
            if (portrait(list) && saved == null && current > 1) {
                XposedHelpers.setAdditionalInstanceField(grid, GRID_SPAN, current);
                CompatReflect.callMethod(grid, "setSpanCount", 1);
                CompatReflect.callMethod(list, "invalidateItemDecorations");
            } else if (!portrait(list) && saved instanceof Integer) {
                CompatReflect.callMethod(grid, "setSpanCount", (Integer) saved);
                XposedHelpers.removeAdditionalInstanceField(grid, GRID_SPAN);
                CompatReflect.callMethod(list, "invalidateItemDecorations");
            }
        } catch (RuntimeException error) {
            logFailure("grid update", error);
        }
    }

    private static View find(View root, String name) {
        int id = root.getResources().getIdentifier(name, "id", HOST);
        return id == 0 ? null : root.findViewById(id);
    }

    private static void widen(View view, LayoutState state) {
        if (view != null && view.getLayoutParams() != null && view.getLayoutParams().width != -1) {
            state.width(view, -1);
        }
    }

    private static void clampWidth(View view, LayoutState state, int limit) {
        if (view == null || limit <= 0 || view.getLayoutParams() == null) {
            return;
        }
        ViewGroup.LayoutParams original = view.getLayoutParams();
        int margins = 0;
        if (original instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams outer = (ViewGroup.MarginLayoutParams) original;
            margins = Math.max(0, outer.getMarginStart()) + Math.max(0, outer.getMarginEnd());
        }
        int available = Math.max(1, limit - margins);
        if (original.width > available) {
            state.width(view, available);
        }
    }

    private static ViewGroup.LayoutParams copy(View view) {
        ViewGroup.LayoutParams params = view.getLayoutParams();
        if (params instanceof LinearLayout.LayoutParams) {
            return new LinearLayout.LayoutParams((LinearLayout.LayoutParams) params);
        }
        if (params instanceof RelativeLayout.LayoutParams) {
            return new RelativeLayout.LayoutParams((RelativeLayout.LayoutParams) params);
        }
        if (params instanceof FrameLayout.LayoutParams) {
            return new FrameLayout.LayoutParams((FrameLayout.LayoutParams) params);
        }
        return (ViewGroup.LayoutParams) CompatReflect.newInstance(params.getClass(), params);
    }

    private static int dp(View view, int dp) {
        return Math.round(dp * view.getResources().getDisplayMetrics().density);
    }

    private static void logFailure(String where, Throwable error) {
        ModuleLog.log("[BetterMSYK] portrait " + where + " failed: " + error.getMessage());
    }

    private static final class LayoutState {
        final List<Runnable> undo = new ArrayList<>();
        int width;
        int height;

        void width(View view, int width) {
            // RecyclerView owns metadata (including the holder) on this exact object.
            ViewGroup.LayoutParams params = view.getLayoutParams();
            int original = params.width;
            undo.add(() -> {
                if (view.getLayoutParams() == params && params.width == width) {
                    params.width = original;
                    view.requestLayout();
                }
            });
            params.width = width;
            view.requestLayout();
        }

        void set(View view, ViewGroup.LayoutParams params) {
            ViewGroup.LayoutParams original = view.getLayoutParams();
            undo.add(() -> view.setLayoutParams(original));
            view.setLayoutParams(params);
        }

        void orient(LinearLayout layout, int orientation) {
            int original = layout.getOrientation();
            undo.add(() -> layout.setOrientation(original));
            layout.setOrientation(orientation);
        }

        void restore() {
            for (int i = undo.size() - 1; i >= 0; i--) {
                undo.get(i).run();
            }
            undo.clear();
        }
    }
}
