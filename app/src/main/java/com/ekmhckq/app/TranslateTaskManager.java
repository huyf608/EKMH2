package com.ekmhckq.app;

import android.content.Context;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** 后台繁→简任务队列：多个任务排队、逐个串行处理，进度可被 UI 读取 */
public final class TranslateTaskManager {

	public static final class Task {
		public final String title;
		public final List<File> src;
		public final File outDir;
		public int done = 0, total = 0;
		public String currentName = "";
		public String status = "排队中"; // 排队中 / 转换中 / 完成 / 失败

		Task(String title, List<File> src, File outDir) {
			this.title = title;
			this.src = src;
			this.outDir = outDir;
			this.total = src.size();
		}

		public int percent() {
			return total <= 0 ? 0 : Math.min(100, done * 100 / total);
		}

		public boolean active() {
			return !"完成".equals(status) && !"失败".equals(status);
		}
	}

	private static final List<Task> tasks = new ArrayList<Task>();
	private static final List<Listener> listeners = new ArrayList<Listener>();
	private static Thread worker;
	private static boolean working = false;

	public interface Listener { void onTasksChanged(); }

	public static void addListener(Listener l) {
		synchronized (listeners) { if (!listeners.contains(l)) listeners.add(l); }
	}

	public static void removeListener(Listener l) {
		synchronized (listeners) { listeners.remove(l); }
	}

	private static void notifyChanged() {
		List<Listener> copy;
		synchronized (listeners) { copy = new ArrayList<Listener>(listeners); }
		for (Listener l : copy) {
			try { l.onTasksChanged(); } catch (Throwable ignored) { }
		}
	}

	public static List<Task> getTasks() {
		synchronized (tasks) { return new ArrayList<Task>(tasks); }
	}

	public static int activeCount() {
		int n = 0;
		synchronized (tasks) { for (Task t : tasks) if (t.active()) n++; }
		return n;
	}

	/** 当前处理中任务（或队首）的百分比，供底栏显示 */
	public static int activePercent() {
		synchronized (tasks) {
			for (Task t : tasks) if ("转换中".equals(t.status)) return t.percent();
			for (Task t : tasks) if (t.active()) return t.percent();
		}
		return 0;
	}

	public static void clearFinished() {
		synchronized (tasks) {
			for (int i = tasks.size() - 1; i >= 0; i--) {
				if (!tasks.get(i).active()) tasks.remove(i);
			}
		}
		notifyChanged();
	}

	public static Task enqueue(Context c, String title, List<File> src, File outDir) {
		Task ret = null;
		synchronized (tasks) {
			for (Task t : tasks) {
				if (t.active() && t.outDir.equals(outDir)) { ret = t; break; }   // 同目录任务已在队列
			}
			if (ret == null) {
				ret = new Task(title, new ArrayList<File>(src), outDir);
				tasks.add(ret);
			}
		}
		startWorker(c.getApplicationContext());
		notifyChanged();
		return ret;
	}

	private static void startWorker(final Context app) {
		synchronized (TranslateTaskManager.class) {
			if (working) return;
			working = true;
			worker = new Thread(new Runnable() {
				@Override public void run() {
					while (true) {
						Task task = null;
						synchronized (tasks) {
							for (Task t : tasks) {
								if ("排队中".equals(t.status)) { task = t; break; }
							}
						}
						if (task == null) {
							synchronized (TranslateTaskManager.class) { working = false; }
							notifyChanged();
							return;
						}
						final Task cur = task;
						cur.status = "转换中";
						notifyChanged();
						try {
							TranslatedImages.purgeExpired(app);
							cur.done = 0;
							cur.total = cur.src.size();
							TranslateHelper.translateAll(app, cur.src, cur.outDir, new TranslateHelper.Progress() {
								@Override public void onPage(int index, int total, String name) {
									cur.done = index + 1;
									cur.total = total;
									cur.currentName = name;
									notifyChanged();
								}
							});
							cur.status = "完成";
							TranslatedImages.touch(cur.outDir);
							TranslatedImages.packageZip(app, cur.outDir, cur.outDir.getName());
						} catch (Throwable t) {
							cur.status = "失败";
						}
						notifyChanged();
					}
				}
			}, "translate-worker");
			worker.start();
		}
	}
}
