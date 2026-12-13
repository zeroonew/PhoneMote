package com.btmouse;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;

/** 将 Android 旋转矢量转换为手机坐标系到地球坐标系的完整旋转矩阵。 */
final class SensorBridge implements SensorEventListener {
    interface Listener {
        void onRotation(float r0, float r1, float r2,
                        float r3, float r4, float r5,
                        float r6, float r7, float r8);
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
        // 完整 R：Web 端用 R_base^T · R · (0,1,0) 建立手机局部 xz 基准平面。
        listener.onRotation(rotation[0], rotation[1], rotation[2],
                rotation[3], rotation[4], rotation[5],
                rotation[6], rotation[7], rotation[8]);
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}
}
