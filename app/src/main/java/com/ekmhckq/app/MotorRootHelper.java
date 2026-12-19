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

	public static boolean isRoot(Context c) {
		String out = su("whoami");
		return out != null && out.trim().contains("root");
	}

	public static boolean isRootMode(Context c) {
		return new File(c.getFilesDir(), "root_mode").exists();
	}

	/** 修无障碍服务（空壳状态）+ 允许悬浮窗 + 清 root 标记 */
	public static boolean fixAccessibility(Context c) {
		String s = readAssetStr(c, "root_fix.sh");
		return !s.isEmpty() && su(s) != null;
	}

	/** 开启 root 动画触发（写 root_mode/anim_trigger + 开无障碍） */
	public static boolean enableAnimationAccessibility(Context c) {
		String s = readAssetStr(c, "root_enable.sh");
		return !s.isEmpty() && su(s) != null;
	}

	/** 同步 root 监听脚本（按 targets.txt 生成每个包脚本 + root_watch.sh） */
	public static void syncRootScripts(Context c) {
		try {
			String watch = readAssetStr(c, "root_watch.sh");
			if (watch.isEmpty()) return;
			File f = new File(c.getFilesDir(), "root_watch.sh");
			FileOutputStream fos = new FileOutputStream(f);
			fos.write(watch.getBytes("UTF-8"));
			fos.close();
			su("chmod 666 " + f.getAbsolutePath());
			String sync = readAssetStr(c, "root_sync.sh");
			if (!sync.isEmpty()) su(sync);
		} catch (Throwable ignored) { }
	}

	/** 启动 root 守护线程 */
	public static boolean startRootDaemon(Context c) {
		String s = readAssetStr(c, "root_start.sh");
		return !s.isEmpty() && su(s) != null;
	}

	public static String currentForegroundPackage() {
		String out = su("dumpsys window 2>/dev/null | grep -m1 -E 'mCurrentFocus|mFocusedApp' | sed -E 's#.* u[0-9]+ ([^/]+)/.*#\\1#'");
		return out == null ? "" : out.trim();
	}

	/** 退出 root 模式（清标记 + 移除无障碍 + 允许悬浮窗） */
	public static boolean clearRootMarker(Context c) {
		String s = readAssetStr(c, "root_fix.sh");
		return !s.isEmpty() && su(s) != null;
	}
}
