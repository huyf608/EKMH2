package com.ekmhckq.app;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.Settings;

/** 系统目录（所有文件访问）权限：只在真正要读取外部目录时才弹申请 */
public final class StoragePerm {

	private StoragePerm() { }

	public static boolean granted(Context c) {
		try {
			return Build.VERSION.SDK_INT < 30 || Environment.isExternalStorageManager();
		} catch (Throwable t) {
			return true;
		}
	}

	/** 已授权直接执行 ready；否则弹「去设置」说明框 */
	public static void ensure(final Activity a, String reason, final Runnable ready) {
		if (a == null) return;
		if (granted(a)) {
			if (ready != null) ready.run();
			return;
		}
		UiDialog.confirm(a, "需要文件访问权限",
				"当前操作需要读取系统目录文件（" + reason + "）。\n\n点「去设置」后，请选择「允许管理所有文件」。",
				"去设置", "取消", new Runnable() {
					@Override public void run() { openSettings(a); }
				});
	}

	public static void openSettings(Activity a) {
		try {
			a.startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
					Uri.parse("package:" + a.getPackageName())));
		} catch (Throwable t) {
			try {
				a.startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
			} catch (Throwable ignored) { }
		}
	}
}
