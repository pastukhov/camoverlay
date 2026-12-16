package com.local.camoverlay;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import org.json.JSONObject;
import java.net.NetworkInterface;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Collection;
import java.util.Enumeration;

/**
 * Setup screen: edit broker/stream config, grant the permissions the app needs,
 * see a readiness checklist and live diagnostics. The whole UI is built in code
 * with a small Material-style design system ({@link Theme}) that adapts to the
 * system light / dark theme and to TV vs touch.
 */
public class MainActivity extends Activity {

    private static final int PICK_BROKER_CA = 821;
    private static final int MAX_CA_BYTES = 32_768;

    private Prefs prefs;
    private Theme th;
    private boolean tv;

    private EditText edHost, edPort, edUser, edPass, edDevice, edUrl;
    private Switch swAutostart, swTls;
    private TextView caStatus;
    private String caPem;
    private static final int OVERVIEW = 0, CONNECTION = 1, CAMERA = 2, PERMISSIONS = 3, DIAGNOSTICS = 4;
    private final String[] titles = {"Обзор", "Брокер MQTT", "Камера", "Разрешения", "Диагностика"};
    private final Button[] links = new Button[titles.length];
    private final ScrollView[] pages = new ScrollView[titles.length];
    private final LinearLayout[] panels = new LinearLayout[titles.length];
    private ScrollView menu;
    private LinearLayout detail, certificates;
    private boolean wide;
    private int section = -1;
    private int nextFieldId = 200;
    private Button toggleBtn, save, systemCa, access;
    private TextView stService, stMqtt, stOverlay, stNotif, stBattery, diag, topic, summary;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable ticker = new Runnable() {
        public void run() { refresh(); ui.postDelayed(this, 1000); }
    };

    private int dp(int v) { return th.dp(v); }
    private int fs(int phone, int tvSz) { return tv ? tvSz : phone; }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
        prefs = new Prefs(this);
        caPem = b == null ? prefs.caPem() : b.getString("brokerCa", prefs.caPem());
        th = new Theme(this);
        tv = prefs.isTv();

        wide = getResources().getConfiguration().screenWidthDp >= 720;
        LinearLayout root = col();
        root.setBackgroundColor(th.bg);
        int inset = dp(tv ? 28 : 16);
        root.setPadding(inset, dp(tv ? 20 : 10), inset, dp(tv ? 20 : 10));

        LinearLayout body = new LinearLayout(this);
        root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        menu = new ScrollView(this);
        LinearLayout nav = col();
        menu.addView(nav);
        body.addView(menu, new LinearLayout.LayoutParams(wide ? dp(tv ? 264 : 228) : -1, -1));
        nav.setPadding(0, 0, wide ? dp(20) : 0, dp(8));
        nav.addView(appBar());
        stMqtt = rowLabel("");
        stMqtt.setTextSize(fs(14, 17));
        nav.addView(stMqtt);
        SuiteIcons icons = new SuiteIcons(this);
        String[] glyphs = {"view-dashboard-outline", "lan-connect", "cctv", "shield-check-outline", "pulse"};
        for (int i = 0; i < titles.length; i++) {
            final int index = i;
            Button item = tonalButton(titles[i], v -> openPage(index, true));
            item.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            item.setBackground(th.navigation());
            item.setTextColor(th.onBg);
            setIcon(item, icons, glyphs[i]);
            links[i] = item;
            addAction(nav, item);
        }
        if (tv) {
            Button qr = tonalButton("QR для пульта", v -> showPairingCode());
            setIcon(qr, icons, "qrcode-scan");
            qr.setContentDescription("Показать QR для пульта");
            addAction(nav, qr);
        }

        detail = col();
        body.addView(detail, new LinearLayout.LayoutParams(0, -1, 1));
        if (!wide) {
            Button back = tonalButton("‹  Все настройки", v -> openPage(-1, true));
            back.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            detail.addView(back);
        }
        for (int i = 0; i < titles.length; i++) {
            ScrollView scroll = new ScrollView(this);
            scroll.setVisibility(View.GONE);
            detail.addView(scroll, new LinearLayout.LayoutParams(-1, -1));
            pages[i] = scroll;
            LinearLayout content = col();
            scroll.addView(content);
            panels[i] = content;
        }
        buildOverview();
        buildConnection(b);
        LinearLayout camera = card(panels[CAMERA], "Камера");
        camera.addView(hint("Этот адрес нужен только для команд pip и full. Для уведомлений поле можно оставить пустым."));
        edUrl = field(camera, "URL видеопотока", prefs.url(),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        buildPermissions();
        LinearLayout diagnostics = card(panels[DIAGNOSTICS], "Диагностика");
        diag = hint("");
        diag.setTypeface(Typeface.MONOSPACE);
        diag.setTextIsSelectable(true);
        diag.setLineSpacing(dp(4), 1f);
        diagnostics.addView(diag);

        save = filledButton("Сохранить и перезапустить", v -> saveConfig());
        root.addView(save);
        android.text.TextWatcher watcher = new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(android.text.Editable s) { updateDraft(); }
        };
        for (EditText field : new EditText[]{edHost, edPort, edUser, edPass, edDevice, edUrl}) {
            field.addTextChangedListener(watcher);
        }
        swAutostart.setOnCheckedChangeListener((v, checked) -> updateDraft());
        swTls.setOnCheckedChangeListener((v, checked) -> updateDraft());
        updateDraft();
        int initial = b == null ? -1 : b.getInt("section", -1);
        if (wide && initial < 0) initial = prefs.host().isEmpty() ? CONNECTION : OVERVIEW;
        openPage(initial, false);
        setContentView(root);
        if (tv && (wide || section < 0)) links[Math.max(0, section)].requestFocus();
        if (prefs.autostart() && !ControlService.RUNNING) startControl();
    }

    private void setIcon(Button button, SuiteIcons icons, String name) {
        int side = dp(24);
        View icon = icons.view(name, side, th.primary);
        if (icon == null) return;
        Bitmap image = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
        icon.layout(0, 0, side, side);
        icon.draw(new android.graphics.Canvas(image));
        button.setCompoundDrawablesRelativeWithIntrinsicBounds(
                new android.graphics.drawable.BitmapDrawable(getResources(), image), null, null, null);
        button.setCompoundDrawablePadding(dp(12));
    }

    private void buildOverview() {
        LinearLayout service = card(panels[OVERVIEW], "Сервис CamOverlay");
        stService = rowLabel("");
        service.addView(stService);
        toggleBtn = tonalButton(toggleLabel(), v -> toggleService());
        addAction(service, toggleBtn);
        swAutostart = new Switch(this);
        swAutostart.setId(100);
        swAutostart.setChecked(prefs.autostart());
        service.addView(switchRow("Запускать при включении", swAutostart));
        LinearLayout status = card(panels[OVERVIEW], "Подключение");
        summary = rowLabel("");
        status.addView(summary);
        if (tv) addAction(status, tonalButton("Настроить с телефона", v -> startSetup()));
        addAction(status, tonalButton("Настроить MQTT", v -> openPage(CONNECTION, true)));
        access = tonalButton("", v -> openPage(PERMISSIONS, true));
        addAction(status, access);
    }

    private void buildConnection(Bundle state) {
        LinearLayout broker = card(panels[CONNECTION], "Подключение MQTT");
        if (tv && prefs.host().isEmpty()) {
            addAction(broker, tonalButton("Настроить с телефона по QR", v -> startSetup()));
        }
        edHost = field(broker, "Адрес брокера", prefs.host(), InputType.TYPE_CLASS_TEXT);
        edHost.setHint("192.168.1.10");
        edPort = field(broker, "Порт", String.valueOf(prefs.port()), InputType.TYPE_CLASS_NUMBER);
        edDevice = field(broker, "ID устройства", prefs.device(), InputType.TYPE_CLASS_TEXT);
        topic = hint("");
        broker.addView(topic);
        LinearLayout login = card(panels[CONNECTION], "Учётная запись");
        edUser = field(login, "Пользователь", prefs.user(), InputType.TYPE_CLASS_TEXT);
        edPass = field(login, "Пароль", prefs.pass(),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        LinearLayout security = card(panels[CONNECTION], "Безопасность");
        swTls = new Switch(this);
        swTls.setChecked(state == null ? prefs.tls() : state.getBoolean("brokerTls", prefs.tls()));
        security.addView(switchRow("Шифрование TLS", swTls));
        certificates = col();
        security.addView(certificates);
        caStatus = hint("");
        certificates.addView(caStatus);
        addAction(certificates, tonalButton("Выбрать файл PEM", v -> chooseBrokerCa()));
        systemCa = tonalButton("Вернуть системные сертификаты", v -> {
            caPem = "";
            updateDraft();
        });
        addAction(certificates, systemCa);
    }

    private void buildPermissions() {
        LinearLayout area = panels[PERMISSIONS];
        stOverlay = permission(area, "Поверх других приложений", "Открыть разрешение", v -> grantOverlay());
        if (Build.VERSION.SDK_INT >= 33)
            stNotif = permission(area, "Уведомления", "Разрешить уведомления", v -> grantNotif());
        if (Build.VERSION.SDK_INT >= 23)
            stBattery = permission(area, "Работа в фоне", "Настроить энергосбережение", v -> grantBattery());
        LinearLayout auto = card(area, "Автозапуск");
        auto.addView(hint("На Xiaomi и Samsung может потребоваться дополнительное разрешение на автозапуск."));
        addAction(auto, tonalButton("Открыть настройки приложения", v -> openAppDetails()));
    }

    private TextView permission(LinearLayout parent, String title, String action, View.OnClickListener listener) {
        LinearLayout block = card(parent, title);
        TextView status = rowLabel("");
        block.addView(status);
        if (Build.VERSION.SDK_INT >= 23) addAction(block, tonalButton(action, listener));
        return status;
    }

    private void addAction(LinearLayout parent, Button button) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(8);
        parent.addView(button, lp);
    }

    private void openPage(int index, boolean focus) {
        if (getCurrentFocus() instanceof EditText) {
            android.view.inputmethod.InputMethodManager ime = (android.view.inputmethod.InputMethodManager)
                    getSystemService(INPUT_METHOD_SERVICE);
            ime.hideSoftInputFromWindow(getCurrentFocus().getWindowToken(), 0);
        }
        int previous = section;
        section = index;
        menu.setVisibility(wide || index < 0 ? View.VISIBLE : View.GONE);
        detail.setVisibility(index < 0 ? View.GONE : View.VISIBLE);
        for (int i = 0; i < pages.length; i++) {
            pages[i].setVisibility(i == index ? View.VISIBLE : View.GONE);
            links[i].setSelected(i == index);
            links[i].setTextColor(i == index ? th.onPrimaryContainer : th.onBg);
        }
        if (index == DIAGNOSTICS || index == OVERVIEW) refresh();
        if (focus && index < 0) links[Math.max(0, previous)].requestFocus();
        else if (focus && index >= 0) panels[index].requestFocus(View.FOCUS_DOWN);
    }

    @Override public void onBackPressed() {
        if (!wide && section >= 0) {
            openPage(-1, true);
        } else if (wide && !detail.isInTouchMode() && detail.hasFocus()) {
            links[section].requestFocus();
        } else if (save.isShown()) {
            new AlertDialog.Builder(this).setTitle("Сохранить изменения?")
                    .setPositiveButton("Сохранить и выйти", (d, which) -> { if (saveConfig()) finish(); })
                    .setNegativeButton("Выйти без сохранения", (d, which) -> finish())
                    .setNeutralButton("Отмена", null).show();
        } else super.onBackPressed();
    }

    private void updateDraft() {
        certificates.setVisibility(swTls.isChecked() ? View.VISIBLE : View.GONE);
        systemCa.setVisibility(caPem.isEmpty() ? View.GONE : View.VISIBLE);
        updateCaStatus();
        String id = edDevice.getText().toString().trim();
        topic.setText("Топик команд: camoverlay/" + (id.isEmpty() ? (tv ? "tv" : "phone") : id) + "/cmd");
        boolean changed = pairingChanged() || !prefs.user().equals(edUser.getText().toString().trim())
                || !prefs.pass().equals(edPass.getText().toString())
                || !prefs.url().equals(edUrl.getText().toString().trim())
                || swAutostart.isChecked() != prefs.autostart()
                || !caPem.equals(prefs.caPem());
        save.setVisibility(changed ? View.VISIBLE : View.GONE);
    }

    private void startControl() {
        Intent svc = new Intent(this, ControlService.class);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc);
        else startService(svc);
    }

    @Override protected void onResume() { super.onResume(); ui.post(ticker); }
    @Override protected void onPause() { super.onPause(); ui.removeCallbacks(ticker); }

    // ---------- actions ----------

    private void toggleService() {
        if (ControlService.RUNNING) {
            stopService(new Intent(this, ControlService.class));
        } else {
            startControl();
        }
        ui.postDelayed(new Runnable() { public void run() { refresh(); } }, 600);
    }

    private void grantOverlay() {
        if (Build.VERSION.SDK_INT >= 23) {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName())));
            } catch (ActivityNotFoundException unavailable) {
                openAppDetails();
            }
        }
    }

    private void grantNotif() {
        if (Build.VERSION.SDK_INT < 33) return;
        if (getApplicationInfo().targetSdkVersion >= 33 && !notifOk()) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
            return;
        }
        try {
            startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
        } catch (ActivityNotFoundException unavailable) {
            openAppDetails();
        }
    }

    private void grantBattery() {
        if (Build.VERSION.SDK_INT >= 23) {
            try {
                startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:" + getPackageName())));
            } catch (Throwable t) {
                try {
                    startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                } catch (ActivityNotFoundException unavailable) {
                    openAppDetails();
                }
            }
        }
    }

    private void openAppDetails() {
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName())));
        } catch (ActivityNotFoundException unavailable) {
            Toast.makeText(this, "Откройте настройки приложения вручную", Toast.LENGTH_LONG).show();
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt("section", section);
        state.putString("brokerCa", caPem);
        state.putBoolean("brokerTls", swTls.isChecked());
    }

    private void chooseBrokerCa() {
        if (Build.VERSION.SDK_INT >= 19 && startCaPicker(Intent.ACTION_OPEN_DOCUMENT)) return;
        if (!startCaPicker(Intent.ACTION_GET_CONTENT)) {
            Toast.makeText(this, "На устройстве нет программы выбора файлов", Toast.LENGTH_LONG).show();
        }
    }

    private boolean startCaPicker(String action) {
        Intent picker = new Intent(action).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(picker, PICK_BROKER_CA);
            return true;
        } catch (ActivityNotFoundException unavailable) {
            return false;
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent result) {
        super.onActivityResult(requestCode, resultCode, result);
        if (requestCode != PICK_BROKER_CA || resultCode != RESULT_OK || result == null
                || result.getData() == null) return;
        Uri document = result.getData();
        new Thread(() -> {
            try {
                String certificate = readBrokerCa(document);
                ui.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    caPem = certificate;
                    swTls.setChecked(true);
                    updateDraft();
                });
            } catch (IOException | CertificateException | SecurityException invalid) {
                ui.post(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        Toast.makeText(this, "Выберите файл PEM с сертификатом центра сертификации MQTT",
                                Toast.LENGTH_LONG).show();
                    }
                });
            }
        }, "mqtt-ca-import").start();
    }

    private String readBrokerCa(Uri document) throws IOException, CertificateException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (InputStream stream = getContentResolver().openInputStream(document)) {
            if (stream == null) throw new IOException("certificate file unavailable");
            byte[] buffer = new byte[4096];
            int count;
            while ((count = stream.read(buffer)) != -1) {
                if (bytes.size() > MAX_CA_BYTES - count) throw new IOException("certificate file too large");
                bytes.write(buffer, 0, count);
            }
        }
        return validateCa(bytes.toByteArray());
    }

    private String validateCa(byte[] content) throws IOException, CertificateException {
        String pem = new String(content, "US-ASCII").trim();
        if (!pem.startsWith("-----BEGIN CERTIFICATE-----")
                || !pem.endsWith("-----END CERTIFICATE-----") || pem.contains("PRIVATE KEY")) {
            throw new CertificateException("expected a CA certificate file in PEM format");
        }
        Collection<? extends Certificate> certificates = CertificateFactory.getInstance("X.509")
                .generateCertificates(new ByteArrayInputStream(content));
        if (certificates.isEmpty() || certificates.size() > 8) throw new CertificateException("CA certificate count");
        for (Certificate certificate : certificates) {
            if (!(certificate instanceof X509Certificate)
                    || ((X509Certificate) certificate).getBasicConstraints() < 0) {
                throw new CertificateException("expected a CA certificate");
            }
            ((X509Certificate) certificate).checkValidity();
        }
        return pem;
    }

    private void updateCaStatus() {
        caStatus.setText(caPem.isEmpty() ? "Сертификаты MQTT берутся из системы"
                : "Выбран отдельный сертификат центра сертификации MQTT");
    }

    private boolean pairingChanged() {
        return !prefs.host().equals(edHost.getText().toString().trim())
                || !String.valueOf(prefs.port()).equals(edPort.getText().toString().trim())
                || !prefs.device().equals(edDevice.getText().toString().trim()) || prefs.tls() != swTls.isChecked();
    }

    private void pairingProblem(String message, EditText field) {
        new AlertDialog.Builder(this).setTitle("QR для пульта")
                .setMessage(message)
                .setPositiveButton("Настроить MQTT", (dialog, which) -> {
                    openPage(CONNECTION, false);
                    field.requestFocus();
                    field.setSelection(field.length());
                })
                .setNegativeButton("Закрыть", null).show();
    }

    private AlertDialog setupDialog;
    private ServerSocket setupServer;
    private final Runnable expireSetup = () -> {
        if (setupDialog != null) {
            setupDialog.dismiss();
            setupError("Время вышло. Откройте новый QR на телевизоре.");
        }
    };

    @Override protected void onStop() {
        if (setupDialog != null) {
            AlertDialog current = setupDialog;
            stopSetup(current);
            current.dismiss();
        }
        super.onStop();
    }

    private void setupError(String message) {
        new AlertDialog.Builder(this).setTitle("Настройка с телефона").setMessage(message)
                .setPositiveButton("Повторить", (d, w) -> startSetup())
                .setNegativeButton("Закрыть", null).show();
    }

    private void startSetup() {
        if (Build.VERSION.SDK_INT < 21) {
            pairingProblem("Для настройки с телефона нужен Android 5 или новее.", edHost);
            return;
        }
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Настройка с телефона")
                .setMessage("Поиск локальной сети…").setNegativeButton("Отмена", null).show();
        setupDialog = dialog;
        dialog.setOnDismissListener(d -> stopSetup(dialog));
        new Thread(() -> {
            try (ServerSocket server = new ServerSocket()) {
                InetAddress ip = localAddress(true);
                if (ip == null) throw new IOException();
                server.bind(new InetSocketAddress(ip, 0), 2);
                server.setSoTimeout(300000);
                SetupLink link = SetupLink.create((InetSocketAddress) server.getLocalSocketAddress());
                ui.post(() -> {
                    if (setupDialog != dialog || !dialog.isShowing()) {
                        closeServer(server);
                        return;
                    }
                    stopSetup(dialog);
                    dialog.dismiss();
                    try {
                        AlertDialog qr = new AlertDialog.Builder(this)
                                .setTitle("CamOverlay Remote · 5 мин · " + link.verificationCode())
                                .setView(qrImage(link.qr())).setNegativeButton("Закрыть", null).create();
                        qr.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE
                                | android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                        setupServer = server;
                        setupDialog = qr;
                        qr.setOnDismissListener(d -> stopSetup(qr));
                        qr.show();
                        ui.postDelayed(expireSetup, 300000);
                    } catch (WriterException error) {
                        closeServer(server);
                        setupError("Не удалось создать QR.");
                    }
                });
                while (!server.isClosed()) {
                    try (Socket client = server.accept()) {
                        String data;
                        try {
                            data = link.receive(client);
                        } catch (Exception invalid) {
                            continue;
                        }
                        ui.post(() -> {
                            if (setupServer != server || !setupDialog.isShowing()) return;
                            AlertDialog qr = setupDialog;
                            stopSetup(qr);
                            qr.dismiss();
                            confirmSetup(data);
                        });
                        return;
                    }
                }
            } catch (IOException | SecurityException error) {
                ui.post(() -> {
                    if (setupDialog == dialog && dialog.isShowing()) {
                        dialog.dismiss();
                        setupError("Подключите ТВ и телефон к одной локальной сети с IPv4.");
                    }
                });
            }
        }, "tv-setup").start();
    }

    private void stopSetup(AlertDialog dialog) {
        if (dialog != setupDialog) return;
        ui.removeCallbacks(expireSetup);
        setupDialog = null;
        if (setupServer != null) closeServer(setupServer);
        setupServer = null;
    }

    private static void closeServer(ServerSocket server) {
        try { server.close(); } catch (IOException ignored) {}
    }

    private void confirmSetup(String data) {
        try {
            JSONObject config = new JSONObject(data);
            String host = config.getString("host"), device = config.getString("device");
            String user = config.getString("user"), pass = config.getString("password");
            String url = config.getString("url"), ca = config.getString("ca");
            int port = config.getInt("port");
            boolean tls = config.getBoolean("tls"), auto = config.getBoolean("auto");
            if (TvPairing.uri(host, port, tls, device) == null || user.length() > 256
                    || pass.length() > 1024 || url.length() > 2048 || ca.length() > MAX_CA_BYTES
                    || (!ca.isEmpty() && !tls)) throw new IllegalArgumentException();
            if (!ca.isEmpty()) validateCa(ca.getBytes("US-ASCII"));
            AlertDialog confirm = new AlertDialog.Builder(this).setTitle("Применить настройки телефона?")
                    .setMessage("Брокер: " + host + ":" + port + (tls ? " · TLS" : " · без TLS")
                            + "\nID телевизора: " + device + "\nАвтозапуск: " + (auto ? "да" : "нет")
                            + "\nНастройки подключения и камеры будут заменены. Сервис перезапустится.")
                    .setNegativeButton("Отмена", null)
                    .setPositiveButton("Применить", (d, w) -> {
                        edHost.setText(host);
                        edPort.setText(String.valueOf(port));
                        edDevice.setText(device);
                        edUser.setText(user);
                        edPass.setText(pass);
                        edUrl.setText(url);
                        swAutostart.setChecked(auto);
                        swTls.setChecked(tls);
                        caPem = ca;
                        saveConfig();
                    }).show();
            confirm.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus();
        } catch (Exception invalid) {
            setupError("Проверьте адрес, ID и сертификат брокера на телефоне.");
        }
    }


    private void showPairingCode() {
        if (prefs.host().isEmpty() && Build.VERSION.SDK_INT >= 21) {
            startSetup();
            return;
        }
        String host = edHost.getText().toString().trim();
        String device = edDevice.getText().toString().trim();
        int port;
        try {
            port = Integer.parseInt(edPort.getText().toString().trim());
        } catch (NumberFormatException invalid) {
            port = 0;
        }
        if (port < 1 || port > 65535) {
            pairingProblem("Укажите порт MQTT от 1 до 65535.", edPort);
            return;
        }
        if (!OverlayStyle.validId(device)) {
            pairingProblem("Для ID устройства используйте от 1 до 64 латинских букв, цифр, дефисов "
                    + "или подчёркиваний. Например, tv_room. ID определяет топик MQTT.", edDevice);
            return;
        }
        String pairing = TvPairing.uri(host, port, swTls.isChecked(), device);
        if (pairing == null) {
            pairingProblem("Укажите IP или имя брокера MQTT без протокола и порта. "
                    + "Например, 192.168.1.10. Порт укажите в отдельном поле.", edHost);
            return;
        }
        if (pairingChanged()) {
            new AlertDialog.Builder(this).setTitle("Сохранить настройки перед показом QR?")
                    .setMessage("Все изменения будут сохранены, а сервис CamOverlay перезапустится.")
                    .setPositiveButton("Сохранить и показать", (dialog, which) -> {
                        if (saveConfig()) showPairingCode();
                    })
                    .setNegativeButton("Отмена", null).show();
            return;
        }
        try {
            new AlertDialog.Builder(this).setTitle("Подключить пульт CamOverlay")
                    .setView(qrImage(pairing)).setPositiveButton("Закрыть", null).show();
        } catch (WriterException unavailable) {
            pairingProblem("Не удалось создать QR. Проверьте адрес брокера или добавьте ТВ "
                    + "в CamOverlay Remote вручную по ID устройства.", edHost);
        }
    }

    private ImageView qrImage(String pairing) throws WriterException {
        int side = Math.min(540, Math.min(getResources().getDisplayMetrics().widthPixels,
                getResources().getDisplayMetrics().heightPixels) / 2);
        BitMatrix matrix = TvPairing.matrix(pairing, side);
        int width = matrix.getWidth();
        int height = matrix.getHeight();
        int[] pixels = new int[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) pixels[y * width + x] = matrix.get(x, y) ? Color.BLACK : Color.WHITE;
        }
        ImageView image = new ImageView(this);
        image.setAdjustViewBounds(true);
        image.setBackgroundColor(Color.WHITE);
        image.setImageBitmap(Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888));
        image.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        image.setContentDescription("QR для подключения пульта CamOverlay");
        return image;
    }

    private boolean saveConfig() {
        int port;
        try {
            port = Integer.parseInt(edPort.getText().toString().trim());
            if (port < 1 || port > 65535) throw new NumberFormatException();
        } catch (NumberFormatException invalid) {
            openPage(CONNECTION, false);
            edPort.requestFocus();
            edPort.setError("Укажите порт от 1 до 65535");
            return false;
        }
        String dev = edDevice.getText().toString().trim();
        if (dev.isEmpty()) dev = tv ? "tv" : "phone";
        prefs.save(
                edHost.getText().toString().trim(), port,
                edUser.getText().toString().trim(), edPass.getText().toString(),
                dev, edUrl.getText().toString().trim(), swAutostart.isChecked(), swTls.isChecked(), caPem);
        edDevice.setText(dev);
        edPort.setText(String.valueOf(port));
        updateDraft();
        openPage(OVERVIEW, true);
        // restart service to pick up new config
        Intent svc = new Intent(this, ControlService.class);
        stopService(svc);
        ui.postDelayed(new Runnable() {
            public void run() {
                Intent s = new Intent(MainActivity.this, ControlService.class);
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(s);
                else startService(s);
            }
        }, 500);
        Toast.makeText(this, "Сохранено", Toast.LENGTH_SHORT).show();
        return true;
    }

    // ---------- status ----------

    private boolean overlayOk() {
        return Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(this);
    }

    private boolean notifOk() {
        if (Build.VERSION.SDK_INT < 33) return true;
        return checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    private boolean batteryOk() {
        if (Build.VERSION.SDK_INT < 23) return true;
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
    }

    private String toggleLabel() {
        return ControlService.RUNNING ? "Остановить" : "Запустить";
    }

    private void refresh() {
        boolean connected = ControlService.MQTT_CONNECTED;
        boolean overlay = overlayOk();
        setStatus(stService, ControlService.RUNNING ? "Сервис работает" : "Сервис остановлен", ControlService.RUNNING);
        setStatus(stMqtt, connected ? "MQTT подключён" :
                prefs.host().isEmpty() ? "MQTT не настроен" : "MQTT без связи", connected);
        setStatus(stOverlay, overlay ? "Показ разрешён" : "Нет разрешения на показ", overlay);
        if (stNotif != null) {
            boolean allowed = notifOk();
            setStatus(stNotif, allowed ? "Разрешены" : "Нет разрешения", allowed);
        }
        if (stBattery != null) {
            boolean unrestricted = batteryOk();
            setStatus(stBattery, unrestricted ? "Без ограничений" : "Включена экономия энергии", unrestricted);
        }
        toggleBtn.setText(toggleLabel());
        summary.setText(prefs.host().isEmpty() ? "Укажите адрес брокера для получения команд."
                : prefs.host() + ":" + prefs.port() + (prefs.tls() ? "  ·  TLS" : "")
                + "\nID устройства: " + prefs.device() + "\n" + stMqtt.getText());
        access.setText(overlay ? "Проверить разрешения" : "Разрешить показ поверх окон");
        if (section != DIAGNOSTICS) return;

        long ago = ControlService.LAST_CMD_TIME == 0 ? -1
                : (System.currentTimeMillis() - ControlService.LAST_CMD_TIME) / 1000;
        StringBuilder sb = new StringBuilder();
        sb.append("IP устройства: ").append(localIp()).append('\n');
        sb.append("Брокер: ").append(ControlService.BROKER).append('\n');
        sb.append("Топик команд: ").append(prefs.cmdTopic()).append('\n');
        sb.append("Топик доступности: ").append(prefs.availTopic()).append('\n');
        sb.append("Карточка: ").append(ControlService.LAST_NOTICE).append('\n');
        sb.append("MQTT: ").append(ControlService.MQTT_CONNECTED ? "подключён" : "нет").append('\n');
        sb.append("Посл. команда: ").append(ControlService.LAST_CMD);
        if (ago >= 0) sb.append("  (").append(ago).append(" c назад)");
        sb.append('\n');
        sb.append("Посл. ошибка: ").append(ControlService.LAST_ERROR);
        diag.setText(sb.toString());
    }

    private void setStatus(TextView tvw, String label, boolean ok) {
        String text = (ok ? "●  " : "○  ") + label;
        if (text.contentEquals(tvw.getText())) return;
        int color = ok ? th.success : th.error;
        tvw.setText(text);
        tvw.setBackground(th.chip(color));
        tvw.setTextColor(color);
        int padH = dp(12), padV = dp(7);
        tvw.setPadding(padH, padV, padH, padV);
    }

    // ---------- view helpers ----------

    private LinearLayout col() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return l;
    }

    /** Title row with a rounded logo badge. */
    private View appBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(2), 0, 0, dp(16));

        int badge = dp(tv ? 44 : 40);
        TextView logo = new TextView(this);
        logo.setText("◉"); // fisheye glyph as a camera-lens mark
        logo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        logo.setGravity(Gravity.CENTER);
        logo.setTextColor(th.onPrimary);
        logo.setTextSize(fs(22, 26));
        GradientDrawable lg = new GradientDrawable();
        lg.setColor(th.primary);
        lg.setCornerRadius(dp(14));
        logo.setBackground(lg);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(badge, badge);
        llp.rightMargin = dp(14);
        bar.addView(logo, llp);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(this);
        t.setText("CamOverlay");
        t.setTextColor(th.onBg);
        t.setTextSize(fs(22, 24));
        t.setTypeface(Typeface.DEFAULT_BOLD);
        TextView s = new TextView(this);
        s.setText("Настройки");
        s.setTextColor(th.onSurfaceVariant);
        s.setTextSize(fs(14, 18));
        texts.addView(t);
        texts.addView(s);
        bar.addView(texts);
        return bar;
    }

    /** Create a titled Material card, add it to the parent and return its body. */
    private LinearLayout card(LinearLayout parent, String titleText) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(th.card());
        if (Build.VERSION.SDK_INT >= 21) card.setElevation(dp(2));
        int p = dp(18);
        card.setPadding(p, dp(16), p, dp(16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = parent.getChildCount() == 0 && wide ? 0 : dp(12);
        card.setLayoutParams(lp);

        TextView h = new TextView(this);
        h.setText(titleText);
        h.setTextColor(th.primary);
        h.setTextSize(fs(15, 19));
        h.setTypeface(Typeface.DEFAULT_BOLD);
        h.setPadding(0, 0, 0, dp(6));
        card.addView(h);

        parent.addView(card);
        return card;
    }

    private TextView rowLabel(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(fs(16, 18));
        t.setTextColor(th.onBg);
        return t;
    }

    private TextView hint(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(th.onSurfaceVariant);
        t.setTextSize(fs(12, 15));
        t.setPadding(0, dp(8), 0, 0);
        return t;
    }

    private Button styledButton(String text, View.OnClickListener cl, boolean filled) {
        Button btn = new Button(this);
        btn.setText(text);
        btn.setTextSize(fs(14, 18));
        btn.setAllCaps(false);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setOnClickListener(cl);
        btn.setFocusable(true);
        btn.setFocusableInTouchMode(false);
        btn.setMinHeight(dp(48));
        btn.setMinimumHeight(dp(48));
        if (Build.VERSION.SDK_INT >= 21) btn.setStateListAnimator(null);
        if (filled) {
            btn.setBackground(th.filledButton());
            btn.setTextColor(th.onPrimary);
            btn.setPadding(dp(20), dp(13), dp(20), dp(13));
        } else {
            btn.setBackground(th.tonalButton());
            btn.setTextColor(th.onPrimaryContainer);
            btn.setPadding(dp(18), dp(9), dp(18), dp(9));
        }
        return btn;
    }

    private Button tonalButton(String text, View.OnClickListener cl) {
        return styledButton(text, cl, false);
    }

    private Button filledButton(String text, View.OnClickListener cl) {
        Button btn = styledButton(text, cl, true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(14);
        btn.setLayoutParams(lp);
        btn.setGravity(Gravity.CENTER);
        return btn;
    }

    private View switchRow(String title, Switch control) {
        control.setText(title);
        control.setTextColor(th.onBg);
        control.setTextSize(fs(16, 18));
        control.setSwitchPadding(dp(12));
        control.setMinimumHeight(dp(56));
        control.setPadding(dp(8), dp(8), dp(8), dp(8));
        control.setBackground(th.navigation());

        if (Build.VERSION.SDK_INT >= 21) {
            android.content.res.ColorStateList thumb = new android.content.res.ColorStateList(
                    new int[][]{ new int[]{ android.R.attr.state_checked }, new int[]{} },
                    new int[]{ th.primary, th.dark ? 0xFF8B96A5 : 0xFFFFFFFF });
            android.content.res.ColorStateList track = new android.content.res.ColorStateList(
                    new int[][]{ new int[]{ android.R.attr.state_checked }, new int[]{} },
                    new int[]{ Theme.blend(th.primary, th.surface, 0.4f), th.outline });
            control.setThumbTintList(thumb);
            control.setTrackTintList(track);
        }
        return control;
    }

    private EditText field(LinearLayout parent, String label, String value, int inputType) {
        TextView l = new TextView(this);
        l.setText(label);
        l.setTextColor(th.onSurfaceVariant);
        l.setTextSize(fs(13, 16));
        l.setPadding(dp(2), dp(12), 0, dp(4));
        parent.addView(l);

        EditText e = new EditText(this);
        e.setId(nextFieldId++);
        l.setLabelFor(e.getId());
        e.setMinimumHeight(dp(48));
        e.setText(value);
        e.setInputType(inputType);
        e.setTextColor(th.onBg);
        e.setHintTextColor(th.onSurfaceVariant);
        e.setTextSize(fs(15, 19));
        e.setSingleLine(true);
        e.setBackground(th.field());
        e.setPadding(dp(14), dp(12), dp(14), dp(12));
        parent.addView(e);
        return e;
    }

    private String localIp() {
        InetAddress address = localAddress(false);
        return address == null ? "?" : address.getHostAddress();
    }

    private InetAddress localAddress(boolean privateOnly) {
        try {
            for (Enumeration<NetworkInterface> en = NetworkInterface.getNetworkInterfaces();
                 en.hasMoreElements(); ) {
                NetworkInterface ni = en.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (Enumeration<InetAddress> a = ni.getInetAddresses(); a.hasMoreElements(); ) {
                    InetAddress addr = a.nextElement();
                    if (!addr.isLoopbackAddress() && addr.getAddress().length == 4
                            && (!privateOnly || addr.isSiteLocalAddress())) {
                        return addr;
                    }
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }
}
