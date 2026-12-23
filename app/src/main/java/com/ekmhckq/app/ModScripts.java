package com.ekmhckq.app;

import android.app.Activity;
import android.content.Context;

/** mod 脚本引擎（Rhino JS）：按事件执行启用 mod 的脚本，可调用任意 Java / Android API */
public class ModScripts {

	private static final String HELPERS =
			"var CTX = (typeof ctx === 'undefined' || ctx == null) ? app : ctx;\n"
			+ "function toast(s){try{android.widget.Toast.makeText(CTX,String(s),0).show();}catch(e){}}\n"
			+ "function log(s){try{android.util.Log.d('ModScript',String(s));}catch(e){}}\n"
			+ "function prefSet(k,v){try{var e=CTX.getSharedPreferences('ekmhckq',0).edit();"
			+ "if(typeof v==='boolean')e.putBoolean(k,v);else if(typeof v==='number')e.putInt(k,v);"
			+ "else e.putString(k,String(v));e.apply();}catch(e){}}\n"
			+ "function prefGet(k){try{return CTX.getSharedPreferences('ekmhckq',0).getAll().get(k);}catch(e){return null;}}\n"
			+ "function prefRemove(k){try{CTX.getSharedPreferences('ekmhckq',0).edit().remove(k).apply();}catch(e){}}\n"
			+ "function su(cmd){try{var p=new java.lang.ProcessBuilder('su','-c',String(cmd)).start();"
			+ "var r=new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream()));"
			+ "var s='',l;while((l=r.readLine())!=null)s+=l+'\\n';p.waitFor();return s;}catch(e){return '';}}\n"
			+ "function dp(v){try{return Math.round(v*CTX.getResources().getDisplayMetrics().density);}catch(e){return v;}}\n";

	/** Activity 事件：create / resume / pause / destroy */
	public static void run(Activity a, String event) {
		if (a == null) return;
		exec(a, a.getApplicationContext(), event, null, 0, a);
	}

	/** 服务/全局事件：app / service_connected / event / trigger / overlay */
	public static void runService(Context ctx, String event, String pkg, long dur) {
		if (ctx == null) return;
		exec(ctx, ctx.getApplicationContext(), event, pkg, dur, null);
	}

	private static void exec(Context ctx, Context app, String event, String pkg, long dur, Activity activity) {
		try {
			java.util.List<PatchManager.Script> scripts = PatchManager.scripts(ctx, event);
			if (scripts == null || scripts.isEmpty()) return;
			for (PatchManager.Script s : scripts) {
				if (s == null || s.code == null || s.code.isEmpty()) continue;
				try {
					eval(ctx, app, activity, event, pkg, dur, s);
				} catch (Throwable t) {
					TranslateHelper.log("mod script error[" + s.name + "@" + event + "]: " + t);
				}
			}
		} catch (Throwable t) {
			TranslateHelper.log("ModScripts.exec(" + event + "): " + t);
		}
	}

	private static void eval(Context ctx, Context app, Activity activity, String event,
							 String pkg, long dur, PatchManager.Script s) {
		org.mozilla.javascript.Context cx = org.mozilla.javascript.Context.enter();
		try {
			cx.setOptimizationLevel(-1);   // Android 上解释执行
			cx.setLanguageVersion(org.mozilla.javascript.Context.VERSION_ES6);
			cx.setClassShutter(new org.mozilla.javascript.ClassShutter() {
				@Override public boolean visibleToScripts(String fullClassName) {
					return true;   // 允许脚本访问任意 Java/Android 类
				}
			});
			org.mozilla.javascript.Scriptable scope = cx.initStandardObjects();
			org.mozilla.javascript.ScriptableObject.putProperty(scope, "ctx",
					org.mozilla.javascript.Context.javaToJS(ctx, scope));
			org.mozilla.javascript.ScriptableObject.putProperty(scope, "app",
					org.mozilla.javascript.Context.javaToJS(app, scope));
			org.mozilla.javascript.ScriptableObject.putProperty(scope, "activity",
					activity == null ? null : org.mozilla.javascript.Context.javaToJS(activity, scope));
			org.mozilla.javascript.ScriptableObject.putProperty(scope, "modName", s.name);
			org.mozilla.javascript.ScriptableObject.putProperty(scope, "event", event);
			org.mozilla.javascript.ScriptableObject.putProperty(scope, "pkg", pkg);
			org.mozilla.javascript.ScriptableObject.putProperty(scope, "duration", dur);
			cx.evaluateString(scope, HELPERS, "mod-helpers", 1, null);
			cx.evaluateString(scope, s.code, s.name == null ? "mod" : s.name, 1, null);
		} finally {
			org.mozilla.javascript.Context.exit();
		}
	}
}
