package com.ekmhckq.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

/** 前台服务：收到 duration 后播放边缘红晕动画，结束后自行停止 */
public class MotorOverlayService extends Service {

	private static final String CHANNEL = "motor_overlay";

	@Override
	public void onCreate() {
		super.onCreate();
		try {
			if (Build.VERSION.SDK_INT >= 26) {
				NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
				if (nm != null) {
					NotificationChannel ch = new NotificationChannel(CHANNEL, "边缘红晕动画",
							NotificationManager.IMPORTANCE_LOW);
					nm.createNotificationChannel(ch);
				}
			}
		} catch (Throwable ignored) { }
	}

	@Override
	public int onStartCommand(Intent intent, int flags, int startId) {
		if (!MotorRootHelper.isTriggerEnabled(this)) {
			stopSelf();
			return START_NOT_STICKY;
		}
		int duration = 500;
		int delay = 0;
		if (intent != null) {
			duration = intent.getIntExtra("duration", 500);
			delay = intent.getIntExtra("delay", 0);
		}
		final int dur = Math.max(50, Math.min(duration, 10000));
		final int dly = Math.max(0, Math.min(delay, dur));
		try { ModScripts.runService(this, "overlay", null, dur); } catch (Throwable ignored) { }
		try {
			android.app.Notification.Builder b = new android.app.Notification.Builder(this)
					.setSmallIcon(R.mipmap.ic_launcher)
					.setContentTitle("更好的启动动画")
					.setContentText("边缘红晕动画");
			if (Build.VERSION.SDK_INT >= 26) b.setChannelId(CHANNEL);
			startForeground(1001, b.build());
		} catch (Throwable ignored) { }
		new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
			@Override public void run() { MotorEdgeGlow.show(MotorOverlayService.this, dur); }
		}, dly);
		new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
			@Override
			public void run() {
				try { stopSelf(); } catch (Throwable ignored) { }
			}
		}, dly + dur + 400L);
		return START_NOT_STICKY;
	}

	@Override
	public IBinder onBind(Intent intent) { return null; }
}
