package com.madhmoun.jeebrelay;

import android.content.Context;
import android.content.SharedPreferences;

final class RelayConfig {
    static final String PREFS = "relay_config_v1";
    static final String KEY_ENDPOINT = "endpoint";
    static final String KEY_DEVICE_ID = "device_id";
    static final String KEY_LATEST_SCREEN = "latest_jaib_screen";
    static final String KEY_EXPECTED_RECIPIENT = "expected_recipient";
    static final String KEY_SCAN_REQUESTED = "scan_requested";
    static final String KEY_LAST_STATUS = "last_status";
    static final String JEEB_PACKAGE = "com.ahd.jaib";

    private RelayConfig() {}

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static String value(Context context, String key, String fallback) {
        return prefs(context).getString(key, fallback);
    }

    static String endpoint(Context context) {
        return value(context, KEY_ENDPOINT, "").trim();
    }

    static String deviceId(Context context) {
        return value(context, KEY_DEVICE_ID, "").trim();
    }

    static boolean isComplete(Context context) {
        return endpoint(context).startsWith("https://")
                && !deviceId(context).isEmpty()
                && expectedRecipient(context).matches("[0-9]{6,20}")
                && !CryptoStore.readSecret(context).isEmpty();
    }

    static String expectedRecipient(Context context) {
        return value(context, KEY_EXPECTED_RECIPIENT, "").replaceAll("[^0-9]", "");
    }

    static boolean scanRequested(Context context) {
        return prefs(context).getBoolean(KEY_SCAN_REQUESTED, false);
    }

    static void requestScan(Context context, boolean requested) {
        prefs(context).edit().putBoolean(KEY_SCAN_REQUESTED, requested).apply();
    }

    static void status(Context context, String value) {
        prefs(context).edit().putString(KEY_LAST_STATUS, value).apply();
    }
}
