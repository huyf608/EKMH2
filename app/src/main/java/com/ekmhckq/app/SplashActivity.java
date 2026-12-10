package com.ekmhckq.app;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

/**
 * 开屏页：居中图标 + 标题 + 三行小字，1.5 秒后进入主页。
 *
 * 使用说明按「版本号」判断是否显示：升级后第一次打开会重新出现，
 * 同一版本看过一次就不再打扰。
 */
public class SplashActivity extends Activity {

	private static final long DELAY_MS = 1500L;

	private final Handler handler = new Handler(Looper.getMainLooper());
	private final Runnable go = new Runnable() {
		@Override
		public void run() {
			if (isFinishing()) return;
			Class<?> next = shouldShowGuide() ? GuideActivity.class : MainActivity.class;
			startActivity(new Intent(SplashActivity.this, next));
			// 开屏淡出、目标页面淡入，同时进行
			overridePendingTransition(R.anim.splash_fade_in, R.anim.splash_fade_out);
			finish();
		}
	};

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		// 碎片聚拢动画；结束后稍作停留再进入
		SplashView splash = new SplashView(this);
		splash.setOnDone(new SplashView.OnDone() {
			@Override
			public void onDone() {
				handler.postDelayed(go, 350);
			}
		});
		setContentView(splash);
		UiTheme.applySystemBars(this);
		splash.post(new Runnable() {
			@Override
			public void run() {
				splash.start();
			}
		});
	}

	/**
	 * 当前 versionCode 比上次看过说明的版本新，就显示一次。
	 * 老版本只写过 guide_shown（没有 guide_version），这里会按 0 处理，
	 * 所以升级到带视频的版本后一定会重新显示。
	 */
	private boolean shouldShowGuide() {
		try {
			int version = getPackageManager()
					.getPackageInfo(getPackageName(), 0).versionCode;
			int shown = getSharedPreferences(GuideActivity.PREF, 0)
					.getInt(GuideActivity.KEY_VERSION, 0);
			return shown < version;
		} catch (Exception e) {
			// 拿不到版本号时退回旧逻辑
			return !getSharedPreferences(GuideActivity.PREF, 0)
					.getBoolean(GuideActivity.KEY_SHOWN, false);
		}
	}

	@Override
	protected void onDestroy() {
		handler.removeCallbacks(go);
		super.onDestroy();
	}
}
