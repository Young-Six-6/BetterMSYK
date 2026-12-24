package com.youngsix6.bettermsyk.hook;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * AccountID 工具页面入口与生命周期。
 */
public final class AccountIdToolHook {

    private static final String TAG = "[BetterMSYK]";
    private static final String ABOUT_ACTIVITY =
            "com.zdsoft.newsquirrel.android.activity.teacher.AboutMsykActivity";

    private AccountIdToolHook() {
    }

    public static void init(XC_LoadPackage.LoadPackageParam lpparam) {
        try {
            Class<?> activityClass =
                    CompatReflect.findClass(ABOUT_ACTIVITY, lpparam.classLoader);
            XposedBridge.hookMethod(
                    CompatReflect.findMethodExact(
                            activityClass, "onCreate", Bundle.class),
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            Activity activity = (Activity) param.thisObject;
                            Intent intent = activity.getIntent();
                            if (intent == null
                                    || !intent.getBooleanExtra(
                                    SettingsHook.EXTRA_ACCOUNT_ID_TOOLKIT,
                                    false)) {
                                return;
                            }
                            buildToolPage(activity);
                        }
                    });
            Class<?> fragmentActivityClass = CompatReflect.findClass(
                    "androidx.fragment.app.FragmentActivity",
                    lpparam.classLoader);
            XposedBridge.hookMethod(
                    CompatReflect.findMethodExact(
                            fragmentActivityClass, "onDestroy"),
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (param.thisObject instanceof Activity) {
                                AccountIdTool.detach(
                                        (Activity) param.thisObject);
                            }
                        }
                    });
            ModuleLog.log(TAG + " AccountIdToolHook registered.");
        } catch (Throwable t) {
            ModuleLog.log(TAG + " AccountIdToolHook init failed: "
                    + t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    private static void buildToolPage(Activity activity) {
        try {
            int titleId = activity.getResources().getIdentifier(
                    "common_title", "id", activity.getPackageName());
            View title = titleId == 0 ? null : activity.findViewById(titleId);
            if (title instanceof TextView) {
                ((TextView) title).setText("AccountID 工具");
            } else if (title != null) {
                try {
                    CompatReflect.callMethod(
                            title, "setText", "AccountID 工具");
                } catch (Throwable t) {
                    ModuleLog.log(TAG
                            + " AccountID 工具标题设置失败: "
                            + t.getClass().getSimpleName());
                }
            }

            View content = activity.findViewById(android.R.id.content);
            if (!(content instanceof ViewGroup)
                    || ((ViewGroup) content).getChildCount() == 0
                    || !(((ViewGroup) content).getChildAt(0)
                    instanceof ViewGroup)) {
                ModuleLog.log(TAG + " AccountID 工具根视图缺失");
                return;
            }

            ViewGroup pageRoot =
                    (ViewGroup) ((ViewGroup) content).getChildAt(0);
            while (pageRoot.getChildCount() > 2) {
                pageRoot.removeViewAt(2);
            }

            LinearLayout container = new LinearLayout(activity);
            container.setTag("bettermsyk_account_id_tool_container");
            container.setOrientation(LinearLayout.VERTICAL);
            container.setBackgroundColor(Color.WHITE);
            LinearLayout.LayoutParams containerLp =
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
            pageRoot.addView(container, containerLp);
            AccountIdTool.attach(activity, container);
            ModuleLog.log(TAG + " AccountID 工具页面初始化完成");
        } catch (Throwable t) {
            ModuleLog.log(TAG + " AccountID 工具页面失败: "
                    + t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }
}
