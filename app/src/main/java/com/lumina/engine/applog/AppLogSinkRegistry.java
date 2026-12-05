package com.lumina.engine.applog;

/** Process-wide hand-off between {@link AppLogSinkService} and the visible Logcat console. */
public final class AppLogSinkRegistry {

    public interface Sink {
        /** Called on the Binder thread with raw wire frames from an exported game. */
        void onAppLogFrames(String[] frames);
    }

    private static volatile Sink active;

    private AppLogSinkRegistry() {
    }

    public static Sink active() {
        return active;
    }

    public static void setActive(Sink sink) {
        active = sink;
    }

    public static void clear(Sink sink) {
        if (active == sink) active = null;
    }
}
