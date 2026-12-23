package com.youngsix6.bettermsyk.hook;

import android.graphics.Color;
import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.os.Build;
import android.view.View;

import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

final class ThemeGreenRender {
    private static final Map<View, Integer> APPLIED = new WeakHashMap<>();
    private static boolean unavailable;

    private ThemeGreenRender() {
    }

    static boolean hasOverrides() {
        return !APPLIED.isEmpty();
    }

    static void apply(View view, ThemeColorHook.Palette palette, boolean dark) {
        if (view == null || Build.VERSION.SDK_INT < 33) {
            return;
        }
        if (palette == ThemeColorHook.Palette.ORIGINAL) {
            if (APPLIED.remove(view) != null) {
                view.setRenderEffect(null);
            }
            return;
        }
        int accent = dark ? palette.lightAccent : palette.accent;
        if (!unavailable && !Integer.valueOf(accent).equals(APPLIED.get(view))) {
            try {
                view.setRenderEffect(Api33.effect(accent));
                APPLIED.put(view, accent);
            } catch (RuntimeException error) {
                unavailable = true;
                ModuleLog.log("[BetterMSYK] green render effect failed: " + error.getMessage());
            }
        }
    }

    private static final class Api33 {
        private static final Map<Integer, RenderEffect> EFFECTS = new HashMap<>();

        static RenderEffect effect(int accent) {
            return EFFECTS.computeIfAbsent(accent, color -> {
                RuntimeShader shader = new RuntimeShader(
                        "uniform shader content; uniform float3 accent;"
                        + "half4 main(float2 p) { half4 pixel = content.eval(p);"
                        + " if (pixel.a <= 0.0) return pixel;"
                        + " float3 rgb = float3(pixel.rgb) / float(pixel.a);"
                        + " float range = rgb.g - min(rgb.r, rgb.b);"
                        + " float mask = smoothstep(0.008, 0.035, rgb.g-max(rgb.r,rgb.b));"
                        + " mask *= 1.0-smoothstep(0.65,0.85,(rgb.b-rgb.r)/max(range,0.001));"
                        + " if (mask <= 0.0) return pixel;"
                        + " float3 mapped = clamp(float3(min(rgb.r,rgb.b))"
                        + " + accent*range/0.75, 0.0, 1.0);"
                        + " return half4(half3(mix(rgb,mapped,mask)*float(pixel.a)),pixel.a); }");
                shader.setFloatUniform("accent", Color.red(color) / 255f,
                        Color.green(color) / 255f, Color.blue(color) / 255f);
                return RenderEffect.createRuntimeShaderEffect(shader, "content");
            });
        }
    }
}
