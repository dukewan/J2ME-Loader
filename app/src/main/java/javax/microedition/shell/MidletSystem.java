package javax.microedition.shell;

import android.text.TextUtils;
import android.util.Log;

import androidx.annotation.Keep;

import java.util.HashMap;
import java.util.Map;

import javax.microedition.lcdui.Display;

/** {@link java.lang.System} Delegate for Midlet */
@Keep
public final class MidletSystem {
    private static final String TAG = MidletSystem.class.getName();
    private static final Map<String, String> PROPERTY = new HashMap<>();

    static void setProperty(String key, String value) {
        PROPERTY.put(key, value);
    }

    public static String getProperty(String key) {
        String value = PROPERTY.get(key);
        if (Display.isMultiTouchSupported() && key.equals("com.nokia.pointer.number")) {
            return Display.getDisplay(null).getPointerNumber();
        }
        // 游典: what Android's own VM would answer for its machine is not a phone's to give: a phone has no
        // "os.name", and a game that looks for a computer's there (天龙八部-杀神无双: substring(0, 7) of it,
        // for "Windows") fell over "Linux" as it opened.
        if (TextUtils.isEmpty(value) && !ofThisMachine(key)) value = System.getProperty(key);

        Log.d(TAG, "System.getProperty: " + key + "=" + value);
        return value;
    }

    static boolean ofThisMachine(String key) {
        return key.startsWith("os.") || key.startsWith("java.vm") || key.startsWith("java.vendor")
                || key.startsWith("java.runtime") || key.startsWith("java.home") || key.startsWith("user.");
    }
}
