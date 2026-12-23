package com.youngsix6.bettermsyk.hook;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.DrawableWrapper;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.Map;
import java.util.WeakHashMap;

final class ThemeWidgetTint {
    private static final String MATERIAL_TABS = "com.google.android.material.tabs.TabLayout";
    private static final String LINE_CHART = "com.github.mikephil.charting.charts.LineChart";
    private static final String ROUND_PROGRESS =
            "com.zdsoft.newsquirrel.android.customview.RoundProgressBar";
    private static final int[] SELECTED = {android.R.attr.state_selected};
    private static final int[] DEFAULT = {};
    private static final Map<Drawable, DrawableTint> DRAWABLES = new WeakHashMap<>();
    private static final Map<View, TabTint> TABS = new WeakHashMap<>();
    private static final Map<View, int[]> ROUND_BARS = new WeakHashMap<>();
    private static final Map<TextView, int[]> ACTION_TEXT = new WeakHashMap<>();

    private static final class DrawableTint {
        final ColorFilter filter;
        final int accent;

        DrawableTint(ColorFilter filter, int accent) {
            this.filter = filter;
            this.accent = accent;
        }
    }

    private static final class TabTint {
        final ColorStateList original;
        final ColorStateList applied;
        final int indicator;
        final int accent;

        TabTint(ColorStateList original, ColorStateList applied, int indicator, int accent) {
            this.original = original;
            this.applied = applied;
            this.indicator = indicator;
            this.accent = accent;
        }
    }

    private ThemeWidgetTint() {
    }

    static void apply(View root, boolean dark) {
        ThemeColorHook.Palette palette = ThemeColorHook.readPalette(root.getContext());
        if (palette == ThemeColorHook.Palette.ORIGINAL && DRAWABLES.isEmpty() && TABS.isEmpty()
                && ROUND_BARS.isEmpty() && ACTION_TEXT.isEmpty() && !ThemeGreenRender.hasOverrides()) {
            return;
        }
        applyTree(root, palette, dark);
    }

    private static void applyTree(View view, ThemeColorHook.Palette palette, boolean dark) {
        applyDrawable(view.getBackground(), palette, palette.accent);
        if (view instanceof ProgressBar) {
            Drawable progress = ((ProgressBar) view).getProgressDrawable();
            if (progress instanceof LayerDrawable) {
                Drawable fill = ((LayerDrawable) progress)
                        .findDrawableByLayerId(android.R.id.progress);
                applyDrawable(fill, palette, dark ? palette.lightAccent : palette.accent);
            } else {
                applyDrawable(progress, palette, dark ? palette.lightAccent : palette.accent);
            }
        } else if (view instanceof TextView) {
            if (view.isClickable() || isBlueAccent(((TextView) view).getCurrentTextColor())
                    || ACTION_TEXT.containsKey(view)) {
                applyActionText((TextView) view, palette, dark ? palette.lightAccent : palette.accent);
            }
        } else if (MATERIAL_TABS.equals(view.getClass().getName())) {
            applyTabs(view, palette, dark ? palette.lightAccent : palette.accent);
        } else if (LINE_CHART.equals(view.getClass().getName()) || view.getClass().getName().equals(
                "com.zdsoft.newsquirrel.android.customview.WritingAnalysisGaugeView")) {
            ThemeGreenRender.apply(view, palette, dark);
        } else if (ROUND_PROGRESS.equals(view.getClass().getName())) {
            applyRoundProgress(view, palette, dark ? palette.lightAccent : palette.accent);
        }

        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                applyTree(group.getChildAt(i), palette, dark);
            }
        }
    }

    private static void applyActionText(TextView view, ThemeColorHook.Palette palette, int accent) {
        if (view.getTextColors().isStateful()) {
            return;
        }
        int current = view.getCurrentTextColor();
        int[] saved = ACTION_TEXT.get(view);
        boolean hasOverride = saved != null && current == saved[1];
        if (palette == ThemeColorHook.Palette.ORIGINAL) {
            ACTION_TEXT.remove(view);
            if (hasOverride) {
                view.setTextColor(saved[0]);
            }
        } else if ((hasOverride && current != accent) || (!hasOverride && isAccent(current))) {
            ACTION_TEXT.put(view, new int[]{hasOverride ? saved[0] : current, accent});
            view.setTextColor(accent);
        }
    }

    private static void applyRoundProgress(View view, ThemeColorHook.Palette palette, int accent) {
        try {
            int current = (Integer) CompatReflect.callMethod(view, "getCircleColor");
            int[] saved = ROUND_BARS.get(view);
            boolean hasOverride = saved != null && current == saved[1];
            if (palette == ThemeColorHook.Palette.ORIGINAL) {
                ROUND_BARS.remove(view);
                if (hasOverride) {
                    CompatReflect.callMethod(view, "setCircleColor", saved[0]);
                    view.invalidate();
                }
            } else if ((hasOverride && current != accent) || (!hasOverride && isAccent(current))) {
                CompatReflect.callMethod(view, "setCircleColor", accent);
                ROUND_BARS.put(view, new int[]{hasOverride ? saved[0] : current, accent});
                view.invalidate();
            }
        } catch (RuntimeException ignored) {
            // Host versions with different progress setters retain their own colors.
        }
    }

    private static void applyDrawable(Drawable drawable, ThemeColorHook.Palette palette, int accent) {
        if (drawable instanceof GradientDrawable) {
            GradientDrawable gradient = (GradientDrawable) drawable;
            DrawableTint previous = DRAWABLES.get(gradient);
            ColorFilter current = gradient.getColorFilter();
            boolean hasOverride = previous != null && current == previous.filter;
            if (palette == ThemeColorHook.Palette.ORIGINAL) {
                DRAWABLES.remove(gradient);
                if (hasOverride) {
                    gradient.setColorFilter(null);
                }
                return;
            }
            if (current != null && (!hasOverride || previous.accent == accent)) {
                return;
            }
            ColorStateList solid = gradient.getColor();
            int[] colors = gradient.getColors();
            int original = solid != null ? solid.getDefaultColor() : gradientAccent(colors);
            boolean pale = original == 0xfff3fff8 || original == 0xffe5f4ff;
            if (!isAccent(original) && !pale) {
                return;
            }
            boolean blue = Color.blue(original) > Color.green(original);
            int target = pale ? Color.rgb(255 - (255 - Color.red(accent)) / 12,
                    255 - (255 - Color.green(accent)) / 12,
                    255 - (255 - Color.blue(accent)) / 12) : accent;
            ColorFilter filter = ThemeColorHook.accentFilter(
                    original, target, -1f, blue ? 0f : 1f, Color.WHITE);
            gradient.mutate().setColorFilter(filter);
            DRAWABLES.put(gradient, new DrawableTint(filter, accent));
        } else if (drawable instanceof StateListDrawable) {
            StateListDrawable states = (StateListDrawable) drawable;
            for (int i = 0; i < states.getStateCount(); i++) {
                applyDrawable(states.getStateDrawable(i), palette, accent);
            }
        } else if (drawable instanceof LayerDrawable) {
            LayerDrawable layers = (LayerDrawable) drawable;
            for (int i = 0; i < layers.getNumberOfLayers(); i++) {
                applyDrawable(layers.getDrawable(i), palette, accent);
            }
        } else if (drawable instanceof DrawableWrapper) {
            applyDrawable(((DrawableWrapper) drawable).getDrawable(), palette, accent);
        }
    }

    private static int gradientAccent(int[] colors) {
        if (colors != null) {
            for (int index = colors.length - 1; index >= 0; index--) {
                int color = colors[index];
                if (isAccent(color) || color == 0xfff3fff8 || color == 0xffe5f4ff) {
                    return color;
                }
            }
        }
        return 0;
    }

    private static void applyTabs(View view, ThemeColorHook.Palette palette, int accent) {
        try {
            TabTint previous = TABS.get(view);
            if (palette == ThemeColorHook.Palette.ORIGINAL) {
                if (previous != null) {
                    TABS.remove(view);
                    if (CompatReflect.callMethod(view, "getTabTextColors") == previous.applied) {
                        CompatReflect.callMethod(view, "setTabTextColors", previous.original);
                    }
                    Object sliding = CompatReflect.getField(view, "slidingTabIndicator");
                    Paint paint = (Paint) CompatReflect.getField(sliding, "selectedIndicatorPaint");
                    if (paint.getColor() == previous.accent) {
                        CompatReflect.callMethod(view, "setSelectedTabIndicatorColor", previous.indicator);
                    }
                }
                return;
            }
            ColorStateList current = (ColorStateList) CompatReflect.callMethod(view, "getTabTextColors");
            if (current == null || previous != null && previous.applied == current
                    && previous.accent == accent) {
                return;
            }
            ColorStateList original = previous != null && current == previous.applied
                    ? previous.original : current;
            if (!isAccent(original.getColorForState(SELECTED, original.getDefaultColor()))) {
                return;
            }
            Object sliding = CompatReflect.getField(view, "slidingTabIndicator");
            Paint paint = (Paint) CompatReflect.getField(sliding, "selectedIndicatorPaint");
            int indicator = previous != null && paint.getColor() == previous.accent
                    ? previous.indicator : paint.getColor();
            ColorStateList applied = new ColorStateList(new int[][]{SELECTED, DEFAULT},
                    new int[]{accent, original.getDefaultColor()});
            CompatReflect.callMethod(view, "setTabTextColors", applied);
            CompatReflect.callMethod(view, "setSelectedTabIndicatorColor", accent);
            TABS.put(view, new TabTint(original, applied, indicator, accent));
        } catch (RuntimeException ignored) {
            // Host versions with a different tab implementation keep their own colors.
        }
    }

    private static boolean isAccent(int color) {
        switch (color) {
            case 0xff00bf5b:
            case 0xff00ba58:
            case 0xff00b456:
            case 0xff25d367:
            case 0xff00aa8e:
            case 0xff079447:
            case 0xff49ba49:
            case 0xff43b244:
            case 0xff369637:
            case 0xff66bb6a:
                return true;
            default:
                return isBlueAccent(color);
        }
    }

    private static boolean isBlueAccent(int color) {
        switch (color) {
            case 0xff0091ff:
            case 0xff27a2ff:
            case 0xff40aaff:
            case 0xff1890ff:
            case 0xff008eff:
            case 0xff008cff:
            case 0xff3399ff:
            case 0xff66adff:
                return true;
            default:
                return false;
        }
    }
}
