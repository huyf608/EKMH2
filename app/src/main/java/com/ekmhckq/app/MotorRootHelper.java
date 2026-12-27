package com.ekmhckq.app;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;

/** 内嵌自「马达触发器」的 root 功能：无障碍修复、root 模式脚本、性能模式触发 */
public class MotorRootHelper {

	private static String readAsset(Context c, String name) {
		try {
			InputStream in = c.getAssets().open("motor/" + name);
			java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
			byte[] buf = new byte[4096];
			int n;
			while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
			in.close();
			return new String(bos.toByteArray(), "UTF-8");
		} catch (Throwable t) {
			return "";
		}
	}

	private static String readAssetStr(Context c, String name) {
		return readAsset(c, name);
	}

	/** 执行 su -c，返回输出（失败返回 null） */
	public static String su(String cmd) {
		try {
			Process p = Runtime.getRuntime().exec(new String[]{"su", "-c", cmd});
			StringBuilder out = new StringBuilder();
			BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
			String line;
			while ((line = r.readLine()) != null) out.append(line).append('\n');
			BufferedReader er = new BufferedReader(new InputStreamReader(p.getErrorStream()));
			while ((line = er.readLine()) != null) out.append(line).append('\n');
			int code = p.waitFor();
			if (code != 0) return null;
			return out.toString();
		} catch (Throwable t) {
			return null;
		}
	}

	/** 优先 root（su），否则用 Shizuku（adb/root）执行 shell；都不可用返回 null */
	public static String shellExec(Context c, String cmd) {
		String out = su(cmd);
		if (out != null) return out;
		if (ShizukuHelper.isAvailable() && ShizukuHelper.hasPermission()) return ShizukuHelper.exec(cmd);
		return null;
	}

	/** 权限来源：<管理器> root / <管理器> adb / 系统无障碍 / 无权限 */
	public static String permissionSource(Context c) {
		try {
			String out = su("whoami");
			if (out != null && out.trim().contains("root")) {
				String rm = ShizukuHelper.rootManagerName(c);
				return (rm.isEmpty() ? "root" : rm + " root");
			}
			if (ShizukuHelper.isAvailable()) {
				String mgr = ShizukuHelper.managerName(c);
				if (mgr.isEmpty()) mgr = "Shizuku";
				if (!ShizukuHelper.hasPermission()) return mgr + "（未授权）";
				return mgr + (ShizukuHelper.isRootMode() ? " root" : " adb");
			}
			try {
				String cur = android.provider.Settings.Secure.getString(
						c.getContentResolver(), "enabled_accessibility_services");
				String svc = c.getPackageName() + "/" + MotorAccessibilityService.class.getName();
				if (cur != null && cur.contains(svc)) return "系统无障碍";
			} catch (Throwable ignored) { }
		} catch (Throwable ignored) { }
		return "无权限";
	}

	/** 用 shell（su 或 Shizuku）开启无障碍服务 */
	public static boolean enableAccessibilityByShell(Context c) {
		try {
			String svc = c.getPackageName() + "/" + MotorAccessibilityService.class.getName();
			String cur = shellExec(c, "settings get secure enabled_accessibility_services");
			if (cur == null) cur = "";
			cur = cur.trim();
			String next;
			if (cur.isEmpty() || "null".equals(cur)) next = svc;
			else if (cur.contains(svc)) next = cur;
			else next = cur + ":" + svc;
			String r = shellExec(c, "settings put secure enabled_accessibility_services " + next
					+ " && settings put secure accessibility_enabled 1");
			return r != null;
		} catch (Throwable t) { return false; }
	}

	/** 触发功能总开关（默认关闭）；root / 无障碍 两种模式共用 */
	public static boolean isTriggerEnabled(Context c) {
		return c.getSharedPreferences("ekmhckq", 0).getBoolean("motor_enabled", false);
	}

	/** 震动强度：0-255；-1 = 系统默认 */
	public static int getAmplitude(Context c) {
		int v = c.getSharedPreferences("ekmhckq", 0).getInt("motor_amplitude", -1);
		if (v < 0) return -1;
		if (v > 255) v = 255;
		return v;
	}

	public static void setAmplitude(Context c, int amp) {
		if (amp < 0) amp = -1;
		if (amp > 255) amp = 255;
		c.getSharedPreferences("ekmhckq", 0).edit().putInt("motor_amplitude", amp).apply();
		syncEnabledFlag(c);
	}

	/** 保存/添加目标后：震动强度还原为默认 */
	public static void resetAmplitude(Context c) {
		setAmplitude(c, -1);
	}

	/** 把总开关同步到 files/motor_enabled（"1"/"0"），root 守护脚本每轮读取；同时写 motor_amplitude */
	public static void syncEnabledFlag(Context c) {
		try {
			java.io.File dir = c.getFilesDir();
			if (dir != null) dir.mkdirs();
			java.io.File f = new java.io.File(c.getFilesDir(), "motor_enabled");
			java.io.FileWriter fw = new java.io.FileWriter(f, false);
			fw.write(isTriggerEnabled(c) ? "1" : "0");
			fw.close();
			int amp = getAmplitude(c);
			java.io.File fa = new java.io.File(c.getFilesDir(), "motor_amplitude");
			java.io.FileWriter fwa = new java.io.FileWriter(fa, false);
			fwa.write(String.valueOf(amp < 0 ? 255 : amp));
			fwa.close();
		} catch (Throwable ignored) { }
	}

	public static boolean isRoot(Context c) {
		String out = su("whoami");
		if (out != null && out.trim().contains("root")) return true;
		return ShizukuHelper.isAvailable() && ShizukuHelper.hasPermission() && ShizukuHelper.isRootMode();
	}

	private static long rootCheckAt = 0;
	private static boolean rootCheckVal = false;

	/** 带缓存的 isRoot（5 秒），避免无障碍事件里频繁 su */
	public static boolean isRootCached(Context c) {
		long now = System.currentTimeMillis();
		if (now - rootCheckAt < 5000) return rootCheckVal;
		rootCheckVal = isRoot(c);
		rootCheckAt = now;
		return rootCheckVal;
	}

	public static boolean isRootMode(Context c) {
		return new File(c.getFilesDir(), "root_mode").exists();
	}

	/** 修无障碍服务（空壳状态）+ 允许悬浮窗 + 清 root 标记 */
	public static boolean fixAccessibility(Context c) {
		String s = readAssetStr(c, "root_fix.sh");
		return !s.isEmpty() && shellExec(c, s) != null;
	}

	/** 开启 root 动画触发（写 root_mode/anim_trigger + 开无障碍） */
	public static boolean enableAnimationAccessibility(Context c) {
		String s = readAssetStr(c, "root_enable.sh");
		return !s.isEmpty() && shellExec(c, s) != null;
	}

	/** 同步 root 监听脚本（按 targets.txt 生成每个包脚本 + root_watch.sh） */
	public static void syncRootScripts(Context c) {
		try {
			String watch = readAssetStr(c, "root_watch.sh");
			if (watch.isEmpty()) return;
			File f = new File(c.getFilesDir(), "root_watch.sh");
			if (f.getParentFile() != null) f.getParentFile().mkdirs();
			FileOutputStream fos = new FileOutputStream(f);
			fos.write(watch.getBytes("UTF-8"));
			fos.close();
			shellExec(c, "chmod 666 " + f.getAbsolutePath());
			String sync = readAssetStr(c, "root_sync.sh");
			if (!sync.isEmpty()) shellExec(c, sync);
		} catch (Throwable ignored) { }
	}

	/** 启动 root 守护线程 */
	public static boolean startRootDaemon(Context c) {
		String s = readAssetStr(c, "root_start.sh");
		return !s.isEmpty() && shellExec(c, s) != null;
	}


	/** 关闭触发功能：只停止/阻止脚本运行，不清理已生成的脚本与状态（下次开启可立刻恢复） */
	public static void stopAll(Context c) {
		try {
			File dir = c.getFilesDir();
			dir.mkdirs();
			new FileOutputStream(new File(dir, "root_stop")).close();
		} catch (Throwable ignored) { }
		try { new File(c.getFilesDir(), "anim_trigger").delete(); } catch (Throwable ignored) { }
		try { c.stopService(new android.content.Intent(c, MotorOverlayService.class)); } catch (Throwable ignored) { }
		boolean canShell = isRoot(c) || (ShizukuHelper.isAvailable() && ShizukuHelper.hasPermission());
		if (canShell) {
			shellExec(c, "ps -A -o PID,ARGS 2>/dev/null | grep '[c]om.ekmhckq.app/files/root_watch.sh' | while read pid rest; do kill $pid 2>/dev/null; done; rm -f /data/local/tmp/motor_trigger_root.pid /data/data/com.ekmhckq.app/files/root_stop");
		}
	}

	/** 退出 root 模式（清标记 + 移除无障碍 + 允许悬浮窗） */
	public static boolean clearRootMarker(Context c) {
		String s = readAssetStr(c, "root_fix.sh");
		return !s.isEmpty() && su(s) != null;
	}
}
