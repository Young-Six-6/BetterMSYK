package com.youngsix6.bettermsyk.hook;

/** Dependency-free smoke test for the app lock's timing boundaries. */
public final class AppLockSessionTest {
    public static void main(String[] args) {
        AppLockSession lock = new AppLockSession();
        check(!lock.isAuthenticated(), "Cold launch starts locked");
        lock.enterForeground(1L, 30_000L);
        check(!lock.isAuthenticated(), "Foreground does not authenticate a cold session");

        lock.reset(true);
        lock.leaveForeground(0L, false);
        lock.enterForeground(100L, 0L);
        check(!lock.isAuthenticated(), "Quick return from Home relocks in immediate mode");

        lock.reset(true);
        lock.enterForeground(200L, 0L);
        check(lock.isAuthenticated(), "Switching activities while still visible does not relock");
        lock.leaveForeground(300L, true);
        lock.enterForeground(999L, 0L);
        check(lock.isAuthenticated(), "Short configuration recreation preserves authentication");
        lock.leaveForeground(1_000L, true);
        lock.enterForeground(1_700L, 0L);
        check(!lock.isAuthenticated(), "Long recreation still honors the timeout");

        lock.reset(true);
        lock.leaveForeground(4_000L, false);
        lock.enterForeground(33_999L, 30_000L);
        check(lock.isAuthenticated(), "Return before the timeout stays unlocked");
        lock.leaveForeground(40_000L, false);
        lock.leaveForeground(40_700L, false);
        lock.enterForeground(70_000L, 30_000L);
        check(!lock.isAuthenticated(), "Repeated stops cannot move the timeout deadline");
        System.out.println("AppLockSession: all timing checks passed");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
