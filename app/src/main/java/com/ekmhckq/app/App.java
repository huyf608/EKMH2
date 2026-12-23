package com.ekmhckq.app;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;

/** 全局 Application：每个界面 resumed 时应用 mod 的文字替换（texts） */
public class App extends Application {

	private final java.util.WeakHashMap<Activity, Boolean> scriptedCreate =
			new java.util.WeakHashMap<Activity, Boolean>();

	@Override
	public void onCreate() {
		super.onCreate();
		try { ModScripts.runService(this, "app", null, 0); } catch (Throwable ignored) { }
		registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks() {
			@Override public void onActivityCreated(Activity a, Bundle b) { }
			@Override public void onActivityStarted(Activity a) { }
			@Override public void onActivityResumed(Activity a) {
				UiText.apply(a);
				try {
					// create 脚本必须等视图建立后再跑（onActivityCreated 时 setContentView 还没执行）
					if (!scriptedCreate.containsKey(a)) {
						scriptedCreate.put(a, Boolean.TRUE);
						ModScripts.run(a, "create");
					}
					ModScripts.run(a, "resume");
				} catch (Throwable ignored) { }
			}
			@Override public void onActivityPaused(Activity a) {
				try { ModScripts.run(a, "pause"); } catch (Throwable ignored) { }
			}
			@Override public void onActivityStopped(Activity a) { }
			@Override public void onActivitySaveInstanceState(Activity a, Bundle b) { }
			@Override public void onActivityDestroyed(Activity a) {
				try { scriptedCreate.remove(a); } catch (Throwable ignored) { }
				try { ModScripts.run(a, "destroy"); } catch (Throwable ignored) { }
			}
		});
	}
}
