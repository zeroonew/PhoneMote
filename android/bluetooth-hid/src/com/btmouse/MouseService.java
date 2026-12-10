package com.btmouse;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Binder;
import android.os.Build;
import android.os.IBinder;

import java.util.concurrent.CopyOnWriteArrayList;

/** 前台服务独立持有 HID；Activity 销毁或进入后台都不主动断开电脑。 */
public final class MouseService extends Service {
    static final String ACTION_STOP = "com.btmouse.action.STOP";
    private static final String CHANNEL_ID = "btmouse_connection";
    private static final int NOTIFICATION_ID = 1001;

    interface StateListener {
        void onState(int code, String message);
    }

    final class LocalBinder extends Binder {
        MouseService getService() { return MouseService.this; }
    }

    private final IBinder binder = new LocalBinder();
    private final CopyOnWriteArrayList<StateListener> listeners = new CopyOnWriteArrayList<>();
    private HidController hid;
    private int lastStateCode = HidController.STATE_INIT;
    private String lastStateText = "正在启动 PhoneMote 蓝牙服务";

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        startForegroundWithType(buildNotification(lastStateText));
        hid = new HidController(getApplicationContext(), this::dispatchState);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            if (hid != null) hid.close();
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }
        startForegroundWithType(buildNotification(lastStateText));
        if (hid != null) hid.start();
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        // 最近任务界面被划掉不等于停止控制；前台服务和 HID 继续保持。
        super.onTaskRemoved(rootIntent);
    }

    @Override
    public void onDestroy() {
        if (hid != null) hid.close();
        listeners.clear();
        super.onDestroy();
    }

    HidController getHid() { return hid; }

    void addListener(StateListener listener) {
        listeners.addIfAbsent(listener);
        listener.onState(lastStateCode, lastStateText);
    }

    void removeListener(StateListener listener) {
        listeners.remove(listener);
    }

    private void dispatchState(int code, String message) {
        lastStateCode = code;
        lastStateText = message;
        for (StateListener listener : listeners) listener.onState(code, message);
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager != null) manager.notify(NOTIFICATION_ID, buildNotification(message));
    }

    private void createNotificationChannel() {
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager == null) return;
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, "PhoneMote 连接", NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("保持手机与电脑之间的蓝牙 HID 连接");
        channel.setShowBadge(false);
        manager.createNotificationChannel(channel);
    }

    private void startForegroundWithType(Notification notification) {
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    private Notification buildNotification(String state) {
        Intent openIntent = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent open = PendingIntent.getActivity(this, 0, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent stopIntent = new Intent(this, MouseService.class).setAction(ACTION_STOP);
        PendingIntent stop = PendingIntent.getService(this, 1, stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .setContentTitle("PhoneMote（飞鼠）")
                .setContentText(state)
                .setContentIntent(open)
                .setCategory(Notification.CATEGORY_SERVICE)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .addAction(0, "断开并退出", stop)
                .build();
    }
}
