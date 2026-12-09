package com.btmouse;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;

/** 将 Android 旋转矢量转换为手机长轴在地球坐标系中的单位向量。 */
final class SensorBridge implements SensorEventListener {
    interface Listener {
        void onVector(float vx, float vy, float vz);
        void onError(String message);
    }

    private final SensorManager manager;
    private final Listener listener;
    private final float[] rotation = new float[9];
    private Sensor sensor;
    private boolean running;

    SensorBridge(Context context, Listener listener) {
        manager = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
        this.listener = listener;
    }

    boolean start() {
        if (running) return true;
        if (manager == null) {
            listener.onError("手机没有可用传感器服务");
            return false;
        }
        sensor = manager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
        if (sensor == null) sensor = manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
        if (sensor == null) {
            listener.onError("此手机不支持旋转矢量姿态传感器");
            return false;
        }
        running = manager.registerListener(this, sensor, 20000); // 50 Hz
        if (!running) listener.onError("姿态传感器启动失败");
        return running;
    }

    void stop() {
        if (manager != null) manager.unregisterListener(this);
        running = false;
    }

    boolean isRunning() { return running; }

    @Override
    public void onSensorChanged(SensorEvent event) {
        SensorManager.getRotationMatrixFromVector(rotation, event.values);
        // R * (0,1,0)：与 Web 飞鼠 alpha/beta 公式使用同一坐标约定。
        listener.onVector(rotation[1], rotation[4], rotation[7]);
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}
}
