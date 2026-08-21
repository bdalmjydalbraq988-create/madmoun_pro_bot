package com.madhmoun.jeebrelay;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.net.HttpURLConnection;
import java.net.URL;
import java.security.SecureRandom;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private EditText endpoint;
    private EditText deviceId;
    private EditText secret;
    private EditText expectedRecipient;
    private TextView status;
    private TextView latest;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setFlags(
                WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE
        );
        setTitle("Madhmoun Jeeb Relay");
        setContentView(buildView());
        load();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
    }

    private View buildView() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(18), dp(18), dp(36));
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        scroll.addView(root);

        TextView title = text("قارئ جيب الداخلي لمتجر مضمون", 24, true);
        root.addView(title);
        root.addView(text(
                "مخصص لـ Android 11. يفتح تطبيق جيب الرسمي ويقرأ نافذة بيانات "
                        + "الحركة فقط، ولا يكتب كلمة مرور أو PIN ولا ينفذ تحويلًا. "
                        + "يقبل التحويل الوارد الموجب إلى حساب المتجر ويرسله بتوقيع مشفّر.",
                15,
                false
        ));

        endpoint = field(root, "رابط الخادم HTTPS", "https://example.com/webhooks/jeeb-screen");
        deviceId = field(root, "هوية هذا الهاتف", "owner-phone-01");
        secret = field(root, "سر التوقيع (32 حرفًا على الأقل)", "");
        secret.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        expectedRecipient = field(root, "رقم حساب المتجر المستفيد في جيب", "رقم حساب جيب");
        expectedRecipient.setInputType(InputType.TYPE_CLASS_NUMBER);

        LinearLayout secretButtons = row();
        Button generate = button("توليد سر آمن");
        generate.setOnClickListener(view -> secret.setText(RelayProtocol.randomSecret()));
        Button copy = button("نسخ السر");
        copy.setOnClickListener(view -> copySecret());
        secretButtons.addView(generate, weight());
        secretButtons.addView(copy, weight());
        root.addView(secretButtons);

        root.addView(text("✅ القراءة مقفلة على تطبيق جيب الرسمي com.ahd.jaib", 15, true));

        Button save = button("حفظ الإعدادات");
        save.setBackgroundColor(Color.rgb(21, 101, 192));
        save.setTextColor(Color.WHITE);
        save.setOnClickListener(view -> save());
        root.addView(save, matchTall());

        Button permission = button("منح صلاحية قراءة شاشة جيب");
        permission.setOnClickListener(view -> openAccessibilityAccess());
        root.addView(permission, match());

        Button scan = button("فتح جيب وفحص التحويلات الواردة");
        scan.setBackgroundColor(Color.rgb(220, 20, 60));
        scan.setTextColor(Color.WHITE);
        scan.setOnClickListener(view -> openJaibAndScan());
        root.addView(scan, matchTall());

        Button health = button("اختبار اتصال الخادم");
        health.setOnClickListener(view -> testServer());
        root.addView(health, match());

        status = text("", 15, true);
        status.setTextColor(Color.rgb(27, 94, 32));
        root.addView(status);
        latest = text("لم تُقرأ نافذة بيانات حركة من تطبيق جيب بعد.", 13, false);
        latest.setTextIsSelectable(true);
        root.addView(latest);
        return scroll;
    }

    private void load() {
        SharedPreferences prefs = RelayConfig.prefs(this);
        endpoint.setText(prefs.getString(RelayConfig.KEY_ENDPOINT, ""));
        String id = prefs.getString(RelayConfig.KEY_DEVICE_ID, "");
        deviceId.setText(id.isEmpty() ? newDeviceId() : id);
        secret.setText(CryptoStore.readSecret(this));
        expectedRecipient.setText(prefs.getString(RelayConfig.KEY_EXPECTED_RECIPIENT, ""));
    }

    private boolean save() {
        try {
            String normalizedEndpoint = normalizeEndpoint(endpoint.getText().toString());
            String id = deviceId.getText().toString().trim();
            String clearSecret = secret.getText().toString().trim();
            String recipient = expectedRecipient.getText().toString().replaceAll("[^0-9]", "");
            if (!id.matches("[A-Za-z0-9][A-Za-z0-9._-]{2,63}")) {
                throw new IllegalArgumentException("هوية الهاتف غير صالحة");
            }
            if (clearSecret.length() < 32) {
                throw new IllegalArgumentException("سر التوقيع يجب أن يكون 32 حرفًا على الأقل");
            }
            if (!recipient.matches("[0-9]{6,20}")) {
                throw new IllegalArgumentException("رقم حساب المتجر في جيب غير صالح");
            }
            boolean committed = RelayConfig.prefs(this).edit()
                    .putString(RelayConfig.KEY_ENDPOINT, normalizedEndpoint)
                    .putString(RelayConfig.KEY_DEVICE_ID, id)
                    .putString(RelayConfig.KEY_EXPECTED_RECIPIENT, recipient)
                    .commit();
            if (!committed) {
                throw new IllegalStateException("تعذر حفظ الإعدادات");
            }
            CryptoStore.saveSecret(this, clearSecret);
            endpoint.setText(normalizedEndpoint);
            RelayConfig.status(this, "تم حفظ الإعدادات بأمان");
            RelayJobService.flushNow(this);
            refreshStatus();
            toast("تم الحفظ");
            return true;
        } catch (Exception error) {
            toast(error.getMessage() == null ? "الإعدادات غير صحيحة" : error.getMessage());
            return false;
        }
    }

    private void testServer() {
        String relayUrl;
        try {
            relayUrl = normalizeEndpoint(endpoint.getText().toString());
        } catch (Exception error) {
            toast(error.getMessage());
            return;
        }
        status.setText("جارٍ اختبار الخادم…");
        Executors.newSingleThreadExecutor().execute(() -> {
            HttpURLConnection connection = null;
            String result;
            try {
                connection = (HttpURLConnection) new URL(relayUrl + "/health").openConnection();
                connection.setInstanceFollowRedirects(false);
                connection.setConnectTimeout(12000);
                connection.setReadTimeout(12000);
                int code = connection.getResponseCode();
                result = code == 200
                        ? "✅ الخادم متصل. احفظ الإعدادات ثم فعّل قراءة شاشة جيب."
                        : "❌ رد الخادم HTTP " + code;
            } catch (Exception error) {
                result = "❌ تعذر الوصول إلى الخادم عبر HTTPS";
            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
            }
            String finalResult = result;
            runOnUiThread(() -> status.setText(finalResult));
        });
    }

    private void refreshStatus() {
        if (status == null) {
            return;
        }
        String services = Settings.Secure.getString(
                getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        );
        boolean permission = services != null && services.contains(getPackageName());
        int pending = PendingQueue.size(this);
        String last = RelayConfig.prefs(this).getString(RelayConfig.KEY_LAST_STATUS, "");
        status.setText(
                (permission ? "✅ صلاحية قراءة شاشة جيب مفعلة" : "⚠️ صلاحية قراءة شاشة جيب غير مفعلة")
                        + "\nالحركات المعلقة للإرسال: " + pending
                        + (last.isEmpty() ? "" : "\n" + last)
        );
        String raw = RelayConfig.prefs(this).getString(RelayConfig.KEY_LATEST_SCREEN, "");
        if (!raw.isEmpty()) {
            latest.setText("آخر شاشة حركة مقروءة (محفوظة على الهاتف فقط):\n" + raw);
        }
    }

    private static String normalizeEndpoint(String raw) throws Exception {
        String value = raw.trim();
        while (value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        if (!value.startsWith("https://")) {
            throw new IllegalArgumentException("رابط الخادم يجب أن يبدأ بـ https://");
        }
        if (!value.endsWith("/webhooks/jeeb-screen")) {
            value += "/webhooks/jeeb-screen";
        }
        URL parsed = new URL(value);
        if (parsed.getHost().isEmpty() || parsed.getUserInfo() != null || parsed.getQuery() != null) {
            throw new IllegalArgumentException("رابط الخادم غير صالح");
        }
        return value;
    }

    private void copySecret() {
        String value = secret.getText().toString();
        if (value.length() < 32) {
            toast("ولّد سرًا آمنًا أولًا");
            return;
        }
        ClipboardManager clipboard = (ClipboardManager) getSystemService(
                CLIPBOARD_SERVICE
        );
        if (clipboard == null) {
            toast("تعذر فتح الحافظة على هذا الهاتف");
            return;
        }
        clipboard.setPrimaryClip(ClipData.newPlainText("JEEB_RELAY_SECRET", value));
        toast("تم نسخ السر؛ الصقه في متغير الخادم ثم امسح الحافظة");
    }

    private void openAccessibilityAccess() {
        Intent direct = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
        if (direct.resolveActivity(getPackageManager()) != null) {
            startActivity(direct);
            return;
        }
        toast("افتح إمكانية الوصول ثم فعّل مضمون جيب الداخلي");
        startActivity(new Intent(Settings.ACTION_SETTINGS));
    }

    private void openJaibAndScan() {
        if (!save()) {
            return;
        }
        String services = Settings.Secure.getString(
                getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        );
        if (services == null || !services.contains(getPackageName())) {
            toast("فعّل صلاحية قراءة شاشة جيب أولًا");
            openAccessibilityAccess();
            return;
        }
        Intent launch = getPackageManager().getLaunchIntentForPackage(RelayConfig.JEEB_PACKAGE);
        if (launch == null) {
            toast("تعذر فتح تطبيق جيب الرسمي com.ahd.jaib");
            return;
        }
        RelayConfig.requestScan(this, true);
        RelayConfig.status(this, "بدأ فحص التحويلات الواردة في جيب");
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        startActivity(launch);
    }

    private String newDeviceId() {
        int value = new SecureRandom().nextInt();
        return "owner-phone-" + String.format("%08x", value);
    }

    private EditText field(LinearLayout parent, String label, String hint) {
        parent.addView(text(label, 14, true));
        EditText result = new EditText(this);
        result.setHint(hint);
        result.setTextDirection(View.TEXT_DIRECTION_LTR);
        result.setSingleLine(false);
        result.setMinLines(1);
        result.setPadding(dp(12), dp(10), dp(12), dp(10));
        parent.addView(result, match());
        return result;
    }

    private TextView text(String value, int size, boolean bold) {
        TextView result = new TextView(this);
        result.setText(value);
        result.setTextSize(size);
        result.setTextColor(Color.rgb(32, 33, 36));
        result.setPadding(0, dp(8), 0, dp(8));
        if (bold) {
            result.setTypeface(result.getTypeface(), android.graphics.Typeface.BOLD);
        }
        return result;
    }

    private LinearLayout row() {
        LinearLayout result = new LinearLayout(this);
        result.setOrientation(LinearLayout.HORIZONTAL);
        return result;
    }

    private Button button(String label) {
        Button result = new Button(this);
        result.setText(label);
        result.setAllCaps(false);
        return result;
    }

    private LinearLayout.LayoutParams match() {
        return new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
    }

    private LinearLayout.LayoutParams matchTall() {
        LinearLayout.LayoutParams params = match();
        params.topMargin = dp(12);
        params.bottomMargin = dp(8);
        return params;
    }

    private LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

}
