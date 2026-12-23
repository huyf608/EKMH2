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
		// root 模式：由 root watcher 处理，避免重复触发
		if (new File(getFilesDir(), "root_mode").exists()) return;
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
		MotorEdgeGlow.show(this, dur);
		vibrate(dur, pkg);
	}

	private void vibrate(long dur, String pkg) {
		try {
			Vibrator v = null;
			if (Build.VERSION.SDK_INT >= 31) {
				VibratorManager vm = (VibratorManager) getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
				if (vm != null) v = vm.getDefaultVibrator();
			}
			if (v == null) v = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
			if (v == null || !v.hasVibrator()) return;
			long d = Math.max(50, dur);
			// 优先用该 APP 保存的强度；否则用全局/系统默认
			int amp = MotorTargets.getAmp(this, pkg);
			if (amp < 0) amp = MotorRootHelper.getAmplitude(this);
			v.vibrate(VibrationEffect.createOneShot(d,
					amp < 0 ? VibrationEffect.DEFAULT_AMPLITUDE : amp));
		} catch (Throwable ignored) { }
	}

	@Override
	public void onInterrupt() { }

	@Override
	public void onDestroy() {
		connected = false;
		if (animWatcher != null) animWatcher.interrupt();
		super.onDestroy();
	}
}
