package com.youngsix6.bettermsyk.hook;

import android.app.AlertDialog;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.Executor;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONObject;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

final class HomeworkIdSearchHook {
    static final String KEY_ENABLED = "homeworkIdSearchEnabled";
    private static final Pattern INPUT = Pattern.compile("id([0-9]+)");
    private static final String HOST = "com.zdsoft.newsquirrel.android.";
    private static final Executor LOOKUP = Executors.newSingleThreadExecutor();
    private static final String[] STATES = {"未提交", "已结束", "待订正", "待批改"};
    private static final String[] OPEN = {
            "toXZYActivity", "toYJSActivity", "toDDZActivity", "toDPGActivity"
    };

    private HomeworkIdSearchHook() {}

    static void init(ClassLoader loader) {
        try {
            Class<?> page = CompatReflect.findClass(
                    "com.zdsoft.newsquirrel.android.fragment.studentNewVersion.homepage.StudentHomeworkFragment",
                    loader);
            XposedBridge.hookAllMethods(page, "initView", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        attach(param.thisObject);
                    } catch (Throwable error) {
                        ModuleLog.log("[BetterMSYK] student ID search setup failed: "
                                + error.getClass().getSimpleName());
                    }
                }
            });
        } catch (Throwable error) {
            ModuleLog.log("[BetterMSYK] student ID search hook failed: "
                    + error.getClass().getSimpleName());
        }
    }

    private static void attach(Object fragment) {
        View root = (View) CompatReflect.callMethod(fragment, "getView");
        if (root == null) {
            return;
        }
        View submit = find(root, "hw_page_search_text");
        View input = find(root, "hw_page_search_edit");
        View pager = find(root, "pager_content");
        if (submit == null || !(input instanceof TextView) || pager == null
                || XposedHelpers.getAdditionalInstanceField(submit, KEY_ENABLED) != null) {
            return;
        }
        Object info = XposedHelpers.callMethod(submit, "getListenerInfo");
        View.OnClickListener original = (View.OnClickListener)
                XposedHelpers.getObjectField(info, "mOnClickListener");
        if (original == null) {
            return;
        }
        submit.setOnClickListener(view -> {
            Context context = view.getContext();
            Matcher match = INPUT.matcher(((TextView) input).getText().toString().trim());
            if (!context.getSharedPreferences("system_properties", Context.MODE_PRIVATE)
                    .getBoolean(KEY_ENABLED, false) || !match.matches()
                    || !Integer.valueOf(1).equals(CompatReflect.callMethod(pager, "getCurrentItem"))) {
                original.onClick(view);
                return;
            }
            try {
                if (!openLoaded(fragment, match.group(1))) {
                    Object host = CompatReflect.callMethod(fragment, "getActivity");
                    if (host instanceof Activity) {
                        lookup((Activity) host, submit, match.group(1));
                    }
                }
            } catch (Throwable error) {
                Toast.makeText(context, "无法打开该作业", Toast.LENGTH_SHORT).show();
            }
        });
        XposedHelpers.setAdditionalInstanceField(submit, KEY_ENABLED, Boolean.TRUE);
    }

    private static void lookup(Activity activity, View submit, String id) {
        submit.setEnabled(false);
        LOOKUP.execute(() -> {
            JSONObject data = null;
            try {
                ClassLoader loader = activity.getClassLoader();
                Class<?> app = CompatReflect.findClass(HOST + "NewSquirrelApplication", loader);
                Object user = CompatReflect.callStaticMethod(app, "getLoginUser");
                Object userId = CompatReflect.callMethod(user, "getLoginUserId");
                Object unitId = CompatReflect.callMethod(user, "getUnitId");
                Class<?> retrofit = CompatReflect.findClass(HOST + "net.RetrofitUtils", loader);
                Object api = CompatReflect.callStaticMethod(retrofit, "getApiUrl");
                Object request = CompatReflect.callMethod(api, "getHomeworkDetail",
                        id, "0", userId, unitId);
                Object response = CompatReflect.callMethod(request, "blockingFirst");
                data = new JSONObject((String) CompatReflect.callMethod(response, "string"));
            } catch (Exception error) {
                ModuleLog.log("[BetterMSYK] student ID lookup failed: "
                        + error.getClass().getSimpleName());
            }
            JSONObject result = data;
            activity.runOnUiThread(() -> {
                submit.setEnabled(true);
                if (!activity.isFinishing() && !activity.isDestroyed()
                        && submit.isAttachedToWindow()) {
                    handleResult(activity, id, result);
                }
            });
        });
    }

    private static void handleResult(Activity activity, String id, JSONObject result) {
        if (result == null) {
            toast(activity, "查询失败，请重试");
            return;
        }
        String message = result.optString("message");
        if (message.matches("^(该)?作业不存在[！!。]?$")) {
            toast(activity, "该作业不存在");
            return;
        }
        if (!"10000".equals(result.optString("code")) || result.has("isWithdrawal")) {
            showUnavailable(activity, "服务器未返回可打开的作业详情。");
            return;
        }
        int type = result.optInt("homeworkType", -1);
        int modifyNum = result.optInt("modifyNum", -1);
        if (type < 0 || modifyNum < 0) {
            showUnavailable(activity, "详情缺少作业类型或订正次数，无法安全打开。");
            return;
        }
        int tab;
        switch (result.optInt("statu", -1)) {
            case 1: tab = 0; break;
            case 4: tab = 1; break;
            case 3: tab = 2; break;
            case 2: tab = 3; break;
            default: tab = -1;
        }
        if (tab >= 0) {
            openDetail(activity, id, result, tab);
        } else {
            new AlertDialog.Builder(activity)
                    .setTitle("无法自动判断作业状态")
                    .setItems(STATES, (dialog, which) -> openDetail(activity, id, result, which))
                    .setNegativeButton("取消", null)
                    .show();
        }
    }

    private static void openDetail(Activity activity, String id, JSONObject data, int tab) {
        try {
            int type = data.getInt("homeworkType");
            if ((tab == 0 && data.optString("classId").isEmpty())
                    || (tab == 1 && !data.has("status"))
                    || (tab == 0 && type == 5 && !data.has("isNeedChecked"))) {
                showUnavailable(activity, "详情缺少所选状态需要的班级、作业状态或提交要求。");
                return;
            }
            String page = type == 7
                    ? "activity.student.homework.detail.dtk.StudentDtkHwDetailActivity"
                    : "activity.student.homework.detail.StudentHomeworkDetailActivity";
            Class<?> target = CompatReflect.findClass(HOST + page, activity.getClassLoader());
            Intent intent = new Intent(activity, target)
                    .putExtra("homeworkId", Integer.parseInt(id))
                    .putExtra("homeworkType", type)
                    .putExtra("modifyNum", data.getInt("modifyNum"))
                    .putExtra("listType", tab)
                    .putExtra("isShowAnswer", data.optInt("isShowAnswer"));
            if (tab == 0) {
                intent.putExtra("classId", data.getString("classId"));
                if (type == 5) {
                    intent.putExtra("isNeedSubmit", data.getInt("isNeedChecked"));
                }
            } else if (tab == 1) {
                intent.putExtra("status", data.getInt("status"));
            } else if (tab == 2) {
                intent.putExtra("isDZ", true);
            } else if (type == 7) {
                intent.putExtra("isDPG", true);
            }
            activity.startActivity(intent);
        } catch (Exception error) {
            toast(activity, "无法打开该作业");
        }
    }

    private static void showUnavailable(Activity activity, String message) {
        new AlertDialog.Builder(activity).setTitle("无法打开作业").setMessage(message)
                .setPositiveButton("返回", null).show();
    }

    private static void toast(Activity activity, String message) {
        Toast.makeText(activity, message, Toast.LENGTH_SHORT).show();
    }

    private static boolean openLoaded(Object fragment, String id) {
        List<?> tabs = (List<?>) CompatReflect.getField(fragment, "mTabFragmentList");
        for (int tab = 0; tab < Math.min(tabs.size(), OPEN.length); tab++) {
            Object page = tabs.get(tab);
            if (CompatReflect.callMethod(page, "getView") == null) {
                continue;
            }
            List<?> homework = (List<?>) CompatReflect.getField(page, "studentHomeWorkList");
            for (int index = 0; index < homework.size(); index++) {
                Object row = homework.get(index);
                if (row != null && id.equals(String.valueOf(
                        CompatReflect.callMethod(row, "getStudentHomeworkId")))) {
                    CompatReflect.callMethod(page, OPEN[tab], index);
                    return true;
                }
            }
        }
        return false;
    }

    private static View find(View root, String name) {
        int id = root.getResources().getIdentifier(name, "id", root.getContext().getPackageName());
        return id == 0 ? null : root.findViewById(id);
    }
}
