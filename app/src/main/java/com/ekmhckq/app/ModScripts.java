package com.ekmhckq.app;

import android.app.Activity;

/** mod 脚本引擎（Rhino JS）：执行启用 mod 里的 .js / "script" 字段，可调用任意 Java / Android API */
public class ModScripts {

	private static final String HELPERS =
			"function toast(s){try{android.widget.Toast.makeText(activity,String(s),0).show();}catch(e){}}\n"
			+ "function log(s){try{android.util.Log.d('ModScript',String(s));}catch(e){}}\n"
			+ "function prefSet(k,v){try{var e=activity.getSharedPreferences('ekmhckq',0).edit();"
			+ "if(typeof v==='boolean')e.putBoolean(k,v);else if(typeof v==='number')e.putInt(k,v);"
			+ "else e.putString(k,String(v));e.apply();}catch(e){}}\n"
			+ "function prefGet(k){try{return activity.getSharedPreferences('ekmhckq',0).getAll().get(k);}catch(e){return null;}}\n"
			+ "function prefRemove(k){try{activity.getSharedPreferences('ekmhckq',0).edit().remove(k).apply();}catch(e){}}\n"
			+ "function su(cmd){try{var p=new java.lang.ProcessBuilder('su','-c',String(cmd)).start();"
			+ "var r=new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream()));"
			+ "var s='',l;while((l=r.readLine())!=null)s+=l+'\\n';p.waitFor();return s;}catch(e){return '';}}\n"
			+ "function dp(v){try{return Math.round(v*activity.getResources().getDisplayMetrics().density);}catch(e){return v;}}\n";

	public static void run(Activity a) {
		if (a == null) return;
		try {
			java.util.List<PatchManager.Script> scripts = PatchManager.scripts(a);
			if (scripts == null || scripts.isEmpty()) return;
			for (PatchManager.Script s : scripts) {
				if (s == null || s.code == null || s.code.isEmpty()) continue;
				try {
					eval(a, s);
				} catch (Throwable t) {
					TranslateHelper.log("mod script error[" + s.name + "]: " + t);
				}
			}
		} catch (Throwable t) {
			TranslateHelper.log("ModScripts.run: " + t);
		}
	}

	private static void eval(Activity a, PatchManager.Script s) {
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
			org.mozilla.javascript.ScriptableObject.putProperty(scope, "activity",
					org.mozilla.javascript.Context.javaToJS(a, scope));
			org.mozilla.javascript.ScriptableObject.putProperty(scope, "app",
					org.mozilla.javascript.Context.javaToJS(a.getApplicationContext(), scope));
			org.mozilla.javascript.ScriptableObject.putProperty(scope, "modName", s.name);
			cx.evaluateString(scope, HELPERS, "mod-helpers", 1, null);
			cx.evaluateString(scope, s.code, s.name == null ? "mod" : s.name, 1, null);
		} finally {
			org.mozilla.javascript.Context.exit();
		}
	}
}
