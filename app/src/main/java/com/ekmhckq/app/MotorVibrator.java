package com.ekmhckq.app;

import android.content.Context;
import android.os.Build;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;

/** 统一震动入口 + 多机型适配兜底（无振幅控制/异常回退默认/旧 API） */
public final class MotorVibrator {

	private MotorVibrator() { }

	public static Vibrator get(Context c) {
		Vibrator v = null;
		try {
			if (Build.VERSION.SDK_INT >= 31) {
				VibratorManager vm = (VibratorManager) c.getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
				if (vm != null) v = vm.getDefaultVibrator();
			}
		} catch (Throwable ignored) { }
		if (v == null) {
			try { v = (Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE); } catch (Throwable ignored) { }
		}
		return v;
	}

	public static void vibrate(Context c, long dur, int amp) {
		try {
			Vibrator v = get(c);
			if (v == null || !v.hasVibrator()) return;
			long d = Math.max(30, dur);
			int a = amp;
			if (a > 255) a = 255;
			if (a < -1) a = -1;
			boolean hasAmp = false;
			try { hasAmp = v.hasAmplitudeControl(); } catch (Throwable ignored) { }
			// 用 ALARM usage：系统「触感反馈」关闭时 USAGE_TOUCH 的震动会被忽略
			try {
				VibrationAttributes attrs = VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM);
				if (a >= 0 && hasAmp) {
					v.vibrate(VibrationEffect.createOneShot(d, a <= 0 ? 1 : a), attrs);
				} else {
					v.vibrate(VibrationEffect.createOneShot(d, VibrationEffect.DEFAULT_AMPLITUDE), attrs);
				}
				return;
			} catch (Throwable ignored) { }
			try {
				if (a >= 0 && hasAmp) {
					v.vibrate(VibrationEffect.createOneShot(d, a <= 0 ? 1 : a));
				} else {
					v.vibrate(VibrationEffect.createOneShot(d, VibrationEffect.DEFAULT_AMPLITUDE));
				}
			} catch (Throwable t1) {
				try {
					v.vibrate(VibrationEffect.createOneShot(d, VibrationEffect.DEFAULT_AMPLITUDE));
				} catch (Throwable t2) {
					try { v.vibrate(d); } catch (Throwable ignored) { }
				}
			}
		} catch (Throwable ignored) { }
	}
}
