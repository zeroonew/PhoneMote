package com.btmouse;

import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHidDevice;
import android.bluetooth.BluetoothHidDeviceAppSdpSettings;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

/** Android 标准 BluetoothHidDevice 通道；电脑将它识别为实体蓝牙鼠标和键盘。 */
final class HidController {
    interface StateListener {
        void onState(int code, String message);
    }

    static final int STATE_INIT = 0;
    static final int STATE_WORKING = 1;
    static final int STATE_WAITING = 2;
    static final int STATE_CONNECTED = 3;
    static final int STATE_OFF = 4;
    static final int STATE_ERROR = 5;

    private static final int DISCOVERABLE_REQUEST = 71;
    private static final String PREFS = "btmouse_hosts";
    private static final String KEY_HOST_ADDRESS = "last_host_address";
    private static final String KEY_HOST_NAME = "last_host_name";
    private final Context context;
    private final StateListener listener;
    private final SharedPreferences prefs;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Handler connectionHandler = new Handler(Looper.getMainLooper());
    private final BluetoothAdapter adapter;
    private BluetoothHidDevice hid;
    private BluetoothDevice host;
    private boolean proxyRequested;
    private boolean registered;
    private boolean allowAutoConnect = true;
    private boolean pendingManualConnect;
    private boolean connecting;
    private long lastConnectAttempt;
    private int registrationRetries;
    private boolean closing;
    private int mouseButtons;
    private byte[] lastMouse = HidProtocol.mouse(0, 0, 0, 0);
    private byte[] lastKeyboard = HidProtocol.keyboard(0, 0);

    HidController(Context context, StateListener listener) {
        this.context = context;
        this.listener = listener;
        this.prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        BluetoothManager manager = (BluetoothManager) context.getSystemService(Context.BLUETOOTH_SERVICE);
        adapter = manager == null ? null : manager.getAdapter();
    }

    void start() {
        closing = false;
        if (adapter == null) {
            state(STATE_ERROR, "此设备没有蓝牙适配器");
            return;
        }
        if (!adapter.isEnabled()) {
            host = null;
            connecting = false;
            mouseButtons = 0;
            state(STATE_OFF, hasLastHost() ? "请开启手机蓝牙，之后会自动回连上次电脑" : "请先开启手机蓝牙，再完成首次配对");
            return;
        }
        if (hid != null || proxyRequested) {
            if (registered && host == null && !maybeAutoConnect()) {
                state(STATE_WAITING, waitingMessage());
            }
            return;
        }
        proxyRequested = true;
        state(STATE_WORKING, "正在启动蓝牙 HID 服务");
        try {
            boolean ok = adapter.getProfileProxy(context, profileListener, BluetoothProfile.HID_DEVICE);
            if (!ok) {
                proxyRequested = false;
                state(STATE_ERROR, "此手机系统未开放蓝牙 HID 设备能力");
            }
        } catch (SecurityException e) {
            proxyRequested = false;
            state(STATE_ERROR, "缺少附近设备/蓝牙权限");
        }
    }

    void makeDiscoverable(Activity activity) {
        // 换电脑期间禁止旧主机自动抢连；新电脑连接成功后会重新启用自动回连。
        allowAutoConnect = false;
        pendingManualConnect = false;
        connecting = false;
        if (hid != null && host != null) {
            try { hid.disconnect(host); } catch (Exception ignored) {}
            host = null;
            mouseButtons = 0;
        }
        start();
        if (adapter == null) return;
        try {
            Intent intent = new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE);
            intent.putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 300);
            activity.startActivityForResult(intent, DISCOVERABLE_REQUEST);
            state(STATE_WORKING, "请允许手机可被其他蓝牙设备发现");
        } catch (SecurityException e) {
            state(STATE_ERROR, "请允许“附近设备”蓝牙权限后重试");
        } catch (Exception e) {
            state(STATE_ERROR, "无法打开配对界面：" + safeMessage(e));
        }
    }

    void onDiscoverableResult(int resultCode) {
        if (resultCode == Activity.RESULT_CANCELED) {
            state(STATE_WAITING, "未开启可发现；可点“换电脑”重试，或点顶部“连接”回连原电脑");
        } else {
            state(registered ? STATE_WAITING : STATE_WORKING,
                    "手机可被发现 5 分钟，请在电脑端添加蓝牙设备");
        }
    }

    private final BluetoothProfile.ServiceListener profileListener = new BluetoothProfile.ServiceListener() {
        @Override
        public void onServiceConnected(int profile, BluetoothProfile proxy) {
            if (closing) return;
            hid = (BluetoothHidDevice) proxy;
            registerHid();
        }

        @Override
        public void onServiceDisconnected(int profile) {
            if (closing) return;
            registered = false;
            host = null;
            hid = null;
            proxyRequested = false;
            connecting = false;
            pendingManualConnect = false;
            state(STATE_WORKING, "蓝牙 HID 服务已失效，正在自动恢复");
            connectionHandler.postDelayed(() -> { if (!closing) start(); }, 800);
        }
    };

    private void registerHid() {
        if (hid == null || registered || closing) return;
        BluetoothHidDeviceAppSdpSettings sdp = new BluetoothHidDeviceAppSdpSettings(
                "PhoneMote Bluetooth", "PhoneMote Mouse and Keyboard", "PhoneMote",
                BluetoothHidDevice.SUBCLASS1_COMBO, HidProtocol.descriptor());
        try {
            state(STATE_WORKING, "正在向系统注册鼠标与键盘");
            hid.registerApp(sdp, null, null, context.getMainExecutor(), hidCallback);
        } catch (SecurityException e) {
            state(STATE_ERROR, "系统拒绝蓝牙 HID 注册：请检查权限");
        } catch (Exception e) {
            state(STATE_ERROR, "HID 注册失败：" + safeMessage(e));
        }
    }

    private final BluetoothHidDevice.Callback hidCallback = new BluetoothHidDevice.Callback() {
        @Override
        public void onAppStatusChanged(BluetoothDevice pluggedDevice, boolean isRegistered) {
            if (closing) return;
            registered = isRegistered;
            if (isRegistered) {
                registrationRetries = 0;
                if (pendingManualConnect) {
                    pendingManualConnect = false;
                    connectToLast(true);
                } else if (!maybeAutoConnect()) {
                    state(STATE_WAITING, waitingMessage());
                }
            } else {
                registered = false;
                host = null;
                connecting = false;
                if (hid != null && registrationRetries < 2) {
                    registrationRetries++;
                    state(STATE_WORKING, "HID 注册已失效，正在重新注册");
                    connectionHandler.postDelayed(() -> { if (!closing) registerHid(); }, 800L * registrationRetries);
                } else {
                    state(STATE_ERROR, "HID 注册失败：此手机系统可能不支持该功能");
                }
            }
        }

        @Override
        public void onConnectionStateChanged(BluetoothDevice device, int connectionState) {
            if (closing) return;
            if (connectionState == BluetoothProfile.STATE_CONNECTED) {
                host = device;
                connecting = false;
                allowAutoConnect = true;
                rememberHost(device);
                mouseButtons = 0;
                state(STATE_CONNECTED, "已连接并记住此电脑，下次打开 APP 会自动回连");
            } else if (connectionState == BluetoothProfile.STATE_DISCONNECTED) {
                if (host == null || host.equals(device)) host = null;
                connecting = false;
                mouseButtons = 0;
                if (allowAutoConnect && hasLastHost()) {
                    state(STATE_WORKING, "连接中断，正在自动回连上次电脑");
                    connectionHandler.postDelayed(() -> {
                        if (closing || !allowAutoConnect || host != null) return;
                        if (registered && hid != null) connectToLast(false);
                        else start();
                    }, 1500);
                } else {
                    state(STATE_WAITING, "等待新电脑配对并连接");
                }
            } else if (connectionState == BluetoothProfile.STATE_CONNECTING) {
                connecting = true;
                state(STATE_WORKING, "正在与电脑建立蓝牙 HID 连接");
            }
        }

        @Override
        public void onGetReport(BluetoothDevice device, byte type, byte id, int bufferSize) {
            if (hid == null || device == null) return;
            try {
                if (id == HidProtocol.MOUSE_ID) hid.replyReport(device, type, id, lastMouse);
                else if (id == HidProtocol.KEYBOARD_ID) hid.replyReport(device, type, id, lastKeyboard);
            } catch (SecurityException ignored) {}
        }

        @Override
        public void onVirtualCableUnplug(BluetoothDevice device) {
            host = null;
            connecting = false;
            mouseButtons = 0;
            state(STATE_WAITING, "电脑已移除连接，请重新配对");
        }
    };

    boolean hasLastHost() {
        return !prefs.getString(KEY_HOST_ADDRESS, "").isEmpty();
    }

    void connectLast() {
        allowAutoConnect = true;
        if (!hasLastHost()) {
            state(STATE_WAITING, "还没有记住电脑，请先完成首次配对");
            return;
        }
        if (!registered || hid == null) {
            pendingManualConnect = true;
            state(STATE_WORKING, "正在启动蓝牙 HID，随后回连上次电脑");
            start();
            return;
        }
        connectToLast(true);
    }

    private boolean maybeAutoConnect() {
        if (!allowAutoConnect || !hasLastHost() || host != null || !registered || hid == null) return false;
        return connectToLast(false);
    }

    private String waitingMessage() {
        if (!allowAutoConnect) return "换电脑模式：请在新电脑蓝牙设置中添加手机";
        return hasLastHost() ? "已记住上次电脑，点顶部“连接”即可回连" : "蓝牙鼠标已就绪，请完成首次配对";
    }

    /** 返回 true 表示已有主机、正在尝试或已给出明确错误，无需再显示通用等待提示。 */
    private boolean connectToLast(boolean manual) {
        if (host != null) return true;
        long now = System.currentTimeMillis();
        if (connecting && now - lastConnectAttempt < 10000) return true;
        if (!manual && now - lastConnectAttempt < 10000) return true;
        connecting = false;
        String address = prefs.getString(KEY_HOST_ADDRESS, "");
        if (address.isEmpty()) return false;
        BluetoothDevice target = null;
        try {
            if (adapter == null) return true;
            if (!adapter.isEnabled()) {
                state(STATE_OFF, "请开启手机蓝牙后重试回连");
                return true;
            }
            for (BluetoothDevice bonded : adapter.getBondedDevices()) {
                if (address.equals(bonded.getAddress())) { target = bonded; break; }
            }
        } catch (SecurityException e) {
            state(STATE_ERROR, "缺少附近设备权限，无法回连");
            return true;
        }
        if (target == null) {
            state(STATE_WAITING, "上次电脑的配对记录已删除，请在面板中点“换电脑”重新配对");
            return true;
        }
        String name = prefs.getString(KEY_HOST_NAME, "上次电脑");
        try {
            connecting = true;
            lastConnectAttempt = now;
            state(STATE_WORKING, "正在回连：" + name);
            boolean accepted = hid.connect(target);
            if (!accepted) {
                connecting = false;
                state(STATE_WAITING, "手机未能主动回连，请在电脑蓝牙列表中点“连接”");
            }
        } catch (SecurityException e) {
            connecting = false;
            state(STATE_ERROR, "系统拒绝回连：请检查附近设备权限");
        } catch (Exception e) {
            connecting = false;
            state(STATE_WAITING, "主动回连失败，请在电脑蓝牙列表中点“连接”");
        }
        return true;
    }

    private void rememberHost(BluetoothDevice device) {
        String name = "上次电脑";
        String address;
        try {
            address = device.getAddress();
            String value = device.getName();
            if (value != null && !value.trim().isEmpty()) name = value;
        } catch (SecurityException e) {
            return;
        }
        prefs.edit().putString(KEY_HOST_ADDRESS, address)
                .putString(KEY_HOST_NAME, name).apply();
    }

    synchronized boolean isConnected() {
        return !closing && registered && hid != null && host != null && adapter != null && adapter.isEnabled();
    }

    private boolean sendInput(int id, byte[] report) {
        BluetoothHidDevice currentHid;
        BluetoothDevice currentHost;
        synchronized (this) {
            if (!isConnected()) return false;
            currentHid = hid;
            currentHost = host;
            if (id == HidProtocol.MOUSE_ID) lastMouse = report.clone();
            if (id == HidProtocol.KEYBOARD_ID) lastKeyboard = report.clone();
        }
        try {
            return currentHid.sendReport(currentHost, id, report);
        } catch (SecurityException e) {
            return false;
        }
    }

    void move(int dx, int dy) {
        int remainingX = dx, remainingY = dy;
        while (remainingX != 0 || remainingY != 0) {
            int chunkX = HidProtocol.clamp127(remainingX);
            int chunkY = HidProtocol.clamp127(remainingY);
            if (!sendInput(HidProtocol.MOUSE_ID, HidProtocol.mouse(mouseButtons, chunkX, chunkY, 0))) return;
            remainingX -= chunkX;
            remainingY -= chunkY;
        }
    }

    void click(String which) {
        final int bit = HidProtocol.buttonBit(which);
        if (bit == 0) return;
        synchronized (this) { mouseButtons |= bit; }
        sendInput(HidProtocol.MOUSE_ID, HidProtocol.mouse(mouseButtons, 0, 0, 0));
        handler.postDelayed(() -> {
            synchronized (HidController.this) { mouseButtons &= ~bit; }
            sendInput(HidProtocol.MOUSE_ID, HidProtocol.mouse(mouseButtons, 0, 0, 0));
        }, 55);
    }

    void button(String which) {
        if (which == null || which.length() == 0) {
            mouseButtons = 0;
        } else {
            int bit = HidProtocol.buttonBit(which);
            if (bit == 0) return;
            mouseButtons |= bit;
        }
        sendInput(HidProtocol.MOUSE_ID, HidProtocol.mouse(mouseButtons, 0, 0, 0));
    }

    void wheel(int amount) {
        // 与网络版协议一致：正值向下；HID wheel 正值向上。
        sendInput(HidProtocol.MOUSE_ID, HidProtocol.mouse(mouseButtons, 0, 0, -amount));
    }

    void hscroll(int amount) {
        sendInput(HidProtocol.PAN_ID, HidProtocol.pan(amount));
    }

    void zoom(int amount) {
        sendInput(HidProtocol.KEYBOARD_ID, HidProtocol.keyboard(1, 0));
        sendInput(HidProtocol.MOUSE_ID, HidProtocol.mouse(mouseButtons, 0, 0, amount));
        sendInput(HidProtocol.KEYBOARD_ID, HidProtocol.keyboard(0, 0));
    }

    boolean key(String name) {
        int[] mapped = HidProtocol.namedKey(name);
        if (mapped == null) return false;
        tapKey(mapped[0], mapped[1]);
        return true;
    }

    boolean combo(String combo) {
        int[] mapped = HidProtocol.combo(combo);
        if (mapped == null) return false;
        tapKey(mapped[0], mapped[1]);
        return true;
    }

    boolean hotkey(String name) {
        if ("alt_tab".equals(name)) return combo("alt+tab");
        if ("win_tab".equals(name)) return combo("win+tab");
        if ("win_d".equals(name)) return combo("win+d");
        return false;
    }

    boolean typeText(String text) {
        if (text == null || text.length() == 0) return false;
        final int[] usages = new int[text.length()];
        final int[] modifiers = new int[text.length()];
        for (int i = 0; i < text.length(); i++) {
            int[] mapped = HidProtocol.asciiKey(text.charAt(i));
            if (mapped == null) return false; // 整段拒绝，避免只发送半段文字。
            usages[i] = mapped[0];
            modifiers[i] = mapped[1];
        }
        for (int i = 0; i < text.length(); i++) {
            final int index = i;
            handler.postDelayed(() -> tapKey(usages[index], modifiers[index]), i * 42L);
        }
        return true;
    }

    private void tapKey(int usage, int modifiers) {
        sendInput(HidProtocol.KEYBOARD_ID, HidProtocol.keyboard(modifiers, usage));
        handler.postDelayed(() -> sendInput(HidProtocol.KEYBOARD_ID, HidProtocol.keyboard(0, 0)), 20);
    }

    void releaseAll() {
        handler.removeCallbacksAndMessages(null);
        mouseButtons = 0;
        sendInput(HidProtocol.MOUSE_ID, HidProtocol.mouse(0, 0, 0, 0));
        sendInput(HidProtocol.KEYBOARD_ID, HidProtocol.keyboard(0, 0));
    }

    void close() {
        connectionHandler.removeCallbacksAndMessages(null);
        releaseAll();
        closing = true;
        BluetoothHidDevice current = hid;
        registered = false;
        host = null;
        hid = null;
        proxyRequested = false;
        connecting = false;
        pendingManualConnect = false;
        allowAutoConnect = true;
        registrationRetries = 0;
        lastConnectAttempt = 0;
        if (current != null) {
            try { current.unregisterApp(); } catch (Exception ignored) {}
        }
        if (adapter != null && current != null) {
            try { adapter.closeProfileProxy(BluetoothProfile.HID_DEVICE, current); } catch (Exception ignored) {}
        }
    }

    private void state(int code, String message) {
        listener.onState(code, message);
    }

    private static String safeMessage(Exception e) {
        String value = e.getMessage();
        return value == null ? e.getClass().getSimpleName() : value;
    }
}
