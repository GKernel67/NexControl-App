package com.freerdp.freerdpcore.services;

import android.content.Context;
import android.graphics.Bitmap;

import java.util.concurrent.ConcurrentHashMap;

/**
 * NexControl's bridge to FreeRDP's Android JNI layer (libfreerdp-android.so).
 *
 * <p>The native library looks up this exact class name; it exports its functions as
 * {@code Java_com_freerdp_freerdpcore_services_LibFreeRDP_*} and calls the static {@code On*} methods
 * below by name and JNI signature (see client/Android/Studio/freeRDPCore/src/main/cpp in the FreeRDP
 * sources). Every callback the native code can invoke must exist here, even if NexControl ignores it:
 * {@code JNI_OnLoad} resolves some of them eagerly. The native code also instantiates this class once
 * through its no-argument constructor.
 *
 * <p>Written for NexControl; it is not derived from aFreeRDP's implementation.
 */
public final class LibFreeRDP {

    /** Receives the callbacks of one FreeRDP instance. Called on FreeRDP's own threads. */
    public interface Listener {
        void onPreConnect();

        void onConnectionSuccess();

        void onConnectionFailure();

        void onDisconnecting();

        void onDisconnected();

        void onSettingsChanged(int width, int height, int bpp);

        /** Fill in the builders and return true to continue, false to cancel. May block. */
        boolean onAuthenticate(StringBuilder username, StringBuilder domain, StringBuilder password, boolean gateway);

        /** Returns 0 (reject), 1 (accept and let FreeRDP store it) or 2 (accept for this session). May block. */
        int onVerifyCertificate(String host, long port, String commonName, String subject, String issuer,
                                String fingerprint, long flags);

        int onVerifyChangedCertificate(String host, long port, String commonName, String subject, String issuer,
                                       String fingerprint, String oldSubject, String oldIssuer,
                                       String oldFingerprint, long flags);

        void onGraphicsResize(int width, int height, int bpp);

        void onGraphicsUpdate(int x, int y, int width, int height);

        void onRemoteClipboardChanged(String data);

        /** New pointer shape: ARGB pixels (Android colour ints) with the hotspot. */
        void onPointerSet(int[] pixels, int width, int height, int hotX, int hotY);

        /** The server hid the pointer ({@code visible=false}) or reset it to the system default. */
        void onPointerVisibility(boolean visible);
    }

    private static final ConcurrentHashMap<Long, Listener> LISTENERS = new ConcurrentHashMap<>();
    private static final Throwable LOAD_ERROR;
    private static final String VERSION;

    static {
        Throwable error = null;
        String version = null;
        try {
            System.loadLibrary("freerdp-android");
            version = freerdp_get_jni_version();
            // Load the dependencies explicitly so their own JNI_OnLoad hooks run (as upstream does).
            String major = version.split("[.-]")[0];
            System.loadLibrary("freerdp-client" + major);
            System.loadLibrary("freerdp" + major);
            System.loadLibrary("winpr" + major);
        } catch (Throwable t) {
            error = t;
        }
        LOAD_ERROR = error;
        VERSION = version;
    }

    /** Instantiated once by the native code (jni_load_class); not for use from Java. */
    public LibFreeRDP() {
    }

    /** Null when the native libraries loaded; otherwise why they did not. */
    public static Throwable loadError() {
        return LOAD_ERROR;
    }

    public static String version() {
        return VERSION;
    }

    public static long newInstance(Context context, Listener listener) {
        long instance = freerdp_new(context);
        if (instance != 0) LISTENERS.put(instance, listener);
        return instance;
    }

    public static void freeInstance(long instance) {
        LISTENERS.remove(instance);
        freerdp_free(instance);
    }

    public static boolean parseArguments(long instance, String[] args) {
        return freerdp_parse_arguments(instance, args);
    }

    public static boolean connect(long instance) {
        return freerdp_connect(instance);
    }

    public static boolean disconnect(long instance) {
        return freerdp_disconnect(instance);
    }

    public static boolean updateGraphics(long instance, Bitmap bitmap, int x, int y, int width, int height) {
        return freerdp_update_graphics(instance, bitmap, x, y, width, height);
    }

    public static boolean sendCursorEvent(long instance, int x, int y, int flags) {
        return freerdp_send_cursor_event(instance, x, y, flags);
    }

    public static boolean sendKeyEvent(long instance, int virtualKey, boolean down) {
        return freerdp_send_key_event(instance, virtualKey, down);
    }

    public static boolean sendUnicodeKeyEvent(long instance, int codePoint, boolean down) {
        return freerdp_send_unicodekey_event(instance, codePoint, down);
    }

    public static boolean sendClipboardData(long instance, String data) {
        return freerdp_send_clipboard_data(instance, data);
    }

    public static boolean sendMonitorLayout(long instance, int width, int height) {
        return freerdp_send_monitor_layout(instance, width, height);
    }

    public static String lastErrorString(long instance) {
        return freerdp_get_last_error_string(instance);
    }

    // --- Natives (exported by libfreerdp-android.so) ---

    private static native String freerdp_get_jni_version();

    private static native long freerdp_new(Context context);

    private static native void freerdp_free(long instance);

    private static native boolean freerdp_parse_arguments(long instance, String[] args);

    private static native boolean freerdp_connect(long instance);

    private static native boolean freerdp_disconnect(long instance);

    private static native boolean freerdp_update_graphics(long instance, Bitmap bitmap, int x, int y, int width, int height);

    private static native boolean freerdp_send_cursor_event(long instance, int x, int y, int flags);

    private static native boolean freerdp_send_key_event(long instance, int keycode, boolean down);

    private static native boolean freerdp_send_unicodekey_event(long instance, int keycode, boolean down);

    private static native boolean freerdp_send_clipboard_data(long instance, String data);

    private static native boolean freerdp_send_monitor_layout(long instance, int width, int height);

    private static native String freerdp_get_last_error_string(long instance);

    // --- Callbacks invoked by the native code (names and signatures are part of the JNI contract) ---

    private static void OnPreConnect(long instance) {
        Listener l = LISTENERS.get(instance);
        if (l != null) l.onPreConnect();
    }

    private static void OnConnectionSuccess(long instance) {
        Listener l = LISTENERS.get(instance);
        if (l != null) l.onConnectionSuccess();
    }

    private static void OnConnectionFailure(long instance) {
        Listener l = LISTENERS.get(instance);
        if (l != null) l.onConnectionFailure();
    }

    private static void OnDisconnecting(long instance) {
        Listener l = LISTENERS.get(instance);
        if (l != null) l.onDisconnecting();
    }

    private static void OnDisconnected(long instance) {
        Listener l = LISTENERS.get(instance);
        if (l != null) l.onDisconnected();
    }

    private static void OnSettingsChanged(long instance, int width, int height, int bpp) {
        Listener l = LISTENERS.get(instance);
        if (l != null) l.onSettingsChanged(width, height, bpp);
    }

    private static boolean OnAuthenticate(long instance, StringBuilder username, StringBuilder domain, StringBuilder password) {
        Listener l = LISTENERS.get(instance);
        return l != null && l.onAuthenticate(username, domain, password, false);
    }

    private static boolean OnGatewayAuthenticate(long instance, StringBuilder username, StringBuilder domain, StringBuilder password) {
        Listener l = LISTENERS.get(instance);
        return l != null && l.onAuthenticate(username, domain, password, true);
    }

    private static int OnVerifyCertificateEx(long instance, String host, long port, String commonName, String subject,
                                             String issuer, String fingerprint, long flags) {
        Listener l = LISTENERS.get(instance);
        return l == null ? 0 : l.onVerifyCertificate(host, port, commonName, subject, issuer, fingerprint, flags);
    }

    private static int OnVerifyChangedCertificateEx(long instance, String host, long port, String commonName,
                                                    String subject, String issuer, String fingerprint,
                                                    String oldSubject, String oldIssuer, String oldFingerprint,
                                                    long flags) {
        Listener l = LISTENERS.get(instance);
        return l == null ? 0 : l.onVerifyChangedCertificate(host, port, commonName, subject, issuer, fingerprint,
                oldSubject, oldIssuer, oldFingerprint, flags);
    }

    /** RemoteApp and camera redirection are experimental upstream; NexControl does not enable them. */
    private static boolean OnExperimentalFeature(long instance, int feature) {
        return false;
    }

    private static void OnGraphicsResize(long instance, int width, int height, int bpp) {
        Listener l = LISTENERS.get(instance);
        if (l != null) l.onGraphicsResize(width, height, bpp);
    }

    private static void OnGraphicsUpdate(long instance, int x, int y, int width, int height) {
        Listener l = LISTENERS.get(instance);
        if (l != null) l.onGraphicsUpdate(x, y, width, height);
    }

    private static void OnRemoteClipboardChanged(long instance, String data) {
        Listener l = LISTENERS.get(instance);
        if (l != null) l.onRemoteClipboardChanged(data);
    }

    private static void OnRemoteClipboardImageChanged(long instance, byte[] data) {
        // Image clipboard is not supported.
    }

    // The pointer is not part of the framebuffer: the server sends its shape, the client draws it.
    private static void OnPointerSet(long instance, int[] pixels, int width, int height, int hotX, int hotY) {
        Listener l = LISTENERS.get(instance);
        if (l != null) l.onPointerSet(pixels, width, height, hotX, hotY);
    }

    private static void OnPointerSetNull(long instance) {
        Listener l = LISTENERS.get(instance);
        if (l != null) l.onPointerVisibility(false);
    }

    private static void OnPointerSetDefault(long instance) {
        Listener l = LISTENERS.get(instance);
        if (l != null) l.onPointerVisibility(true);
    }

    // RemoteApp (RAIL) is not used.
    private static void OnRailWindowUpdate(long instance, long windowId, int width, int height, int[] pixels) {
    }

    private static void OnRailWindowMove(long instance, long windowId, int x, int y, int width, int height) {
    }

    private static void OnRailWindowHide(long instance, long windowId) {
    }

    private static void OnRailWindowDestroy(long instance, long windowId) {
    }

    private static void OnRailSessionEnd(long instance) {
    }

    private static void OnRailMonitoredDesktop(long instance, long[] windowIds, long activeWindowId) {
    }
}
