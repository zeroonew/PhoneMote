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
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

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
    private static final String TAG = "PhoneMoteHid";
    private static final long KEY_HOLD_MS = 40;
    private static final long TEXT_KEY_STEP_MS = 70;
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
    private BluetoothDevice connectingTarget;
    private String desiredHostAddress = "";
    private String pairingPreviousAddress = "";
    private boolean pairingMode;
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
    private byte[] lastConsumer = HidProtocol.consumer(0);
    private volatile String keyboardStatus = "等待键盘输入";
    private volatile byte hostProtocol = BluetoothHidDevice.PROTOCOL_REPORT_MODE;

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
        // 新配对期间拒绝旧主机的迟到回调；旧电脑解除虚拟线缆后可再次配对。
        allowAutoConnect = false;
        pendingManualConnect = false;
        pairingMode = true;
        desiredHostAddress = "";
        pairingPreviousAddress = host != null ? addressOf(host) : prefs.getString(KEY_HOST_ADDRESS, "");
        releaseAll();
        disconnectKnownConnections();
        host = null;
        connectingTarget = null;
        connecting = false;
        mouseButtons = 0;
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

    private void disconnectKnownConnections() {
        if (hid == null) return;
        try {
            if (host != null) hid.disconnect(host);
            if (connectingTarget != null && !connectingTarget.equals(host)) hid.disconnect(connectingTarget);
            for (BluetoothDevice device : hid.getConnectedDevices()) {
                if (!device.equals(host) && !device.equals(connectingTarget)) hid.disconnect(device);
            }
        } catch (Exception ignored) {}
    }

    void onDiscoverableResult(int resultCode) {
        if (resultCode == Activity.RESULT_CANCELED) {
            state(STATE_WAITING, "未开启可发现；可点“配对新电脑”重试，或从“切换”选择已配对电脑");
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
            connectingTarget = null;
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
            boolean ok = hid.registerApp(sdp, null, null, context.getMainExecutor(), hidCallback);
            if (!ok) state(STATE_ERROR, "系统未能提交蓝牙 HID 注册，请重启蓝牙后重试");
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
                BluetoothDevice active = findConnectedDevice(pluggedDevice);
                if (active != null && acceptConnectedDevice(active)) {
                    pendingManualConnect = false;
                } else if (pendingManualConnect) {
                    pendingManualConnect = false;
                    connectToLast(true);
                } else if (!maybeAutoConnect()) {
                    state(STATE_WAITING, waitingMessage());
                }
            } else {
                registered = false;
                host = null;
                connectingTarget = null;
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
            if (closing || device == null) return;
            if (connectionState == BluetoothProfile.STATE_CONNECTED) {
                acceptConnectedDevice(device);
            } else if (connectionState == BluetoothProfile.STATE_DISCONNECTED) {
                boolean wasHost = host != null && host.equals(device);
                boolean wasConnecting = connectingTarget != null && connectingTarget.equals(device);
                // 旧电脑的迟到断开回调不得覆盖当前主机或界面状态。
                if (!wasHost && !wasConnecting) return;
                if (wasHost) host = null;
                if (wasConnecting) connectingTarget = null;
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
                    state(STATE_WAITING, "等待目标电脑连接；可从“切换”中选择已配对电脑");
                }
            } else if (connectionState == BluetoothProfile.STATE_CONNECTING) {
                if (!isExpectedDevice(device) || (host != null && !host.equals(device))) return;
                connectingTarget = device;
                connecting = true;
                state(STATE_WORKING, "正在与目标电脑建立蓝牙 HID 连接");
            }
        }

        @Override
        public void onGetReport(BluetoothDevice device, byte type, byte id, int bufferSize) {
            if (hid == null || device == null) return;
            try {
                if (id == HidProtocol.MOUSE_ID) hid.replyReport(device, type, id, lastMouse);
                else if (id == HidProtocol.KEYBOARD_ID) hid.replyReport(device, type, id, lastKeyboard);
                else if (id == HidProtocol.CONSUMER_ID) hid.replyReport(device, type, id, lastConsumer);
            } catch (SecurityException ignored) {}
        }

        @Override
        public void onSetProtocol(BluetoothDevice device, byte protocol) {
            hostProtocol = protocol;
            String mode = protocol == BluetoothHidDevice.PROTOCOL_BOOT_MODE ? "Boot" : "Report";
            keyboardStatus = "电脑已选择 " + mode + " 协议";
            Log.i(TAG, "Keyboard protocol: " + mode);
        }

        @Override
        public void onSetReport(BluetoothDevice device, byte type, byte id, byte[] data) {
            // 标准键盘 LED 输出报告；无需亮灯，但必须完成 HID 握手。
            if (hid == null || device == null) return;
            try { hid.reportError(device, BluetoothHidDevice.ERROR_RSP_SUCCESS); }
            catch (Exception e) { Log.w(TAG, "Unable to acknowledge output report", e); }
        }

        @Override
        public void onVirtualCableUnplug(BluetoothDevice device) {
            if (device != null && host != null && !host.equals(device)
                    && (connectingTarget == null || !connectingTarget.equals(device))) return;
            String address = addressOf(device);
            if (!address.isEmpty() && address.equals(prefs.getString(KEY_HOST_ADDRESS, ""))) {
                prefs.edit().remove(KEY_HOST_ADDRESS).remove(KEY_HOST_NAME).apply();
            }
            host = null;
            connectingTarget = null;
            desiredHostAddress = "";
            pairingPreviousAddress = "";
            connecting = false;
            allowAutoConnect = false;
            pendingManualConnect = false;
            mouseButtons = 0;
            state(STATE_WAITING, "电脑已移除旧连接；请重新配对，或切换到其他已配对电脑");
        }
    };

    private String addressOf(BluetoothDevice device) {
        if (device == null) return "";
        try {
            String address = device.getAddress();
            return address == null ? "" : address;
        } catch (SecurityException e) {
            return "";
        }
    }

    private boolean isExpectedDevice(BluetoothDevice device) {
        String address = addressOf(device);
        if (address.isEmpty()) return false;
        if (pairingMode) return !address.equals(pairingPreviousAddress);
        String expected = desiredHostAddress.isEmpty() ? prefs.getString(KEY_HOST_ADDRESS, "") : desiredHostAddress;
        return expected.isEmpty() || expected.equals(address);
    }

    private BluetoothDevice findConnectedDevice(BluetoothDevice pluggedDevice) {
        if (pluggedDevice != null && isExpectedDevice(pluggedDevice)) return pluggedDevice;
        if (hid == null) return null;
        try {
            for (BluetoothDevice device : hid.getConnectedDevices()) {
                if (isExpectedDevice(device)) return device;
            }
        } catch (Exception ignored) {}
        return null;
    }

    private boolean acceptConnectedDevice(BluetoothDevice device) {
        if (device == null || hid == null) return false;
        if (!isExpectedDevice(device) || (host != null && !host.equals(device))) {
            // 公开 API 无法预先屏蔽旧主机入站连接，但可立即断开，且绝不更新输入目标。
            try { hid.disconnect(device); } catch (Exception ignored) {}
            return false;
        }
        host = device;
        desiredHostAddress = addressOf(device);
        connectingTarget = null;
        connecting = false;
        allowAutoConnect = true;
        pairingMode = false;
        pairingPreviousAddress = "";
        pendingManualConnect = false;
        lastConnectAttempt = 0;
        rememberHost(device);
        mouseButtons = 0;
        lastMouse = HidProtocol.mouse(0, 0, 0, 0);
        lastKeyboard = HidProtocol.keyboard(0, 0);
        lastConsumer = HidProtocol.consumer(0);
        state(STATE_CONNECTED, "已连接并记住此电脑，下次打开 APP 会自动回连");
        return true;
    }

    String bondedHostsJson() {
        JSONArray result = new JSONArray();
        if (adapter == null) return result.toString();
        String last = prefs.getString(KEY_HOST_ADDRESS, "");
        try {
            for (BluetoothDevice device : adapter.getBondedDevices()) {
                String address = addressOf(device);
                if (address.isEmpty()) continue;
                String name = device.getName();
                JSONObject item = new JSONObject();
                item.put("address", address);
                item.put("name", name == null || name.trim().isEmpty() ? "已配对设备" : name);
                item.put("last", address.equals(last));
                item.put("connected", host != null && host.equals(device));
                result.put(item);
            }
        } catch (Exception ignored) {}
        return result.toString();
    }

    boolean hasLastHost() {
        return !prefs.getString(KEY_HOST_ADDRESS, "").isEmpty();
    }

    void connectLast() {
        allowAutoConnect = true;
        pairingMode = false;
        pairingPreviousAddress = "";
        desiredHostAddress = prefs.getString(KEY_HOST_ADDRESS, "");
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

    void connectHost(String address) {
        if (address == null || !address.matches("(?i)^([0-9a-f]{2}:){5}[0-9a-f]{2}$")) return;
        allowAutoConnect = true;
        pairingMode = false;
        pairingPreviousAddress = "";
        desiredHostAddress = address.toUpperCase();
        if (!registered || hid == null) {
            pendingManualConnect = true;
            state(STATE_WORKING, "正在启动蓝牙 HID，随后连接所选电脑");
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
        if (!allowAutoConnect) return "等待配对新电脑，或从“切换”中选择已配对电脑";
        return hasLastHost() ? "已记住上次电脑，点顶部“连接”即可回连" : "蓝牙鼠标已就绪，请完成首次配对";
    }

    /** 返回 true 表示已有主机、正在尝试或已给出明确错误，无需再显示通用等待提示。 */
    private boolean connectToLast(boolean manual) {
        pairingMode = false;
        final String address = desiredHostAddress.isEmpty()
                ? prefs.getString(KEY_HOST_ADDRESS, "") : desiredHostAddress;
        if (address.isEmpty()) return false;
        if (host != null) {
            if (address.equals(addressOf(host))) {
                connecting = false;
                connectingTarget = null;
                state(STATE_CONNECTED, "目标电脑已连接");
                return true;
            }
            releaseAll();
            try { if (hid != null) hid.disconnect(host); } catch (Exception ignored) {}
            host = null;
        }
        long now = System.currentTimeMillis();
        if (connecting && connectingTarget != null && address.equals(addressOf(connectingTarget))
                && now - lastConnectAttempt < 10000) return true;
        if (!manual && now - lastConnectAttempt < 10000) return true;
        if (connectingTarget != null && !address.equals(addressOf(connectingTarget))) {
            try { if (hid != null) hid.disconnect(connectingTarget); } catch (Exception ignored) {}
        }
        connecting = false;
        connectingTarget = null;
        BluetoothDevice target = null;
        try {
            if (adapter == null) return true;
            if (!adapter.isEnabled()) {
                state(STATE_OFF, "请开启手机蓝牙后重试回连");
                return true;
            }
            for (BluetoothDevice bonded : adapter.getBondedDevices()) {
                if (address.equals(bonded.getAddress()) && bonded.getBondState() == BluetoothDevice.BOND_BONDED) {
                    target = bonded;
                    break;
                }
            }
        } catch (SecurityException e) {
            state(STATE_ERROR, "缺少附近设备权限，无法回连");
            return true;
        }
        if (target == null) {
            if (address.equals(prefs.getString(KEY_HOST_ADDRESS, ""))) {
                prefs.edit().remove(KEY_HOST_ADDRESS).remove(KEY_HOST_NAME).apply();
            }
            desiredHostAddress = "";
            state(STATE_WAITING, "所选电脑的有效配对记录不存在，请重新配对或选择其他电脑");
            return true;
        }
        String name = address.equals(prefs.getString(KEY_HOST_ADDRESS, ""))
                ? prefs.getString(KEY_HOST_NAME, "所选电脑") : "所选电脑";
        try {
            connecting = true;
            connectingTarget = target;
            lastConnectAttempt = now;
            state(STATE_WORKING, "正在连接：" + name);
            boolean accepted = hid.connect(target);
            if (!accepted) {
                connecting = false;
                connectingTarget = null;
                state(STATE_WAITING, "手机未能主动连接，请在电脑蓝牙列表中点“连接”，或重新配对");
                return true;
            }
            connectionHandler.postDelayed(() -> {
                if (closing || lastConnectAttempt != now || host != null) return;
                if (connecting && connectingTarget != null && address.equals(addressOf(connectingTarget))) {
                    connecting = false;
                    connectingTarget = null;
                    state(STATE_WAITING, "连接超时；请确认电脑蓝牙可用，或重新选择该电脑");
                }
            }, 12000);
        } catch (SecurityException e) {
            connecting = false;
            connectingTarget = null;
            state(STATE_ERROR, "系统拒绝连接：请检查附近设备权限");
        } catch (Exception e) {
            connecting = false;
            connectingTarget = null;
            state(STATE_WAITING, "主动连接失败，请在电脑蓝牙列表中点“连接”，或重新配对");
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
            if (!isConnected()) {
                if (id == HidProtocol.KEYBOARD_ID) keyboardStatus = "发送失败：蓝牙 HID 尚未连接";
                return false;
            }
            currentHid = hid;
            currentHost = host;
            if (id == HidProtocol.MOUSE_ID) lastMouse = report.clone();
            if (id == HidProtocol.KEYBOARD_ID) lastKeyboard = report.clone();
            if (id == HidProtocol.CONSUMER_ID) lastConsumer = report.clone();
        }
        try {
            boolean sent = currentHid.sendReport(currentHost, id, report);
            if (id == HidProtocol.KEYBOARD_ID && !sent) {
                keyboardStatus = "发送失败：Android sendReport 返回 false";
                Log.w(TAG, "Keyboard sendReport returned false");
            }
            return sent;
        } catch (Exception e) {
            if (id == HidProtocol.KEYBOARD_ID) {
                keyboardStatus = "发送异常：" + safeMessage(e);
                Log.w(TAG, "Keyboard sendReport failed", e);
            }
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

    boolean volumeStep(int direction) {
        int bit = direction > 0 ? HidProtocol.VOLUME_UP_BIT
                : direction < 0 ? HidProtocol.VOLUME_DOWN_BIT : 0;
        if (bit == 0) return false;
        if (!sendInput(HidProtocol.CONSUMER_ID, HidProtocol.consumer(bit))) return false;
        // 与实体多媒体键相同：按下后短延时释放；Android 的按键重复负责长按连续调节。
        handler.postDelayed(() -> sendInput(HidProtocol.CONSUMER_ID, HidProtocol.consumer(0)), KEY_HOLD_MS);
        return true;
    }

    void zoom(int amount) {
        sendInput(HidProtocol.KEYBOARD_ID, HidProtocol.keyboard(1, 0));
        sendInput(HidProtocol.MOUSE_ID, HidProtocol.mouse(mouseButtons, 0, 0, amount));
        sendInput(HidProtocol.KEYBOARD_ID, HidProtocol.keyboard(0, 0));
    }

    boolean key(String name) {
        int[] mapped = HidProtocol.namedKey(name);
        if (mapped == null) {
            keyboardStatus = "不支持的按键：" + name;
            return false;
        }
        return tapKey(mapped[0], mapped[1]);
    }

    boolean combo(String combo) {
        int[] mapped = HidProtocol.combo(combo);
        if (mapped == null) {
            keyboardStatus = "不支持的组合键：" + combo;
            return false;
        }
        return tapKey(mapped[0], mapped[1]);
    }

    boolean hotkey(String name) {
        if ("alt_tab".equals(name)) return combo("alt+tab");
        if ("win_tab".equals(name)) return combo("win+tab");
        if ("win_d".equals(name)) return combo("win+d");
        return false;
    }

    boolean typeText(String text) {
        if (text == null || text.length() == 0) {
            keyboardStatus = "没有可发送的字符";
            return false;
        }
        final int[] usages = new int[text.length()];
        final int[] modifiers = new int[text.length()];
        for (int i = 0; i < text.length(); i++) {
            int[] mapped = HidProtocol.asciiKey(text.charAt(i));
            if (mapped == null) {
                keyboardStatus = "该字符不在美式 HID 键盘映射中";
                return false; // 整段拒绝，避免只发送半段文字。
            }
            usages[i] = mapped[0];
            modifiers[i] = mapped[1];
        }
        boolean firstSubmitted = tapKey(usages[0], modifiers[0]);
        if (!firstSubmitted) return false;
        for (int i = 1; i < text.length(); i++) {
            final int index = i;
            handler.postDelayed(() -> tapKey(usages[index], modifiers[index]), i * TEXT_KEY_STEP_MS);
        }
        return true;
    }

    private boolean tapKey(int usage, int modifiers) {
        if (!sendInput(HidProtocol.KEYBOARD_ID, HidProtocol.keyboard(modifiers, usage))) return false;
        keyboardStatus = "按下报告已提交（usage=" + usage + "，modifier=" + modifiers + "）";
        Log.d(TAG, "Keyboard down submitted: usage=" + usage + ", modifier=" + modifiers);
        handler.postDelayed(() -> {
            if (sendInput(HidProtocol.KEYBOARD_ID, HidProtocol.keyboard(0, 0))) {
                keyboardStatus = "按下/释放报告均已提交；电脑是否响应需看实际应用";
                Log.d(TAG, "Keyboard release submitted");
            }
        }, KEY_HOLD_MS);
        return true;
    }

    String keyboardStatus() {
        return keyboardStatus + "；协议="
                + (hostProtocol == BluetoothHidDevice.PROTOCOL_BOOT_MODE ? "Boot" : "Report");
    }

    void releaseAll() {
        handler.removeCallbacksAndMessages(null);
        mouseButtons = 0;
        sendInput(HidProtocol.MOUSE_ID, HidProtocol.mouse(0, 0, 0, 0));
        sendInput(HidProtocol.KEYBOARD_ID, HidProtocol.keyboard(0, 0));
        sendInput(HidProtocol.CONSUMER_ID, HidProtocol.consumer(0));
    }

    void close() {
        connectionHandler.removeCallbacksAndMessages(null);
        releaseAll();
        closing = true;
        BluetoothHidDevice current = hid;
        registered = false;
        host = null;
        connectingTarget = null;
        desiredHostAddress = "";
        pairingPreviousAddress = "";
        pairingMode = false;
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
