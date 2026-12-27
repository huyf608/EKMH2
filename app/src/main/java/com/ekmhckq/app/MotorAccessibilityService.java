package com.ekmhckq.app;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.Context;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.view.accessibility.AccessibilityEvent;

import java.io.File;
import java.util.Map;

/** 无障碍服务：监听前台应用切换，命中监听目标时触发振动 + 边缘红晕动画 */
public class MotorAccessibilityService extends AccessibilityService {

	public static volatile boolean connected = false;
	private String lastPkg = "";
	private Thread animWatcher;

	@Override
	protected void onServiceConnected() {
		super.onServiceConnected();
		connected = true;
		try { ModScripts.runService(this, "service_connected", null, 0); } catch (Throwable ignored) { }
		try {
			AccessibilityServiceInfo info = getServiceInfo();
			if (info != null) {
				info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED;
				info.feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC;
				setServiceInfo(info);
			}
		} catch (Throwable ignored) { }
		startAnimWatcher();
		MotorForegroundWatcher.start(this);
	}

	private void startAnimWatcher() {
		if (animWatcher != null && animWatcher.isAlive()) return;
		animWatcher = new Thread(new Runnable() {
			@Override
			public void run() {
				while (!Thread.currentThread().isInterrupted()) {
					try {
						File f = new File(getFilesDir(), "anim_trigger");
						if (f.exists()) {
							String s = "";
							java.io.BufferedReader br = new java.io.BufferedReader(new java.io.FileReader(f));
							String line = br.readLine();
							br.close();
							if (line != null) s = line.trim();
							if (!s.isEmpty()) {
								// 清空文件（一次性触发）
								new java.io.FileOutputStream(f).close();
								try {
									long dur = Long.parseLong(s);
									MotorEdgeGlow.show(MotorAccessibilityService.this, dur);
								} catch (Throwable ignored) { }
							}
						}
					} catch (Throwable ignored) { }
					try { Thread.sleep(50); } catch (InterruptedException e) { return; }
				}
			}
		}, "motor-anim-watcher");
		animWatcher.start();
	}

	@Override
	public void onAccessibilityEvent(AccessibilityEvent event) {
		if (event == null) return;
		if (!MotorRootHelper.isTriggerEnabled(this)) return;
		// root 模式：由 root watcher 处理，避免重复触发；
		// 但若 root 已不可用（如改用无障碍/Shizuku adb），残留的 root_mode 标记不能挡住触发
		if (new File(getFilesDir(), "root_mode").exists() && MotorRootHelper.isRootCached(this)) return;
		// 有 Shizuku adb/root 权限：交给 MotorForegroundWatcher，用与 root 相同的进程判定
		if (ShizukuHelper.isAvailable() && ShizukuHelper.hasPermission()) return;
		if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
		CharSequence pn = event.getPackageName();
		if (pn == null) return;
		String pkg = pn.toString();
		if ("com.android.systemui".equals(pkg)) return;
		if (pkg.equals(getPackageName())) return;
		if (pkg.equals(lastPkg)) return;
		lastPkg = pkg;
		try { ModScripts.runService(this, "event", pkg, 0); } catch (Throwable ignored) { }
		Map<String, Long> targets = MotorTargets.load(this);
		Long dur = targets.get(pkg);
		if (dur == null) return;
		trigger(dur, pkg);
	}

	private void trigger(long dur, String pkg) {
		try { ModScripts.runService(this, "trigger", pkg, dur); } catch (Throwable ignored) { }
		// 先震动；震动进度到 10% 时再显示红晕
		vibrate(dur, pkg);
		final long delay = Math.max(0, dur / 10);
		new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(new Runnable() {
			@Override public void run() { MotorEdgeGlow.show(MotorAccessibilityService.this, dur); }
		}, delay);
	}

	private void vibrate(long dur, String pkg) {
		int amp = MotorTargets.getAmp(this, pkg);
		if (amp < 0) amp = MotorRootHelper.getAmplitude(this);
		MotorVibrator.vibrate(this, dur, amp);
	}

	@Override
	public void onInterrupt() { }

	@Override
	public void onDestroy() {
		connected = false;
		if (animWatcher != null) animWatcher.interrupt();
		MotorForegroundWatcher.stop();
		super.onDestroy();
	}
}
