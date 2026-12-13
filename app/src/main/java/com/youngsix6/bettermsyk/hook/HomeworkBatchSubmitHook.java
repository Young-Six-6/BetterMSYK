package com.youngsix6.bettermsyk.hook;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

final class HomeworkBatchSubmitHook {
    static final String KEY = "homeworkBatchSubmitEnabled";
    private static final String HOST = "com.zdsoft.newsquirrel.android.";

    private HomeworkBatchSubmitHook() {}

    static void init(ClassLoader loader) {
        try {
            Class<?> page = CompatReflect.findClass(
                    HOST + "fragment.studentNewVersion.homepage.StudentHomeworkFragment", loader);
            XposedBridge.hookAllMethods(page, "initView", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        attach(param.thisObject);
                    } catch (Throwable error) {
                        ModuleLog.log("[BetterMSYK] batch submit setup failed: "
                                + error.getClass().getSimpleName());
                    }
                }
            });
        } catch (Throwable error) {
            ModuleLog.log("[BetterMSYK] batch submit hook failed: "
                    + error.getClass().getSimpleName());
        }
    }

    private static void attach(Object fragment) {
        Object view = CompatReflect.callMethod(fragment, "getView");
        Object host = CompatReflect.callMethod(fragment, "getActivity");
        if (!(view instanceof FrameLayout) || !(host instanceof Activity)) {
            return;
        }
        FrameLayout root = (FrameLayout) view;
        Activity activity = (Activity) host;
        if (root.findViewWithTag(KEY) != null) {
            return;
        }
        String pkg = activity.getPackageName();
        View pager = root.findViewById(root.getResources().getIdentifier("pager_content", "id", pkg));
        View tabs = root.findViewById(root.getResources().getIdentifier("tab_hw", "id", pkg));
        if (pager == null || tabs == null) {
            return;
        }
        TextView button = new TextView(activity);
        button.setTag(KEY);
        button.setText("一键提交");
        button.setTextColor(0xff079447);
        android.util.TypedValue feedback = new android.util.TypedValue();
        if (activity.getTheme().resolveAttribute(
                android.R.attr.selectableItemBackground, feedback, true)
                && feedback.resourceId != 0) {
            button.setBackgroundResource(feedback.resourceId);
        }
        button.setTextSize(14);
        button.setGravity(Gravity.CENTER);
        float density = root.getResources().getDisplayMetrics().density;
        button.setPadding(Math.round(12 * density), 0, Math.round(12 * density), 0);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, tabs.getLayoutParams().height,
                Gravity.TOP | Gravity.END);
        params.setMarginEnd(Math.round(12 * density));
        root.addView(button, params);
        button.setVisibility(View.GONE);
        button.setOnClickListener(v -> confirm(activity, fragment, button, false));
        button.setOnLongClickListener(v -> {
            confirm(activity, fragment, button, true);
            return true;
        });
        root.getViewTreeObserver().addOnPreDrawListener(() -> {
            boolean visible = activity.getSharedPreferences("system_properties", Context.MODE_PRIVATE)
                    .getBoolean(KEY, false)
                    && Integer.valueOf(0).equals(CompatReflect.callMethod(pager, "getCurrentItem"));
            int visibility = visible ? View.VISIBLE : View.GONE;
            if (button.getVisibility() != visibility) {
                button.setVisibility(visibility);
            }
            return true;
        });
    }

    private static void confirm(Activity activity, Object fragment, View button, boolean all) {
        List<?> tabs = (List<?>) CompatReflect.getField(fragment, "mTabFragmentList");
        if (tabs.isEmpty()) {
            return;
        }
        List<?> rows = (List<?>) CompatReflect.getField(tabs.get(0), "studentHomeWorkList");
        Map<Integer, Integer> targets = new LinkedHashMap<>();
        Map<Integer, Long> starts = new LinkedHashMap<>();
        for (Object row : rows) {
            int id = (Integer) CompatReflect.callMethod(row, "getStudentHomeworkId");
            int type = (Integer) CompatReflect.callMethod(row, "getHomeworkType");
            if (id > 0 && (all || type == 5)) {
                targets.put(id, type);
                starts.put(id, ((Number) CompatReflect.callMethod(row, "getStuStartTime")).longValue());
            }
        }
        if (targets.isEmpty()) {
            Toast.makeText(activity, "当前列表没有可提交的作业", Toast.LENGTH_SHORT).show();
            return;
        }
        String text = "提交当前列表已加载的 " + targets.size()
                + (all ? " 份作业？答题卡会空交，即使尚未答完。" : " 份阅读材料作业？");
        new AlertDialog.Builder(activity).setTitle("确认提交作业").setMessage(text)
                .setNegativeButton("取消", null)
                .setPositiveButton("确认提交", (dialog, which) ->
                        new Batch(activity, fragment, button, targets, starts).next())
                .show();
    }

    private static final class Batch {
        final Activity activity;
        final Object fragment;
        final View button;
        final Map<Integer, Integer> targets;
        final Map<Integer, Long> starts;
        final List<Integer> ids;
        int index;
        int success;
        int failed;

        Batch(Activity activity, Object fragment, View button, Map<Integer, Integer> targets,
                Map<Integer, Long> starts) {
            this.activity = activity;
            this.fragment = fragment;
            this.button = button;
            this.targets = targets;
            this.starts = starts;
            ids = new ArrayList<>(targets.keySet());
            button.setEnabled(false);
        }

        void next() {
            if (activity.isFinishing() || activity.isDestroyed()) {
                return;
            }
            if (index == ids.size()) {
                button.setEnabled(true);
                Toast.makeText(activity, "提交成功 " + success + " 份，失败 " + failed + " 份",
                        Toast.LENGTH_LONG).show();
                CompatReflect.callMethod(fragment, "refreshChildData");
                return;
            }
            int id = ids.get(index++);
            try {
                long nowMillis = System.currentTimeMillis();
                long previousStart = starts.get(id);
                String now = Long.toString(nowMillis);
                String start = previousStart > 0 && previousStart <= nowMillis
                        ? Long.toString(previousStart) : now;
                ClassLoader loader = activity.getClassLoader();
                Class<?> listener = CompatReflect.findClass(
                        "com.zdsoft.littleapple.http.listener.HttpListener", loader);
                Object callback = Proxy.newProxyInstance(loader, new Class<?>[]{listener},
                        (proxy, method, args) -> {
                            String name = method.getName();
                            if ("onResponseListener".equals(name) || "onErrorResponseListener".equals(name)) {
                                boolean ok = "onResponseListener".equals(name) && args != null
                                        && args.length > 0 && !"isWithdrawal".equals(args[0]);
                                activity.getWindow().getDecorView().post(() -> complete(ok));
                            } else if ("hashCode".equals(name)) {
                                return System.identityHashCode(proxy);
                            } else if ("equals".equals(name)) {
                                return proxy == args[0];
                            } else if ("toString".equals(name)) {
                                return "HomeworkBatchSubmitListener";
                            }
                            return null;
                        });
                if (targets.get(id) == 7) {
                    Class<?> app = CompatReflect.findClass(HOST + "NewSquirrelApplication", loader);
                    Object user = CompatReflect.callStaticMethod(app, "getLoginUser");
                    Object studentId = CompatReflect.callMethod(user, "getLoginUserId");
                    Class<?> modelClass = CompatReflect.findClass(
                            HOST + "model.student.StudentDtkHomeWorkInfoModel", loader);
                    Object model = CompatReflect.callStaticMethod(modelClass, "instance", activity);
                    CompatReflect.callMethod(model, "saveStudentDtkAnswer",
                            "[]", studentId, id, 0, start, now, "0", 0, callback);
                } else {
                    Class<?> modelClass = CompatReflect.findClass(HOST + "model.student.HomeWorkModel", loader);
                    Object model = CompatReflect.callStaticMethod(modelClass, "instance", activity);
                    if (targets.get(id) == 5) {
                        CompatReflect.callMethod(model, "SubmitReadingHomeworkCountTime",
                                String.valueOf(id), start, now, "0", callback);
                    } else {
                        CompatReflect.callMethod(model, "lastSubmitHomework",
                                String.valueOf(id), start, "0", now, callback);
                    }
                }
            } catch (Throwable error) {
                ModuleLog.log("[BetterMSYK] batch submit failed: " + error.getClass().getSimpleName());
                activity.getWindow().getDecorView().post(() -> complete(false));
            }
        }

        void complete(boolean ok) {
            if (ok) {
                success++;
            } else {
                failed++;
            }
            next();
        }
    }
}
