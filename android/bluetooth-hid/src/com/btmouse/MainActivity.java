package com.btmouse;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.provider.Settings;
import android.view.DisplayCutout;
import android.view.KeyEvent;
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
    private String pendingHostAddress;
    private int lastStateCode = HidController.STATE_INIT;
    private String lastStateText = "正在启动";
    private static final String DEFAULT_BAR_COLOR = "#0B1020";
    private FrameLayout rootView;
    private String currentBarColor = DEFAULT_BAR_COLOR;
    private boolean currentBarLight;
    private boolean immersiveMode;
    private final VolumeKeyRouter volumeKeys = new VolumeKeyRouter(new VolumeKeyRouter.Target() {
        @Override
        public boolean isConnected() {
            HidController controller = MainActivity.this.controller();
            return controller != null && controller.isConnected();
        }

        @Override
        public boolean sendVolumeStep(int direction) {
            HidController controller = MainActivity.this.controller();
            return controller != null && controller.volumeStep(direction);
        }
    });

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
            pendingHostAddress = null;
            controller.makeDiscoverable(this);
        } else if (pendingConnect) {
            String address = pendingHostAddress;
            pendingConnect = false;
            pendingHostAddress = null;
            if (address == null) controller.connectLast();
            else controller.connectHost(address);
        }
    }

    @SuppressLint({"SetJavaScriptEnabled", "JavascriptInterface"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(Color.parseColor(DEFAULT_BAR_COLOR));
        getWindow().setNavigationBarColor(Color.parseColor(DEFAULT_BAR_COLOR));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            getWindow().setDecorFitsSystemWindows(false);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WindowManager.LayoutParams attrs = getWindow().getAttributes();
            attrs.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(attrs);
        }

        sensors = new SensorBridge(this, new SensorBridge.Listener() {
            @Override
            public void onRotation(float r0, float r1, float r2,
                                   float r3, float r4, float r5,
                                   float r6, float r7, float r8) {
                runOnUiThread(() -> {
                    if (pageReady) web.evaluateJavascript(
                            "window.onSensorRotation&&window.onSensorRotation("
                                    + r0 + "," + r1 + "," + r2 + "," + r3 + "," + r4 + ","
                                    + r5 + "," + r6 + "," + r7 + "," + r8 + ")", null);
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
        web.setBackgroundColor(Color.parseColor(DEFAULT_BAR_COLOR));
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
        rootView = root;
        root.setBackgroundColor(Color.parseColor(DEFAULT_BAR_COLOR));
        root.addView(web, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        // 竖屏保留系统栏/挖孔安全区；横屏沉浸式把工作区扩展到整块屏幕。
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            int left = 0, top = 0, right = 0, bottom = 0;
            if (!immersiveMode) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    // IME 不参与 WebView 尺寸或边距计算。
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
        applySystemBars(DEFAULT_BAR_COLOR, false);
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
            pendingHostAddress = null;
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
        currentBarColor = color;
        currentBarLight = light;
        getWindow().setStatusBarColor(barColor);
        getWindow().setNavigationBarColor(barColor);
        web.setBackgroundColor(barColor);
        if (rootView != null) rootView.setBackgroundColor(barColor);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            android.view.WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                int mask = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                controller.setSystemBarsAppearance(light ? mask : 0, mask);
            }
        } else {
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
    }

    private void applyImmersiveMode() {
        if (web == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            android.view.WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                if (immersiveMode) {
                    controller.hide(WindowInsets.Type.systemBars());
                    controller.setSystemBarsBehavior(
                            android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                } else {
                    controller.show(WindowInsets.Type.systemBars());
                }
            }
        } else {
            int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE;
            if (immersiveMode) {
                flags |= View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN;
            }
            web.setSystemUiVisibility(flags);
        }
        if (rootView != null) rootView.requestApplyInsets();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && immersiveMode) applyImmersiveMode();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        // Android 会在长按时重复回调；每次已接管的回调都发送一次电脑音量步进。
        if (volumeKeys.onKeyDown(keyCode)) return true;
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        // 只消费已经由本应用接管的按下事件，未连接时仍保持手机自身音量键行为。
        if (volumeKeys.onKeyUp(keyCode)) return true;
        return super.onKeyUp(keyCode, event);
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
        applyImmersiveMode();
        applySystemBars(currentBarColor, currentBarLight);
        HidController controller = controller();
        if (controller != null) controller.start();
        if (sensorsWanted) sensors.start();
    }

    @Override
    protected void onPause() {
        volumeKeys.reset();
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
    private Vibrator vibrator() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            VibratorManager manager = (VibratorManager) getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
            return manager == null ? null : manager.getDefaultVibrator();
        }
        return (Vibrator) getSystemService(VIBRATOR_SERVICE);
    }

    private void mechanicalFeedback(int strength) {
        if (strength <= 0) return;
        Vibrator vibrator = vibrator();
        if (vibrator == null) return;
        try {
            if (!vibrator.hasVibrator()) return;
            int level = Math.max(1, Math.min(100, strength));
            long down = 10 + level / 10;
            long up = 7 + level / 20;
            VibrationEffect effect;
            if (vibrator.hasAmplitudeControl()) {
                int amplitude = Math.max(80, Math.min(255, Math.round(70 + level * 1.85f)));
                effect = VibrationEffect.createWaveform(new long[] {0, down, 12, up},
                        new int[] {0, amplitude, 0, Math.max(1, amplitude / 3)}, -1);
            } else {
                // 无幅度控制的马达用双段时长模拟段落感，不宣称具备真实力度调节。
                effect = VibrationEffect.createWaveform(new long[] {0, down, 12, up}, -1);
            }
            vibrator.vibrate(effect);
        } catch (Exception ignored) {}
    }

    /** 仅本地资产页面可访问；每个方法只做明确的输入或系统蓝牙操作。 */
    private final class BluetoothJsBridge {
        @JavascriptInterface
        public void pair() {
            runOnUiThread(() -> {
                pendingPair = true;
                pendingConnect = false;
                pendingHostAddress = null;
                if (!hasBluetoothPermissions()) requestBluetoothPermissions();
                else { ensureMouseService(); runPendingServiceAction(); }
            });
        }

        @JavascriptInterface
        public void setTouchOrientation(int direction) {
            runOnUiThread(() -> {
                int orientation;
                if (direction == 1) orientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE;
                else if (direction == 2) orientation = ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT;
                else if (direction == 3) orientation = ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE;
                else orientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT;
                setRequestedOrientation(orientation);
            });
        }

        @JavascriptInterface
        public void vibrate(int strength) {
            runOnUiThread(() -> mechanicalFeedback(strength));
        }

        @JavascriptInterface
        public void setVolumeKeysEnabled(boolean enabled) {
            runOnUiThread(() -> volumeKeys.setEnabled(enabled));
        }

        @JavascriptInterface
        public void setImmersiveMode(boolean enabled) {
            runOnUiThread(() -> {
                immersiveMode = enabled;
                applyImmersiveMode();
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
        public String getKeyboardStatus() {
            HidController controller = controller();
            return controller == null ? "键盘服务尚未就绪" : controller.keyboardStatus();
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
                pendingHostAddress = null;
                if (!hasBluetoothPermissions()) requestBluetoothPermissions();
                else { ensureMouseService(); runPendingServiceAction(); }
            });
        }

        @JavascriptInterface
        public void connectHost(String address) {
            if (address == null || !address.matches("(?i)^([0-9a-f]{2}:){5}[0-9a-f]{2}$")) return;
            final String target = address.toUpperCase();
            runOnUiThread(() -> {
                pendingPair = false;
                pendingConnect = true;
                pendingHostAddress = target;
                if (!hasBluetoothPermissions()) requestBluetoothPermissions();
                else { ensureMouseService(); runPendingServiceAction(); }
            });
        }

        @JavascriptInterface
        public String getBondedHosts() {
            HidController controller = controller();
            return controller == null ? "[]" : controller.bondedHostsJson();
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
