package com.youngsix6.bettermsyk.hook;

/** Foreground authentication state, driven by the host's Activity lifecycle. */
final class AppLockSession {
    private static final long NO_BACKGROUND = -1L;
    private static final long RECREATION_GRACE_MS = 700L;

    private long backgroundSince = NO_BACKGROUND;
    private boolean recreating;
    private boolean authenticated;

    boolean isAuthenticated() {
        return authenticated;
    }

    void reset(boolean authenticated) {
        this.authenticated = authenticated;
        backgroundSince = NO_BACKGROUND;
        recreating = false;
    }

    void leaveForeground(long now, boolean changingConfigurations) {
        if (backgroundSince == NO_BACKGROUND) {
            backgroundSince = now;
            recreating = changingConfigurations;
        }
    }

    void enterForeground(long now, long timeoutMs) {
        if (backgroundSince == NO_BACKGROUND) {
            return;
        }
        long elapsed = Math.max(0L, now - backgroundSince);
        boolean quickRecreation = recreating && elapsed < RECREATION_GRACE_MS;
        reset(authenticated && (quickRecreation || elapsed < timeoutMs));
    }
}
