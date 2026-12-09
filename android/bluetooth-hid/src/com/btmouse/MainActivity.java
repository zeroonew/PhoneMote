package com.btmouse;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.provider.Settings;
import android.view.DisplayCutout;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONObject;

/** 独立蓝牙版：本地 WebView 控制台 + Android 标准 HID/传感器桥。 */
public final class MainActivity extends Activity {
    private static final int PERMISSION_REQUEST = 70;
    private WebView web;
    private volatile MouseService mouseService;
    private boolean serviceBound;
    private boolean serviceBinding;
    private SensorBridge sensors;
    private boolean pageReady;
    private boolean sensorsWanted;
    private boolean pendingPair;
    private boolean pendingConnect;
    private int lastStateCode = HidController.STATE_INIT;
    private String lastStateText = "正在启动";

    private final MouseService.StateListener hidStateListener = (code, message) -> runOnUiThread(() -> {
        lastStateCode = code;
        lastStateText = message;
        pushBluetoothState();
    });

    private final ServiceConnection serviceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            mouseService = ((MouseService.LocalBinder) service).getService();
            serviceBinding = false;
            serviceBound = true;
            mouseService.addListener(hidStateListener);
            runPendingServiceAction();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            serviceBound = false;
            serviceBinding = false;
            mouseService = null;
        }
    };

    private HidController controller() {
        MouseService service = mouseService;
        return service == null ? null : service.getHid();
    }

    private void ensureMouseService() {
        if (!hasBluetoothPermissions()) return;
        Intent intent = new Intent(this, MouseService.class);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent);
            else startService(intent);
            if (!serviceBound && !serviceBinding) {
                serviceBinding = bindService(intent, serviceConnection, BIND_AUTO_CREATE);
            }
        } catch (Exception e) {
            serviceBinding = false;
            lastStateCode = HidController.STATE_ERROR;
            lastStateText = "无法启动后台蓝牙服务，请检查系统后台运行限制";
            pushBluetoothState();
        }
    }

    private void runPendingServiceAction() {
        HidController controller = controller();
        if (!serviceBound || controller == null) return;
        if (pendingPair) {
            pendingPair = false;
            pendingConnect = false;
            controller.makeDiscoverable(this);
        } else if (pendingConnect) {
            pendingConnect = false;
            controller.connectLast();
        }
    }

    @SuppressLint({"SetJavaScriptEnabled", "JavascriptInterface"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(Color.rgb(22, 33, 62));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WindowManager.LayoutParams attrs = getWindow().getAttributes();
            attrs.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER;
            getWindow().setAttributes(attrs);
        }

        sensors = new SensorBridge(this, new SensorBridge.Listener() {
            @Override
            public void onVector(float vx, float vy, float vz) {
                runOnUiThread(() -> {
                    if (pageReady) web.evaluateJavascript(
                            "window.onSensorVector&&window.onSensorVector(" + vx + "," + vy + "," + vz + ")", null);
                });
            }

            @Override
            public void onError(String message) {
                sensorsWanted = false;
                runOnUiThread(() -> {
                    if (pageReady) web.evaluateJavascript(
                            "window.onSensorError&&window.onSensorError(" + JSONObject.quote(message) + ")", null);
                });
            }
        });

        web = new WebView(this);
        web.setBackgroundColor(Color.rgb(15, 23, 41));
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowFileAccessFromFileURLs(false);
        settings.setAllowUniversalAccessFromFileURLs(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                pageReady = true;
                pushBluetoothState();
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return url == null || !url.startsWith("file:///android_asset/");
            }
        });
        web.addJavascriptInterface(new BluetoothJsBridge(), "BT");
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.rgb(15, 23, 41));
        root.addView(web, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        // Android 15 默认 edge-to-edge；必须显式排除状态栏、灵动岛/挖孔和手势导航区。
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            int left, top, right, bottom;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                // 仅避让系统栏；IME 不参与 WebView 尺寸或边距计算。
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars());
                left = bars.left; top = bars.top; right = bars.right; bottom = bars.bottom;
            } else {
                left = insets.getSystemWindowInsetLeft();
                top = insets.getSystemWindowInsetTop();
                right = insets.getSystemWindowInsetRight();
                bottom = insets.getSystemWindowInsetBottom();
            }
            DisplayCutout cutout = insets.getDisplayCutout();
            if (cutout != null) {
                left = Math.max(left, cutout.getSafeInsetLeft());
                top = Math.max(top, cutout.getSafeInsetTop());
                right = Math.max(right, cutout.getSafeInsetRight());
                bottom = Math.max(bottom, cutout.getSafeInsetBottom());
            }
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) web.getLayoutParams();
            if (lp.leftMargin != left || lp.topMargin != top
                    || lp.rightMargin != right || lp.bottomMargin != bottom) {
                lp.setMargins(left, top, right, bottom);
                web.setLayoutParams(lp);
            }
            return insets;
        });
        setContentView(root);
        root.requestApplyInsets();
        web.loadUrl("file:///android_asset/index.html");

        if (hasBluetoothPermissions()) ensureMouseService();
        else requestBluetoothPermissions();
    }

    private boolean hasBluetoothPermissions() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true;
        return checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestBluetoothPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                requestPermissions(new String[] {Manifest.permission.BLUETOOTH_CONNECT,
                        Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.POST_NOTIFICATIONS}, PERMISSION_REQUEST);
            } else {
                requestPermissions(new String[] {Manifest.permission.BLUETOOTH_CONNECT,
                        Manifest.permission.BLUETOOTH_ADVERTISE}, PERMISSION_REQUEST);
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != PERMISSION_REQUEST) return;
        if (hasBluetoothPermissions()) {
            ensureMouseService();
        } else {
            pendingPair = false;
            pendingConnect = false;
            lastStateCode = HidController.STATE_ERROR;
            lastStateText = "需要“附近设备”权限才能模拟蓝牙鼠标";
            pushBluetoothState();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        HidController controller = controller();
        if (requestCode == 71 && controller != null) controller.onDiscoverableResult(resultCode);
    }

    private void applySystemBars(String color, boolean light) {
        if (web == null || color == null || !color.matches("#[0-9a-fA-F]{6}")) return;
        final int barColor;
        try { barColor = Color.parseColor(color); } catch (IllegalArgumentException e) { return; }
        getWindow().setStatusBarColor(barColor);
        getWindow().setNavigationBarColor(barColor);
        int flags = web.getSystemUiVisibility();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags = light ? flags | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                    : flags & ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            flags = light ? flags | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
                    : flags & ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        web.setSystemUiVisibility(flags);
    }

    private void pushBluetoothState() {
        if (!pageReady || web == null) return;
        web.evaluateJavascript("window.onBtState&&window.onBtState(" + lastStateCode + ","
                + JSONObject.quote(lastStateText) + ")", null);
    }

    @Override
    protected void onResume() {
        super.onResume();
        ensureMouseService();
        HidController controller = controller();
        if (controller != null) controller.start();
        if (sensorsWanted) sensors.start();
    }

    @Override
    protected void onPause() {
        sensors.stop();
        HidController controller = controller();
        if (controller != null) controller.releaseAll();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        sensors.stop();
        pageReady = false;
        if (mouseService != null) mouseService.removeListener(hidStateListener);
        if (serviceBound || serviceBinding) {
            try { unbindService(serviceConnection); } catch (Exception ignored) {}
        }
        serviceBound = false;
        serviceBinding = false;
        mouseService = null;
        // HID 由前台服务持有，界面销毁不能关闭电脑连接。
        if (web != null) web.destroy();
        super.onDestroy();
    }

    /** 仅本地资产页面可访问；每个方法只做明确的输入或系统蓝牙操作。 */
    private final class BluetoothJsBridge {
        @JavascriptInterface
        public void pair() {
            runOnUiThread(() -> {
                pendingPair = true;
                pendingConnect = false;
                if (!hasBluetoothPermissions()) requestBluetoothPermissions();
                else { ensureMouseService(); runPendingServiceAction(); }
            });
        }

        @JavascriptInterface
        public void settings() {
            runOnUiThread(() -> startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)));
        }

        @JavascriptInterface
        public void setSystemBars(String color, boolean light) {
            runOnUiThread(() -> applySystemBars(color, light));
        }

        @JavascriptInterface
        public boolean isConnected() {
            HidController controller = controller();
            return controller != null && controller.isConnected();
        }

        @JavascriptInterface
        public boolean hasLastHost() {
            HidController controller = controller();
            return controller != null ? controller.hasLastHost()
                    : getSharedPreferences("btmouse_hosts", MODE_PRIVATE).contains("last_host_address");
        }

        @JavascriptInterface
        public void connectLast() {
            runOnUiThread(() -> {
                pendingPair = false;
                pendingConnect = true;
                if (!hasBluetoothPermissions()) requestBluetoothPermissions();
                else { ensureMouseService(); runPendingServiceAction(); }
            });
        }

        @JavascriptInterface
        public void mouseMove(int dx, int dy) {
            HidController controller = controller(); if (controller != null) controller.move(dx, dy);
        }

        @JavascriptInterface
        public void click(String which) {
            HidController controller = controller(); if (controller != null) controller.click(which);
        }

        @JavascriptInterface
        public void button(String which) {
            HidController controller = controller(); if (controller != null) controller.button(which);
        }

        @JavascriptInterface
        public void wheel(int amount) {
            HidController controller = controller(); if (controller != null) controller.wheel(amount);
        }

        @JavascriptInterface
        public void hscroll(int amount) {
            HidController controller = controller(); if (controller != null) controller.hscroll(amount);
        }

        @JavascriptInterface
        public void zoom(int amount) {
            HidController controller = controller(); if (controller != null) controller.zoom(amount);
        }

        @JavascriptInterface
        public boolean key(String name) {
            HidController controller = controller(); return controller != null && controller.key(name);
        }

        @JavascriptInterface
        public boolean combo(String combo) {
            HidController controller = controller(); return controller != null && controller.combo(combo);
        }

        @JavascriptInterface
        public boolean hotkey(String name) {
            HidController controller = controller(); return controller != null && controller.hotkey(name);
        }

        @JavascriptInterface
        public boolean text(String text) {
            HidController controller = controller(); return controller != null && controller.typeText(text);
        }

        @JavascriptInterface
        public void startSensors() {
            sensorsWanted = true;
            runOnUiThread(() -> sensors.start());
        }

        @JavascriptInterface
        public void stopSensors() {
            sensorsWanted = false;
            runOnUiThread(() -> sensors.stop());
        }
    }
}
