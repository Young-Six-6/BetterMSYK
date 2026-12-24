package com.youngsix6.bettermsyk.hook;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;

final class ThemeArtworkTint {
    private static final float LESSON_GREEN_RED_WEIGHT = -184f / 255f;
    private static final String STUDENT_PROFILE =
            "com.zdsoft.newsquirrel.android.activity.student.PersonCenterStuActivity";
    private static final String STUDENT_REPORT =
            "com.zdsoft.newsquirrel.android.activity.student.StudentReportCardDetailActivity";
    private static final String TEACHER_REPORT =
            "com.zdsoft.newsquirrel.android.activity.teacher.homework.result.HomeworkStudentScoreDetailActivity";
    private static final Map<View, Artwork> ARTWORK = new WeakHashMap<>();
    private static final Map<View, Boolean> MIXED_ARTWORK = new WeakHashMap<>();
    private static final Map<Drawable, AppliedTint> TINTS = new WeakHashMap<>();
    private static final Map<ImageView, EmptyIllustration> EMPTY_ILLUSTRATIONS =
            new WeakHashMap<>();

    private enum Tone {
        STUDENT_HEADER(0xff20c070, -1f, 1f, false),
        SCORE_HEADER(0xff22c870, -1f, 1f, false),
        SCORE_REPORT(0xff49ba49, -1f, 1f, false),
        SCORE_BLUE(0xff0091ff, -1f, 0f, false),
        SCORE_CARD(0xffe8f8e8, -1f, 1f, true),
        PROFILE_ICON(0xff00bf5b, -1f, 1f, false),
        WISDOM_CARD(0xffe2f7ed, -1f, 1f, true),
        PRIMARY_HOME(0xff089058, -1f, 1f, false),
        PRIMARY_BOARD(0xffffe098, 1f, 0f, true),
        TEACHER_HEADER(0xffe0f0ff, -1f, 0f, true),
        LESSON_PALE(0xffd8f7da, LESSON_GREEN_RED_WEIGHT, 1f, true),
        LESSON_PANEL(0xff00b850, LESSON_GREEN_RED_WEIGHT, 1f, false),
        LESSON_ORANGE(0xffff8e06, 1f, 0f, false);

        final int color;
        final float redWeight;
        final float greenWeight;
        final boolean lightSurface;

        Tone(int color, float redWeight, float greenWeight, boolean lightSurface) {
            this.color = color;
            this.redWeight = redWeight;
            this.greenWeight = greenWeight;
            this.lightSurface = lightSurface;
        }
    }

    private static final class Artwork {
        final Tone tone;
        final boolean image;
        final WeakReference<Drawable> shape;
        final WeakReference<Bitmap> bitmap;

        Artwork(Tone tone, Drawable drawable, boolean image) {
            this.tone = tone;
            this.image = image;
            shape = new WeakReference<>(drawable);
            bitmap = drawable instanceof BitmapDrawable
                    ? new WeakReference<>(((BitmapDrawable) drawable).getBitmap()) : null;
        }

        boolean matches(Drawable drawable) {
            if (bitmap == null) {
                return drawable == shape.get();
            }
            Bitmap source = bitmap.get();
            return source != null && drawable instanceof BitmapDrawable
                    && ((BitmapDrawable) drawable).getBitmap() == source;
        }
    }

    private static final class AppliedTint {
        final ThemeColorHook.Palette palette;
        final ColorFilter original;
        final ColorFilter applied;

        AppliedTint(ThemeColorHook.Palette palette, ColorFilter original, ColorFilter applied) {
            this.palette = palette;
            this.original = original;
            this.applied = applied;
        }
    }

    private static final class EmptyIllustration {
        final BitmapDrawable original;
        final BitmapDrawable applied;
        final ThemeColorHook.Palette palette;

        EmptyIllustration(BitmapDrawable original, BitmapDrawable applied,
                ThemeColorHook.Palette palette) {
            this.original = original;
            this.applied = applied;
            this.palette = palette;
        }
    }

    private ThemeArtworkTint() {
    }

    static void markLayout(View root, String layout) {
        switch (layout) {
            case "fragment_student_main":
                markMixed(find(root, "top"));
                break;
            case "fragment_student_wisdom":
                markWisdom(root);
                break;
            case "fragment_student_main_primary":
                if (android.os.Build.VERSION.SDK_INT >= 33) {
                    markMixed(root);
                } else {
                    mark(root, Tone.PRIMARY_HOME);
                }
                View boards = child(root, 2);
                mark(child(boards, 0), Tone.PRIMARY_BOARD);
                mark(child(boards, 1), Tone.PRIMARY_BOARD);
                break;
            case "fragment_student_score":
                mark(child(root, 0), Tone.SCORE_HEADER);
                mark(child(root, 1), Tone.SCORE_HEADER);
                break;
            case "item_student_score_homework":
                markImage(child(root, 1), Tone.SCORE_CARD);
                break;
            case "activity_student_report_card_detail":
                mark(child(child(child(child(child(root, 0), 0), 0), 0), 0), Tone.SCORE_REPORT);
                break;
            case "activity_homework_student_score_detail":
                markImage(find(root, "iv_title_bg"), Tone.SCORE_BLUE);
                break;
            case "activity_composition_personal_report":
            case "activity_composition_general_report":
                markMixed(root);
                break;
            case "fragment_teacher_main_new":
                mark(child(child(root, 0), 0), Tone.TEACHER_HEADER);
                break;
            case "fragment_student_lesson":
                markStudentLesson(root);
                break;
            default:
                break;
        }
    }

    static void apply(Activity activity, boolean darkMode) {
        View decor = activity.getWindow().getDecorView();
        ThemeColorHook.Palette palette = ThemeColorHook.readPalette(activity);
        String page = activity.getClass().getName();
        if (find(decor, "cl_problem_square") != null && find(decor, "view_case_empty") != null) {
            markWisdom(decor);
        }
        if (STUDENT_PROFILE.equals(page)) {
            View profile = find(decor, "personal_center_relative");
            mark(child(profile, 0), Tone.STUDENT_HEADER);
            tintProfileIcons(profile, palette, darkMode);
        } else if (STUDENT_REPORT.equals(page) || TEACHER_REPORT.equals(page)) {
            View report = child(activity.findViewById(android.R.id.content), 0);
            if (report != null) {
                markLayout(report, STUDENT_REPORT.equals(page)
                        ? "activity_student_report_card_detail" : "activity_homework_student_score_detail");
            }
        } else if (page.equals("com.zdsoft.newsquirrel.android.activity.student.composition.CompositionPersonalReportActivity")
                || page.equals("com.zdsoft.newsquirrel.android.activity.student.composition.CompositionGeneralReportActivity")) {
            markMixed(child(activity.findViewById(android.R.id.content), 0));
        }
        for (View view : MIXED_ARTWORK.keySet()) {
            if (view != null && view.getRootView() == decor) {
                ThemeGreenRender.apply(view, palette, darkMode);
            }
        }
        for (Map.Entry<View, Artwork> entry : ARTWORK.entrySet()) {
            View view = entry.getKey();
            if (view != null && view.getRootView() == decor) {
                apply(view, entry.getValue(), palette, darkMode);
            }
        }
    }

    static void markWisdom(View root) {
        mark(find(root, "cl_problem_square"), Tone.WISDOM_CARD);
        mark(find(root, "view_typical_case_click"), Tone.WISDOM_CARD);
        ThemeColorHook.Palette palette = ThemeColorHook.readPalette(root.getContext());
        tintEmptyIllustration(find(root, "view_empty"), palette);
        tintEmptyIllustration(find(root, "view_case_empty"), palette);
    }

    private static void tintEmptyIllustration(View view, ThemeColorHook.Palette palette) {
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                tintEmptyIllustration(group.getChildAt(i), palette);
            }
            return;
        }
        if (!(view instanceof ImageView)
                || !(((ImageView) view).getDrawable() instanceof BitmapDrawable)) {
            return;
        }
        ImageView image = (ImageView) view;
        BitmapDrawable current = (BitmapDrawable) image.getDrawable();
        EmptyIllustration cached = EMPTY_ILLUSTRATIONS.get(image);
        boolean active = cached != null && current == cached.applied;
        if (palette == ThemeColorHook.Palette.ORIGINAL) {
            EMPTY_ILLUSTRATIONS.remove(image);
            if (active) {
                image.setImageDrawable(cached.original);
            }
            return;
        }
        if (active && cached.palette == palette) {
            return;
        }
        BitmapDrawable original = active ? cached.original : current;
        Bitmap source = original.getBitmap();
        if (source.getConfig() == Bitmap.Config.HARDWARE || source.getWidth() > 800
                || source.getHeight() > 800) {
            return;
        }
        int width = source.getWidth();
        int height = source.getHeight();
        int[] pixels = new int[width * height];
        source.getPixels(pixels, 0, width, 0, 0, width, height);
        for (int i = 0; i < pixels.length; i++) {
            int color = pixels[i];
            int red = Color.red(color);
            int green = Color.green(color);
            int blue = Color.blue(color);
            int floor = Math.min(red, blue);
            int range = green - floor;
            if (Color.alpha(color) > 0 && green - Math.max(red, blue) > 8
                    && (blue - red) * 4 < range * 3) {
                pixels[i] = Color.argb(Color.alpha(color),
                        channel(floor, range, Color.red(palette.accent)),
                        channel(floor, range, Color.green(palette.accent)),
                        channel(floor, range, Color.blue(palette.accent)));
            }
        }
        Bitmap tinted = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888);
        tinted.setDensity(source.getDensity());
        BitmapDrawable applied = new BitmapDrawable(image.getResources(), tinted);
        EMPTY_ILLUSTRATIONS.put(image, new EmptyIllustration(original, applied, palette));
        image.setImageDrawable(applied);
    }

    private static int channel(int floor, int range, int accent) {
        return Math.min(255, floor + range * accent / 191);
    }

    private static void markMixed(View view) {
        if (view != null && MIXED_ARTWORK.put(view, Boolean.TRUE) == null) {
            view.post(() -> ThemeGreenRender.apply(view, ThemeColorHook.readPalette(view.getContext()),
                    DarkModeHook.isEnabled(view.getContext())));
        }
    }

    private static void tintProfileIcons(View view, ThemeColorHook.Palette palette, boolean darkMode) {
        if (view instanceof TextView) {
            for (Drawable icon : ((TextView) view).getCompoundDrawables()) {
                if (icon instanceof BitmapDrawable) {
                    applyTint(icon, Tone.PROFILE_ICON, palette, darkMode);
                }
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int index = 0; index < group.getChildCount(); index++) {
                tintProfileIcons(group.getChildAt(index), palette, darkMode);
            }
        }
    }

    private static void mark(View view, Tone tone) {
        if (view != null && view.getBackground() instanceof BitmapDrawable) {
            mark(view, tone, view.getBackground(), false);
        }
    }

    private static void markStudentLesson(View root) {
        View enter = find(root, "btn_into_classroom");
        if (enter == null || !(enter.getParent() instanceof ViewGroup)) {
            return;
        }
        ViewGroup card = (ViewGroup) enter.getParent();
        for (int index = 0; index < 3; index++) {
            markShape(child(card, index), Tone.LESSON_PALE);
        }
        markImage(child(card, 3), Tone.LESSON_PALE);
        markImage(child(card, 4), Tone.LESSON_PALE);
        markImage(child(card, 5), Tone.LESSON_PALE);
        markImage(child(card, 7), Tone.LESSON_PANEL);
        markImage(child(card, 8), Tone.LESSON_PALE);
        markImage(child(card, 9), Tone.LESSON_PALE);
        markShape(child(card, 10), Tone.LESSON_ORANGE);
        markShape(enter, Tone.LESSON_ORANGE);
        markShape(find(root, "linshi_view"), Tone.LESSON_ORANGE);
        markImage(child(root, 3), Tone.LESSON_PALE);
    }

    private static void markShape(View view, Tone tone) {
        Drawable background = view == null ? null : view.getBackground();
        if (background instanceof GradientDrawable || background instanceof StateListDrawable) {
            mark(view, tone, background, false);
        }
    }

    private static void markImage(View view, Tone tone) {
        if (view instanceof ImageView && ((ImageView) view).getDrawable() instanceof BitmapDrawable) {
            mark(view, tone, ((ImageView) view).getDrawable(), true);
        }
    }

    private static void mark(View view, Tone tone, Drawable drawable, boolean image) {
        if (ARTWORK.containsKey(view)) {
            return;
        }
        Artwork artwork = new Artwork(tone, drawable, image);
        ARTWORK.put(view, artwork);
        view.post(() -> apply(view, artwork, ThemeColorHook.readPalette(view.getContext()),
                DarkModeHook.isEnabled(view.getContext())));
    }

    private static void apply(View view, Artwork artwork, ThemeColorHook.Palette palette,
            boolean darkMode) {
        Drawable background = artwork.image ? ((ImageView) view).getDrawable() : view.getBackground();
        if (background == null || !artwork.matches(background)) {
            return;
        }
        if (background instanceof StateListDrawable) {
            if (palette != ThemeColorHook.Palette.ORIGINAL || !TINTS.isEmpty()) {
                StateListDrawable states = (StateListDrawable) background;
                for (int index = 0; index < states.getStateCount(); index++) {
                    applyTint(states.getStateDrawable(index), artwork.tone, palette, darkMode);
                }
            }
            return;
        }
        applyTint(background, artwork.tone, palette, darkMode);
    }

    private static void applyTint(Drawable background, Tone tone, ThemeColorHook.Palette palette,
            boolean darkMode) {
        if (background instanceof LayerDrawable) {
            LayerDrawable layers = (LayerDrawable) background;
            for (int index = 0; index < layers.getNumberOfLayers(); index++) {
                applyTint(layers.getDrawable(index), tone, palette, darkMode);
            }
            return;
        }
        ColorFilter current = background.getColorFilter();
        AppliedTint previous = TINTS.get(background);
        boolean hasOverride = previous != null && current == previous.applied;
        if (palette == ThemeColorHook.Palette.ORIGINAL) {
            TINTS.remove(background);
            if (hasOverride) {
                background.setColorFilter(previous.original);
            }
            return;
        }
        if (hasOverride && previous.palette == palette) {
            return;
        }
        ColorFilter original = hasOverride ? previous.original : current;
        boolean teacherDimmed = darkMode && tone == Tone.TEACHER_HEADER
                && original instanceof PorterDuffColorFilter;
        if (original != null && !teacherDimmed) {
            return;
        }

        int accent = palette.accent;
        if (tone.lightSurface) {
            accent = Color.rgb(255 - (255 - Color.red(accent)) / 5,
                    255 - (255 - Color.green(accent)) / 5,
                    255 - (255 - Color.blue(accent)) / 5);
        }
        ColorFilter filter = tone == Tone.LESSON_PANEL
                ? lessonPanelFilter(accent)
                : ThemeColorHook.accentFilter(tone.color, accent, tone.redWeight,
                        tone.greenWeight, teacherDimmed ? DarkModeHook.TEACHER_ART_DIM : Color.WHITE);
        background.mutate().setColorFilter(filter);
        TINTS.put(background, new AppliedTint(palette, original, filter));
    }

    private static ColorFilter lessonPanelFilter(int accent) {
        ColorMatrix matrix = new ColorMatrix();
        ThemeColorHook.mapAccent(matrix, Tone.LESSON_PANEL.color, accent,
                LESSON_GREEN_RED_WEIGHT, 1f);
        int badge = Color.rgb(Color.red(accent) * 2 / 3, Color.green(accent) * 2 / 3,
                Color.blue(accent) * 2 / 3);
        // The orange history badge is part of the green bitmap. Each projection
        // leaves the other source color unchanged.
        ThemeColorHook.mapAccent(matrix, 0xffffb800, badge, 1f, 80f / 104f);
        return new ColorMatrixColorFilter(matrix);
    }

    private static View find(View root, String name) {
        int id = root.getResources().getIdentifier(name, "id", root.getContext().getPackageName());
        return id == 0 ? null : root.findViewById(id);
    }

    private static View child(View view, int index) {
        return view instanceof ViewGroup ? ((ViewGroup) view).getChildAt(index) : null;
    }
}
