package com.ekmhckq.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 更好的启动动画（内嵌自「马达触发器」）：进入指定 App 时触发振动 + 边缘红晕动画 */
public class MotorActivity extends Activity {

	private EditText etPkg, etDur;
	private LinearLayout listBox;
	private TextView status;
	private Button rootBtn;

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		// 跟随界面风格
		String uiStyle = getSharedPreferences("ekmhckq", 0).getString("ui_style", "default");
		int themeMode = getSharedPreferences("ekmhckq", 0).getInt("theme_mode", 0);
		if (themeMode == 1) setTheme(R.style.Theme_Miuix);
		else if (themeMode == 2) setTheme(R.style.Theme_MyApplication);
		else if ("miuix".equals(uiStyle)) setTheme(R.style.Theme_Miuix);
		else if ("material".equals(uiStyle)) setTheme(R.style.Theme_MaterialDesign);
		super.onCreate(savedInstanceState);
		setContentView(R.layout.activity_motor);

		int bg = UiTheme.bg(this);
		int text = UiTheme.text(this);
		int sub = UiTheme.sub(this);
		findViewById(R.id.motor_root).setBackgroundColor(bg);
		((TextView) findViewById(R.id.motor_title)).setTextColor(text);
		((TextView) findViewById(R.id.motor_desc)).setTextColor(sub);
		((TextView) findViewById(R.id.motor_pkg_label)).setTextColor(text);
		((TextView) findViewById(R.id.motor_dur_label)).setTextColor(text);
		((TextView) findViewById(R.id.motor_list_title)).setTextColor(text);
		findViewById(R.id.motor_card).setBackground(UiTheme.card(this));

		etPkg = (EditText) findViewById(R.id.motor_pkg);
		etDur = (EditText) findViewById(R.id.motor_dur);
		etPkg.setTextColor(text);
		etPkg.setHintTextColor(sub);
		etDur.setTextColor(text);
		etDur.setHintTextColor(sub);

		listBox = (LinearLayout) findViewById(R.id.motor_list);
		status = (TextView) findViewById(R.id.motor_status);
		status.setTextColor(sub);
		rootBtn = (Button) findViewById(R.id.motor_root_btn);
		rootBtn.setTextColor(UiTheme.buttonText(this));
		rootBtn.setBackground(UiTheme.button(this));

		styleButton(findViewById(R.id.motor_pick));
		styleButton(findViewById(R.id.motor_add));
		styleButton(findViewById(R.id.motor_test));
		styleButton(findViewById(R.id.motor_access));

		findViewById(R.id.motor_pick).setOnClickListener(new View.OnClickListener() {
			@Override public void onClick(View v) { pickApp(); }
		});
		findViewById(R.id.motor_add).setOnClickListener(new View.OnClickListener() {
			@Override public void onClick(View v) { addTarget(); }
		});
		findViewById(R.id.motor_test).setOnClickListener(new View.OnClickListener() {
			@Override public void onClick(View v) { testGlow(); }
		});
		findViewById(R.id.motor_access).setOnClickListener(new View.OnClickListener() {
			@Override public void onClick(View v) {
				try {
					startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
				} catch (Throwable t) {
					toast("无法打开无障碍设置");
				}
			}
		});
		rootBtn.setOnClickListener(new View.OnClickListener() {
			@Override public void onClick(View v) { toggleRoot(); }
		});
		status.setOnClickListener(new View.OnClickListener() {
			@Override public void onClick(View v) {
				if (isAccessibilityEnabled() && !MotorAccessibilityService.connected) showFixDialog();
			}
		});

		refreshList();
		UiTheme.applySystemBars(this);
	}

	private void styleButton(View v) {
		if (v instanceof Button) {
			Button b = (Button) v;
			b.setTextColor(UiTheme.buttonText(this));
			b.setBackground(UiTheme.button(this));
		}
	}

	@Override
	protected void onResume() {
		super.onResume();
		refreshStatus();
	}

	private void toast(String s) {
		Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
	}

	private boolean isAccessibilityEnabled() {
		try {
			String svc = getPackageName() + "/" + MotorAccessibilityService.class.getName();
			String shortSvc = getPackageName() + "/.MotorAccessibilityService";
			String en = Settings.Secure.getString(getContentResolver(),
					Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
			if (en == null) return false;
			for (String s : en.split(":")) {
				if (s.equals(svc) || s.equals(shortSvc)) return true;
			}
			return en.contains(svc) || en.contains(shortSvc);
		} catch (Throwable t) {
			return false;
		}
	}

	private void refreshStatus() {
		boolean on = isAccessibilityEnabled();
		boolean connected = MotorAccessibilityService.connected;
		boolean root = MotorRootHelper.isRoot(this);
		boolean rootMode = MotorRootHelper.isRootMode(this);
		StringBuilder sb = new StringBuilder();
		sb.append("无障碍服务：");
		if (!on) sb.append("未开启");
		else if (connected) sb.append("已开启");
		else sb.append("开关已打开，但底层服务未连接（空壳状态）—— 请去系统设置里关闭后重新开启");
		boolean overlay = false;
		try { overlay = Settings.canDrawOverlays(this); } catch (Throwable ignored) { }
		sb.append("\n悬浮窗权限：").append(overlay ? "已授权" : "未授权（测试按钮需要，无障碍服务触发不需要）");
		sb.append("\nRoot：").append(root ? "可用" : "不可用");
		sb.append("  |  Root 动画触发：").append(rootMode ? "开启" : "关闭");
		status.setText(sb.toString());
		if (!root) rootBtn.setVisibility(View.GONE);
		else rootBtn.setText(rootMode ? "关闭 Root 模式动画触发" : "Root 模式动画触发");
	}

	/** 无障碍空壳状态：提示“去修复”（对齐 v21 源码的提示） */
	private void showFixDialog() {
		final AlertDialog dlg = UiDialog.builder(this)
				.setTitle("⚠️ 权限无效")
				.setMessage("检测到无障碍开关已打开，但底层服务未连接（空壳状态）。\n\n请前往系统设置，将该服务【关闭】后重新【开启】！")
				.setPositiveButton("去修复", new DialogInterface.OnClickListener() {
					@Override public void onClick(DialogInterface d, int w) {
						if (MotorRootHelper.isRoot(MotorActivity.this)) {
							boolean ok = MotorRootHelper.fixAccessibility(MotorActivity.this);
							toast(ok ? "已尝试修复，请重新打开无障碍" : "修复失败");
						} else {
							try { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); }
							catch (Throwable t) { toast("无法打开无障碍设置"); }
						}
						refreshStatus();
					}
				})
				.setNegativeButton("取消", null)
				.create();
		UiDialog.show(dlg, this);
	}

	private void pickApp() {
		try {
			final PackageManager pm = getPackageManager();
			List<ApplicationInfo> apps = pm.getInstalledApplications(0);
			final List<String> pkgs = new ArrayList<String>();
			final List<String> names = new ArrayList<String>();
			for (ApplicationInfo ai : apps) {
				CharSequence label = ai.loadLabel(pm);
				pkgs.add(ai.packageName);
				names.add(label + "\n" + ai.packageName);
			}
			AlertDialog.Builder b = UiDialog.builder(this);
			b.setTitle("选择要监听的 App");
			b.setItems(names.toArray(new CharSequence[0]), new DialogInterface.OnClickListener() {
				@Override public void onClick(DialogInterface d, int which) {
					etPkg.setText(pkgs.get(which));
				}
			});
			b.setNegativeButton("取消", null);
			AlertDialog dlg = b.create();
			UiDialog.show(dlg, this);
		} catch (Throwable t) {
			toast("无法获取应用列表");
		}
	}

	private void addTarget() {
		String pkg = etPkg.getText().toString().trim();
		if (pkg.isEmpty()) { toast("请输入包名"); return; }
		long dur = 500;
		try { dur = Long.parseLong(etDur.getText().toString().trim()); } catch (Throwable ignored) { }
		if (dur <= 0) dur = 500;
		if (dur > 10000) dur = 10000;
		LinkedHashMap<String, Long> m = MotorTargets.load(this);
		m.put(pkg, dur);
		MotorTargets.save(this, m);
		if (MotorRootHelper.isRootMode(this)) MotorRootHelper.syncRootScripts(this);
		refreshList();
		toast("已添加到监听列表");
	}

	private void removeTarget(final String pkg) {
		final AlertDialog dlg = UiDialog.builder(this)
				.setTitle("删除确认")
				.setMessage("确定要移除对 " + pkg + " 的监听吗？")
				.setPositiveButton("删除", new DialogInterface.OnClickListener() {
					@Override public void onClick(DialogInterface d, int w) {
						LinkedHashMap<String, Long> m = MotorTargets.load(MotorActivity.this);
						m.remove(pkg);
						MotorTargets.save(MotorActivity.this, m);
						if (MotorRootHelper.isRootMode(MotorActivity.this)) MotorRootHelper.syncRootScripts(MotorActivity.this);
						refreshList();
					}
				})
				.setNegativeButton("取消", null)
				.create();
		UiDialog.show(dlg, this);
	}

	private void refreshList() {
		listBox.removeAllViews();
		Map<String, Long> m = MotorTargets.load(this);
		int text = UiTheme.text(this);
		int sub = UiTheme.sub(this);
		if (m.isEmpty()) {
			TextView tv = new TextView(this);
			tv.setText("（暂无，请先添加）");
			tv.setTextColor(sub);
			tv.setPadding(8, 8, 8, 8);
			listBox.addView(tv);
			return;
		}
		for (final Map.Entry<String, Long> e : m.entrySet()) {
			TextView tv = new TextView(this);
			tv.setText(e.getKey() + "   |   " + e.getValue() + " ms");
			tv.setTextColor(text);
			tv.setTextSize(14f);
			tv.setPadding(20, 20, 20, 20);
			tv.setBackground(UiTheme.card(this));
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
					LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
			lp.topMargin = 8;
			tv.setLayoutParams(lp);
			tv.setOnClickListener(new View.OnClickListener() {
				@Override public void onClick(View v) { removeTarget(e.getKey()); }
			});
			listBox.addView(tv);
		}
	}

	private void testGlow() {
		if (!Settings.canDrawOverlays(this)) {
			try {
				Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
						Uri.parse("package:" + getPackageName()));
				startActivity(i);
				toast("请授予悬浮窗权限后重试");
			} catch (Throwable t) {
				toast("请先授予悬浮窗权限");
			}
			return;
		}
		long dur = 800;
		MotorEdgeGlow.show(this, dur);
		try {
			Vibrator v = null;
			if (Build.VERSION.SDK_INT >= 31) {
				VibratorManager vm = (VibratorManager) getSystemService(VIBRATOR_MANAGER_SERVICE);
				if (vm != null) v = vm.getDefaultVibrator();
			}
			if (v == null) v = (Vibrator) getSystemService(VIBRATOR_SERVICE);
			if (v != null && v.hasVibrator()) {
				v.vibrate(VibrationEffect.createOneShot(dur, VibrationEffect.DEFAULT_AMPLITUDE));
			}
		} catch (Throwable ignored) { }
	}

	private void toggleRoot() {
		if (!MotorRootHelper.isRoot(this)) {
			toast("未获得 root");
			return;
		}
		if (!MotorRootHelper.isRootMode(this)) {
			MotorRootHelper.syncRootScripts(this);
			MotorRootHelper.enableAnimationAccessibility(this);
			MotorRootHelper.startRootDaemon(this);
			toast("Root 模式动画触发已开启");
		} else {
			MotorRootHelper.clearRootMarker(this);
			toast("Root 模式动画触发已关闭");
		}
		refreshStatus();
	}
}
