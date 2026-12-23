package com.youngsix6.bettermsyk.hook;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.RenderEffect;
import android.view.View;
import android.widget.ImageView;
import android.widget.RadioButton;

import java.util.Map;
import java.util.WeakHashMap;

final class ThemeColorHook {
    private static final String KEY_PALETTE = "themeAccentPalette";
    private static final String STUDENT_HOME =
            "com.zdsoft.newsquirrel.android.activity.studentNewVersion.StudentMainActivity";
    private static final String TEACHER_HOME =
            "com.zdsoft.newsquirrel.android.activity.teacher.TeacherMainActivity";
    private static final String[] STUDENT_NAVIGATION = {
            "radioMain", "radioLesson", "radioHomework", "radioScore",
            "radioQuestion", "radioWisdom"
    };
    private static final String[] TEACHER_NAVIGATION = {
            "teacher_menu_main_radio", "teacher_menu_classroom_radio",
            "teacher_menu_prepare_lessons_radio", "teacher_menu_homework_radio",
            "teacher_menu_gardener_radio", "teacher_menu_material_radio"
    };
    private static final String[] STUDENT_ICONS = {
            "anim_main", "anim_lesson", "anim_homework", "anim_score",
            "anim_question", "anim_wisdom"
    };
    private static final String[] TEACHER_ICONS = {
            "teacher_menu_main", "teacher_menu_classroom", "teacher_menu_prepare_lessons",
            "teacher_menu_homework", "teacher_menu_gardener", "teacher_menu_material"
    };
    private static final int[] CHECKED = {android.R.attr.state_checked};
    private static final int[] DEFAULT = {};
    private static final Map<RadioButton, NavigationColors> NAVIGATION_COLORS =
            new WeakHashMap<>();
    private static final Map<ImageView, IconColors> ICON_COLORS = new WeakHashMap<>();

    enum Palette {
        ORIGINAL("原始配色", 0xff386a4d, 0xff386a4d),
        BLUE("海蓝", 0xff175a9b, 0xff82c6ff),
        TEAL("青绿", 0xff00695e, 0xff6fdbca),
        PURPLE("紫藤", 0xff6546a2, 0xffc6b3ff),
        AMBER("琥珀", 0xff8a4900, 0xffffbd74),
        ROSE("玫红", 0xffa13563, 0xffffafcf);

        final String label;
        final int accent;
        final int lightAccent;

        Palette(String label, int accent, int lightAccent) {
            this.label = label;
            this.accent = accent;
            this.lightAccent = lightAccent;
        }
    }

    private static final class NavigationColors {
        final ColorStateList original;
        final ColorStateList applied;

        NavigationColors(ColorStateList original, ColorStateList applied) {
            this.original = original;
            this.applied = applied;
        }
    }

    private enum IconSource {
        STUDENT(0xff00bf5b, -1f, 1f, true),
        PRIMARY(0xffffe600, 1f, -0.54f, true),
        TEACHER(0xff27a2ff, -1f, 0f, false),
        TEACHER_GARDENER(0xff0091ff, -1f, 0f, false);

        final int color;
        final float redWeight;
        final float greenWeight;
        final boolean animated;

        IconSource(int color, float redWeight, float greenWeight, boolean animated) {
            this.color = color;
            this.redWeight = redWeight;
            this.greenWeight = greenWeight;
            this.animated = animated;
        }

        ColorFilter recolor(int accent) {
            // A zero-sum channel difference leaves grays, white and black intact.
            // The primary palette's weights also retain the light green decoration.
            return accentFilter(color, accent, redWeight, greenWeight, Color.WHITE);
        }
    }

    private static final class IconColors {
        final IconSource source;
        final int accent;
        final ColorFilter original;
        final ColorFilter applied;

        IconColors(IconSource source, int accent, ColorFilter original, ColorFilter applied) {
            this.source = source;
            this.accent = accent;
            this.original = original;
            this.applied = applied;
        }
    }

    private ThemeColorHook() {
    }

    static ColorFilter accentFilter(int color, int accent, float redWeight,
            float greenWeight, int multiply) {
        ColorMatrix matrix = new ColorMatrix();
        mapAccent(matrix, color, accent, redWeight, greenWeight);
        if (multiply != Color.WHITE) {
            ColorMatrix dim = new ColorMatrix();
            dim.setScale(Color.red(multiply) / 255f, Color.green(multiply) / 255f,
                    Color.blue(multiply) / 255f, 1f);
            matrix.postConcat(dim);
        }
        return new ColorMatrixColorFilter(matrix);
    }

    static void mapAccent(ColorMatrix matrix, int color, int accent,
            float redWeight, float greenWeight) {
        float[] weights = {redWeight, greenWeight, -redWeight - greenWeight};
        int[] source = {Color.red(color), Color.green(color), Color.blue(color)};
        int[] target = {Color.red(accent), Color.green(accent), Color.blue(accent)};
        float scale = weights[0] * source[0] + weights[1] * source[1]
                + weights[2] * source[2];
        float[] values = matrix.getArray();
        for (int row = 0; row < 3; row++) {
            float shift = (target[row] - source[row]) / scale;
            for (int column = 0; column < 3; column++) {
                values[row * 5 + column] += shift * weights[column];
            }
        }
    }

    static Palette readPalette(Context context) {
        SharedPreferences preferences = context.getSharedPreferences(
                "system_properties", Context.MODE_PRIVATE);
        String value = preferences.getString(KEY_PALETTE, Palette.ORIGINAL.name());
        for (Palette palette : Palette.values()) {
            if (palette.name().equals(value)) {
                return palette;
            }
        }
        return Palette.ORIGINAL;
    }

    static void savePalette(SharedPreferences preferences, Palette palette) {
        preferences.edit().putString(KEY_PALETTE, palette.name()).apply();
    }

    static void applyNavigation(Activity activity, boolean darkMode) {
        String[] viewNames;
        String[] iconNames;
        boolean teacher;
        switch (activity.getClass().getName()) {
            case STUDENT_HOME:
                viewNames = STUDENT_NAVIGATION;
                iconNames = STUDENT_ICONS;
                teacher = false;
                break;
            case TEACHER_HOME:
                viewNames = TEACHER_NAVIGATION;
                iconNames = TEACHER_ICONS;
                teacher = true;
                break;
            default:
                return;
        }

        Palette palette = readPalette(activity);
        if (palette == Palette.ORIGINAL && NAVIGATION_COLORS.isEmpty() && ICON_COLORS.isEmpty()) {
            return;
        }
        Resources resources = activity.getResources();
        String packageName = activity.getPackageName();
        for (int index = 0; index < viewNames.length; index++) {
            int id = resources.getIdentifier(viewNames[index], "id", packageName);
            View view = id == 0 ? null : activity.findViewById(id);
            if (!(view instanceof RadioButton)) {
                continue;
            }
            String iconName = iconNames[index];
            int iconId = resources.getIdentifier(iconName, "id", packageName);
            View iconView = iconId == 0 ? null : activity.findViewById(iconId);
            ImageView icon = iconView instanceof ImageView ? (ImageView) iconView : null;
            applyNavigationColor((RadioButton) view, icon, iconName, palette, teacher, darkMode);
        }
    }

    private static void applyNavigationColor(RadioButton button, ImageView icon, String iconName,
            Palette palette, boolean teacher, boolean darkMode) {
        ColorStateList current = button.getTextColors();
        NavigationColors colors = NAVIGATION_COLORS.get(button);
        boolean hasOverride = colors != null && current == colors.applied;
        if (palette == Palette.ORIGINAL) {
            NAVIGATION_COLORS.remove(button);
            if (hasOverride) {
                button.setTextColor(colors.original);
            }
            restoreIcon(icon);
            return;
        }

        ColorStateList original = hasOverride ? colors.original : current;
        int unchecked = original.getColorForState(DEFAULT, original.getDefaultColor());
        boolean primary = !teacher && Color.luminance(unchecked) > 0.8f;
        boolean dark = teacher || darkMode;
        int checked = dark ? palette.lightAccent : palette.accent;
        // The primary-school rail has a bright green background and white unchecked text.
        if (!dark && primary) {
            checked = Color.rgb(Color.red(checked) / 2, Color.green(checked) / 2,
                    Color.blue(checked) / 2);
        }
        if (icon != null) {
            IconSource source = primary ? IconSource.PRIMARY : IconSource.STUDENT;
            if (teacher) {
                source = "teacher_menu_gardener".equals(iconName)
                        ? IconSource.TEACHER_GARDENER : IconSource.TEACHER;
            }
            applyIcon(icon, source, checked);
        }
        if (hasOverride && current.getColorForState(CHECKED, unchecked) == checked) {
            return;
        }
        ColorStateList applied = new ColorStateList(
                new int[][]{CHECKED, DEFAULT}, new int[]{checked, unchecked});
        NAVIGATION_COLORS.put(button, new NavigationColors(original, applied));
        button.setTextColor(applied);
    }

    private static void applyIcon(ImageView icon, IconSource source, int accent) {
        IconColors colors = ICON_COLORS.get(icon);
        ColorFilter current = icon.getColorFilter();
        boolean hasOverride = colors != null && (source.animated || current == colors.applied);
        if (hasOverride && colors.source == source && colors.accent == accent) {
            return;
        }

        ColorFilter filter = source.recolor(accent);
        if (source.animated) {
            // Lottie draws both embedded images and fills, so filter the rendered view.
            icon.setRenderEffect(RenderEffect.createColorFilterEffect(filter));
        } else {
            icon.setColorFilter(filter);
        }
        ICON_COLORS.put(icon, new IconColors(source, accent,
                hasOverride ? colors.original : current, filter));
    }

    private static void restoreIcon(ImageView icon) {
        if (icon == null) {
            return;
        }
        IconColors colors = ICON_COLORS.remove(icon);
        if (colors == null) {
            return;
        }
        if (colors.source.animated) {
            icon.setRenderEffect(null);
        } else if (icon.getColorFilter() == colors.applied) {
            icon.setColorFilter(colors.original);
        }
    }
}
