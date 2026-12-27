package com.ekmhckq.app;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.List;

/** Shizuku（ADB / root 权限）支持 */
public class ShizukuHelper {
	public static final int REQ_CODE = 32901;
	private static final String SHIZUKU_PKG = "moe.shizuku.privileged.api";

	public static boolean isInstalled(Context c) {
		try { c.getPackageManager().getPackageInfo(SHIZUKU_PKG, 0); return true; } catch (Throwable t) { return false; }
	}

	public static boolean isAvailable() {
		try { return rikka.shizuku.Shizuku.pingBinder(); } catch (Throwable t) { return false; }
	}

	public static boolean hasPermission() {
		try {
			return rikka.shizuku.Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
		} catch (Throwable t) { return false; }
	}

	public static void requestPermission(int code) {
		try { rikka.shizuku.Shizuku.requestPermission(code); } catch (Throwable ignored) { }
	}

	/** Shizuku 服务端以 root 运行为 true（uid 0=root，2000=shell/adb） */
	public static boolean isRootMode() {
		try { return rikka.shizuku.Shizuku.getUid() == 0; } catch (Throwable t) { return false; }
	}

	/** 通过 Shizuku 执行 shell（ADB 还是 root 取决于 Shizuku 启动方式） */
	public static String exec(String cmd) {
		try {
			java.lang.reflect.Method m = rikka.shizuku.Shizuku.class.getDeclaredMethod(
					"newProcess", String[].class, String[].class, String.class);
			m.setAccessible(true);
			Process p = (Process) m.invoke(null, new String[]{"sh", "-c", cmd}, null, null);
			if (p == null) return null;
			StringBuilder out = new StringBuilder();
			BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
			String line;
			while ((line = r.readLine()) != null) out.append(line).append('\n');
			BufferedReader er = new BufferedReader(new InputStreamReader(p.getErrorStream()));
			while ((line = er.readLine()) != null) out.append(line).append('\n');
			p.waitFor();
			return out.toString();
		} catch (Throwable t) { return null; }
	}

	/** 权限授予管理器名称（Shizuku / 甲壳虫 ADB 等） */
	public static String managerName(Context c) {
		try {
			PackageManager pm = c.getPackageManager();
			List<ApplicationInfo> apps = pm.getInstalledApplications(0);
			for (ApplicationInfo ai : apps) {
				String label = String.valueOf(pm.getApplicationLabel(ai));
				String pkg = ai.packageName.toLowerCase();
				if (pkg.equals(SHIZUKU_PKG) || label.contains("Shizuku")
						|| label.contains("甲壳虫") || label.toUpperCase().contains("ADB"))
					return label;
			}
		} catch (Throwable ignored) { }
		return isAvailable() ? "Shizuku" : "";
	}

	/** 找到的 root 权限管理器包名（找不到返回 null） */
	public static String rootManagerPackage(Context c) {
		String[] pkgs = {"com.sukisu.nova", "me.weishu.kernelsu", "com.topjohnwu.magisk",
				"me.bmax.apatch", "com.rifsxd.ksunext"};
		try {
			android.content.pm.PackageManager pm = c.getPackageManager();
			for (String p : pkgs) {
				try { pm.getApplicationInfo(p, 0); return p; } catch (Throwable ignored) { }
			}
			for (android.content.pm.ApplicationInfo ai : pm.getInstalledApplications(0)) {
				String pk = ai.packageName.toLowerCase();
				if (pk.contains("sukisu") || pk.contains("kernelsu") || pk.contains("magisk") || pk.contains("apatch"))
					return ai.packageName;
			}
		} catch (Throwable ignored) { }
		return null;
	}

	/** root 权限管理器名称（SukiSU / Magisk / KernelSU / APatch 等） */
	public static String rootManagerName(Context c) {
		String[] pkgs = {"com.sukisu.nova", "me.weishu.kernelsu", "com.topjohnwu.magisk",
				"me.bmax.apatch", "com.rifsxd.ksunext"};
		try {
			PackageManager pm = c.getPackageManager();
			for (String p : pkgs) {
				try {
					ApplicationInfo ai = pm.getApplicationInfo(p, 0);
					return String.valueOf(pm.getApplicationLabel(ai));
				} catch (Throwable ignored) { }
			}
			for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
				String pk = ai.packageName.toLowerCase();
				if (pk.contains("sukisu") || pk.contains("kernelsu") || pk.contains("magisk") || pk.contains("apatch"))
					return String.valueOf(pm.getApplicationLabel(ai));
			}
		} catch (Throwable ignored) { }
		return "";
	}
}
