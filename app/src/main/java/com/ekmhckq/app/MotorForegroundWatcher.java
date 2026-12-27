package com.ekmhckq.app;

import android.content.Context;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 与 root 脚本同一套进程判定（用于 无障碍 / Shizuku adb 权限）：
 *  - 前台包：dumpsys window 的 mCurrentFocus / mFocusedApp（回退 dumpsys activity activities）
 *  - 最近任务 TID：dumpsys activity recents 中目标的 Task#（回退 activities 的 Task{...}）
 *  - 进入目标 App 立即触发（上一前台包变化）或 TID 变化触发（与 root_watch.sh 一致）
 */
public final class MotorForegroundWatcher {

	private static volatile boolean running = false;
	private static Thread thread;
	private static final Map<String, String> tids = new ConcurrentHashMap<>();
	private static String lastPkg = "";
	private static final Pattern TID_PAT = Pattern.compile("#([0-9]+)");

	private MotorForegroundWatcher() { }

	public static synchronized void start(Context c) {
		if (running) return;
		final Context app = c.getApplicationContext();
		running = true;
		thread = new Thread(new Runnable() {
			@Override public void run() {
				while (running) {
					try { tick(app); } catch (Throwable ignored) { }
					try { Thread.sleep(400); } catch (InterruptedException e) { return; }
				}
			}
		}, "motor-fg-watcher");
		thread.setDaemon(true);
		thread.start();
	}

	public static synchronized void stop() {
		running = false;
		if (thread != null) thread.interrupt();
		thread = null;
	}

	private static void tick(Context c) {
		if (!MotorRootHelper.isTriggerEnabled(c)) return;
		// root 模式由 root_watch.sh 处理
		if (new java.io.File(c.getFilesDir(), "root_mode").exists() && MotorRootHelper.isRootCached(c)) return;
		String pkg = MotorRootHelper.shellExec(c,
				"dumpsys window 2>/dev/null | grep -m1 -E 'mCurrentFocus|mFocusedApp' | sed -E 's#.* u[0-9]+ ([^/]+)/.*#\\1#'");
		if (pkg == null) return;
		pkg = pkg.trim();
		if (!pkg.matches("[A-Za-z0-9._]+")) {
			String out = MotorRootHelper.shellExec(c,
					"dumpsys activity activities 2>/dev/null | grep -m1 -E 'mResumedActivity|ResumedActivity' | sed -nE 's#.* u[0-9]+ ([^/]+)/.*#\\1#p'");
			pkg = out == null ? "" : out.trim();
		}
		if (pkg.isEmpty() || pkg.equals(c.getPackageName()) || "com.android.systemui".equals(pkg)) return;
		Map<String, Long> targets = MotorTargets.load(c);
		boolean target = targets.containsKey(pkg);
		boolean entered = !pkg.equals(lastPkg);
		if (entered) lastPkg = pkg;
		if (!target) return;
		boolean trigger = entered;
		String old = tids.get(pkg);
		String line = MotorRootHelper.shellExec(c,
				"dumpsys activity recents 2>/dev/null | grep -E 'Recent #[0-9]+: Task.* A=[0-9]+:" + pkg + "[ }]' | head -1");
		String tid = null;
		if (line != null) {
			Matcher m = TID_PAT.matcher(line);
			if (m.find()) tid = m.group(1);
		}
		if (tid == null) {
			String l2 = MotorRootHelper.shellExec(c,
					"dumpsys activity activities 2>/dev/null | grep -E 'Task\\{.* A=[0-9]+:" + pkg + "[ }/]' | head -1");
			if (l2 != null) {
				Matcher m = TID_PAT.matcher(l2);
				if (m.find()) tid = m.group(1);
			}
		}
		if (tid != null) {
			if (old != null && !tid.equals(old)) trigger = true;
			tids.put(pkg, tid);
		}
		if (trigger) {
			final long dur = targets.get(pkg) == null ? 500L : targets.get(pkg);
			try { ModScripts.runService(c, "trigger", pkg, dur); } catch (Throwable ignored) { }
			int amp = MotorTargets.getAmp(c, pkg);
			if (amp < 0) amp = MotorRootHelper.getAmplitude(c);
			MotorVibrator.vibrate(c, dur, amp);
			final Context ctx = c;
			new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(new Runnable() {
				@Override public void run() { MotorEdgeGlow.show(ctx, dur); }
			}, Math.max(0, dur / 10));
		}
	}
}
