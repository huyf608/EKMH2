package com.ekmhckq.app;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.accessibility.AccessibilityManager;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/** 更好的启动动画（内嵌自「马达触发器」）：进入指定 App 时触发振动 + 边缘红晕动画 */
public class MotorActivity extends Activity {

	private EditText etPkg, etDur;
	private SeekBar strengthSeek;
	private TextView strengthValue;
	private int strengthVal = 255;
	private boolean maxVibDone = false;
	private android.os.Handler rainbowHandler;
	private int rainbowPhase = 0;
	private boolean rainbowRunning = false;
	private android.os.Handler authRainbowHandler;
	private int authRainbowPhase = 0;
	private boolean authRainbowRunning = false;
	private LinearLayout listBox;
	private TextView status;
	private Button rootBtn, accessBtn;
	private Switch switchEnabled;

	static class AppInfo {
		final String name;
		final String pkg;
		final Drawable icon;

		AppInfo(String n, String p, Drawable i) {
			name = n;
			pkg = p;
			icon = i;
		}
	}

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
		strengthSeek = (SeekBar) findViewById(R.id.motor_strength_seek);
		strengthValue = (TextView) findViewById(R.id.motor_strength_value);
		initStrengthSlider();
		((TextView) findViewById(R.id.motor_strength_label)).setTextColor(text);

		listBox = (LinearLayout) findViewById(R.id.motor_list);
		status = (TextView) findViewById(R.id.motor_status);
		status.setTextColor(sub);
		rootBtn = (Button) findViewById(R.id.motor_root_btn);
		rootBtn.setTextColor(UiTheme.buttonText(this));
		rootBtn.setBackground(UiTheme.button(this));
		accessBtn = (Button) findViewById(R.id.motor_access);
		styleButton(accessBtn);

		styleButton(findViewById(R.id.motor_pick));
		styleButton(findViewById(R.id.motor_add));
		styleButton(findViewById(R.id.motor_test));
		styleButton(findViewById(R.id.motor_test_vibrate));

		findViewById(R.id.motor_pick).setOnClickListener(new View.OnClickListener() {
			@Override public void onClick(View v) { pickApp(); }
		});
		findViewById(R.id.motor_add).setOnClickListener(new View.OnClickListener() {
			@Override public void onClick(View v) { addTargets(); }
		});
		findViewById(R.id.motor_test).setOnClickListener(new View.OnClickListener() {
			@Override public void onClick(View v) { testGlow(); }
		});
		findViewById(R.id.motor_test_vibrate).setOnClickListener(new View.OnClickListener() {
			@Override public void onClick(View v) { testVibrate(); }
		});
		accessBtn.setOnClickListener(new View.OnClickListener() {
			@Override public void onClick(View v) {
				try {
					startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
				} catch (Throwable t) {
					toast("无法打开设置");
				}
			}
		});
		rootBtn.setOnClickListener(new View.OnClickListener() {
			@Override public void onClick(View v) { requestAuthorization(); }
		});
		// 触发功能总开关（root / 无障碍 共用）
		findViewById(R.id.motor_switch_row).setBackground(UiTheme.card(this));
		((TextView) findViewById(R.id.tv_motor_enabled)).setTextColor(text);
		switchEnabled = (Switch) findViewById(R.id.motor_enabled_switch);
		// 触发功能全局总开关默认关闭（升级后一次性迁移为关闭）
		try {
			android.content.SharedPreferences p0 = getSharedPreferences("ekmhckq", 0);
			if (!p0.getBoolean("motor_gate_v2", false)) {
				p0.edit().putBoolean("motor_enabled", false).putBoolean("motor_gate_v2", true).apply();
				MotorRootHelper.syncEnabledFlag(this);
			}
		} catch (Throwable ignored) { }
		switchEnabled.setChecked(MotorRootHelper.isTriggerEnabled(this));
		applyTriggerGate();
		switchEnabled.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
			@Override public void onCheckedChanged(CompoundButton b, boolean checked) {
				getSharedPreferences("ekmhckq", 0).edit().putBoolean("motor_enabled", checked).apply();
				MotorRootHelper.syncEnabledFlag(MotorActivity.this);
				if (checked) {
					// 开启：恢复触发（之前是 root 模式则重启守护；否则有 root 静默开无障碍 / 无 root 显示按钮）
					toast("触发功能已开启：动画与震动正常加载");
					refreshStatus();
					playModeSwitchAnim();
					resumeAfterStop();
				} else {
					// 关闭 = 原「一键停止」：停 root 守护 / 停悬浮窗服务 / 移除无障碍
					MotorRootHelper.stopAll(MotorActivity.this);
					toast("触发功能已关闭：已停止 Root 守护 / 动画 / 无障碍");
					refreshStatus();
				}
				applyTriggerGate();
			}
		});
		// 模式切换震动动画 开关
		findViewById(R.id.motor_modeswitch_row).setBackground(UiTheme.card(this));
		((TextView) findViewById(R.id.tv_motor_modeswitch)).setTextColor(text);
		Switch swMode = (Switch) findViewById(R.id.motor_modeswitch_switch);
		swMode.setChecked(getSharedPreferences("ekmhckq", 0).getBoolean("motor_mode_switch_anim", true));
		swMode.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
			@Override public void onCheckedChanged(CompoundButton b, boolean checked) {
				getSharedPreferences("ekmhckq", 0).edit().putBoolean("motor_mode_switch_anim", checked).apply();
				toast(checked ? "模式切换震动动画：开启" : "模式切换震动动画：关闭");
			}
		});
		status.setOnClickListener(new View.OnClickListener() {
			@Override public void onClick(View v) {
				if (isAccessibilityEnabled() && !MotorAccessibilityService.connected) showFixDialog();
			}
		});

		refreshList();
		UiTheme.applySystemBars(this);
	}

	@Override
	protected void onPause() {
		super.onPause();
		rainbowRunning = false;
		if (rainbowHandler != null) rainbowHandler.removeCallbacks(rainbowRun);
		stopAuthRainbow();
	}

	/** 已授权按钮动态彩色 */
	private void startAuthRainbow() {
		if (rootBtn == null) return;
		if (authRainbowHandler == null) authRainbowHandler = new android.os.Handler(android.os.Looper.getMainLooper());
		if (!authRainbowRunning) {
			authRainbowRunning = true;
			authRainbowHandler.post(authRainbowRun);
		}
	}

	private void stopAuthRainbow() {
		authRainbowRunning = false;
		if (authRainbowHandler != null) authRainbowHandler.removeCallbacks(authRainbowRun);
		if (rootBtn != null) {
			rootBtn.getPaint().setShader(null);
			rootBtn.invalidate();
		}
	}

	private final Runnable authRainbowRun = new Runnable() {
		@Override public void run() {
			if (!authRainbowRunning || rootBtn == null) return;
			authRainbowPhase += 10;
			if (authRainbowPhase > 300) authRainbowPhase = 0;
			rootBtn.getPaint().setShader(new android.graphics.LinearGradient(
					authRainbowPhase - 150, 0, authRainbowPhase, 0,
					new int[]{0xFFFF1744, 0xFFFF9100, 0xFFFFEA00, 0xFF00E676, 0xFF00B0FF, 0xFFD500F9, 0xFFFF1744},
					null, android.graphics.Shader.TileMode.MIRROR));
			rootBtn.invalidate();
			if (authRainbowHandler != null) authRainbowHandler.postDelayed(this, 40);
		}
	};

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
		MotorRootHelper.syncEnabledFlag(this);
		try {
			if (MotorRootHelper.isRootMode(this) && !MotorRootHelper.isRoot(this)) {
				MotorRootHelper.clearRootMarker(this);
			}
		} catch (Throwable ignored) { }
		refreshStatus();
		applyTriggerGate();
		if (strengthVal >= 255) updateStrengthDisplay(strengthVal);
		try {
			if (ShizukuHelper.isAvailable() && !ShizukuHelper.hasPermission()) {
				ShizukuHelper.requestPermission(ShizukuHelper.REQ_CODE);
			}
		} catch (Throwable ignored) { }
		checkAndActivateRootMode();
	}

	private void toast(String s) {
		Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
	}

	private boolean isAccessibilityEnabled() {
		try {
			AccessibilityManager am = (AccessibilityManager) getSystemService(ACCESSIBILITY_SERVICE);
			if (am == null) return false;
			for (android.accessibilityservice.AccessibilityServiceInfo si
					: am.getEnabledAccessibilityServiceList(android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK)) {
				android.content.pm.ResolveInfo ri = si.getResolveInfo();
				if (ri == null || ri.serviceInfo == null) continue;
				String pn = ri.serviceInfo.packageName;
				String cn = ri.serviceInfo.name;
				if (pn.equals(getPackageName()) && cn.equals(MotorAccessibilityService.class.getName())) return true;
			}
		} catch (Throwable t) { }
		return false;
	}

	/** 触发功能全局总开关：关闭时下方全部灰化、不可更改；并显示当前权限来源 */
	private void applyTriggerGate() {
		boolean on = MotorRootHelper.isTriggerEnabled(this);
		int[] ids = { R.id.motor_modeswitch_row, R.id.motor_pkg, R.id.motor_dur,
				R.id.motor_strength_seek, R.id.motor_strength_value,
				R.id.motor_pick, R.id.motor_add, R.id.motor_test, R.id.motor_test_vibrate,
				R.id.motor_access };
		for (int id : ids) {
			View v = findViewById(id);
			if (v == null) continue;
			v.setEnabled(on);
			v.setAlpha(on ? 1f : 0.35f);
		}
		View swMode = findViewById(R.id.motor_modeswitch_switch);
		if (swMode != null) {
			swMode.setEnabled(on);
			swMode.setAlpha(on ? 1f : 0.35f);
		}
		if (listBox != null) {
			listBox.setEnabled(on);
			listBox.setAlpha(on ? 1f : 0.35f);
		}
		if (rootBtn != null) {
			boolean authorized = MotorRootHelper.isRoot(this)
					|| (ShizukuHelper.isAvailable() && ShizukuHelper.hasPermission());
			rootBtn.setEnabled(on && !authorized);
			rootBtn.setAlpha(authorized ? 1f : (on ? 1f : 0.35f));
		}
		refreshList();
	}

	private void refreshStatus() {
		boolean on = isAccessibilityEnabled();
		boolean connected = MotorAccessibilityService.connected;
		boolean root = MotorRootHelper.isRoot(this);
		boolean rootMode = MotorRootHelper.isRootMode(this);
		boolean overlay = false;
		try { overlay = Settings.canDrawOverlays(this); } catch (Throwable ignored) { }
		StringBuilder sb = new StringBuilder();
		sb.append("无障碍服务：");
		if (!on) sb.append("未开启");
		else if (connected) sb.append("已开启");
		else sb.append("开关已打开，但底层服务未连接（空壳状态）—— 请去系统设置里关闭后重新开启");
		sb.append("\n悬浮窗权限：").append(overlay ? "已授权" : "未授权（测试按钮需要，无障碍服务触发不需要）");
		sb.append("\n触发功能：").append(MotorRootHelper.isTriggerEnabled(this) ? "开启（动画/震动正常加载）" : "关闭（动画/震动拒绝加载）");
		int amp = MotorRootHelper.getAmplitude(this);
		sb.append("\n震动强度：").append(amp < 0 ? "系统默认" : String.valueOf(amp));
		sb.append("\n权限状态：").append(MotorRootHelper.permissionSource(this));
		sb.append("\nRoot：").append(root ? "可用" : "不可用");
		sb.append("  |  Root 动画触发：").append(rootMode ? "开启" : "关闭");
		status.setText(sb.toString());
		// 授权按钮：已授权显示「已授权」，否则「申请授权」
		if (rootBtn != null) {
			boolean authorized = root || (ShizukuHelper.isAvailable() && ShizukuHelper.hasPermission());
			rootBtn.setVisibility(View.VISIBLE);
			rootBtn.setText(authorized ? "已授权" : "申请授权");
			if (authorized) startAuthRainbow(); else stopAuthRainbow();
		}
	}

	/** 权限自动激活：root 可用则启用 root 模式（无提示）；Shizuku adb/root 可自动开启无障碍；否则提示手动开启 */
	private void checkAndActivateRootMode() {
		new Thread(new Runnable() {
			@Override public void run() {
				final boolean realRoot = MotorRootHelper.isRoot(MotorActivity.this);
				final boolean shiz = ShizukuHelper.isAvailable() && ShizukuHelper.hasPermission();
				if (realRoot && MotorRootHelper.isTriggerEnabled(MotorActivity.this)) {
					MotorRootHelper.syncRootScripts(MotorActivity.this);
					MotorRootHelper.enableAnimationAccessibility(MotorActivity.this);
					MotorRootHelper.startRootDaemon(MotorActivity.this);
					getSharedPreferences("ekmhckq", 0).edit().putBoolean("motor_root_mode_on", true).apply();
				}
				final boolean hasShell = realRoot || shiz;
				runOnUiThread(new Runnable() {
					@Override public void run() {
						if (hasShell) {
							accessBtn.setVisibility(View.GONE);
							silentEnableAccessibility();
						} else {
							checkNormalAccessibilityStatus();
						}
					}
				});
			}
		}).start();
	}

	private void silentEnableAccessibility() {
		new Thread(new Runnable() {
			@Override public void run() {
				try {
					MotorRootHelper.enableAccessibilityByShell(MotorActivity.this);
					int retry = 0;
					while (!MotorAccessibilityService.connected && retry < 10) {
						Thread.sleep(300);
						retry++;
					}
					final boolean ok = MotorAccessibilityService.connected;
					runOnUiThread(new Runnable() {
						@Override public void run() {
							if (!ok) {
								toast("权限已申请，但系统未响应，请手动开启一次无障碍");
								accessBtn.setVisibility(View.VISIBLE);
							}
							refreshStatus();
						}
					});
				} catch (Throwable t) {
					runOnUiThread(new Runnable() {
						@Override public void run() {
							toast("Root 命令执行失败");
							accessBtn.setVisibility(View.VISIBLE);
						}
					});
				}
			}
		}).start();
	}

	private void checkNormalAccessibilityStatus() {
		boolean enabled = isAccessibilityEnabled();
		if (enabled && MotorAccessibilityService.connected) {
			accessBtn.setVisibility(View.GONE);
		} else {
			accessBtn.setVisibility(View.VISIBLE);
		}
	}

	/** 无障碍空壳状态：提示“去修复”（对齐 v21 源码的提示） */
	private void showFixDialog() {
		UiDialog.confirm(this, "⚠️ 权限无效",
				"检测到无障碍开关已打开，但底层服务未连接（空壳状态）。\n\n请前往系统设置，将该服务【关闭】后重新【开启】！",
				"去修复", "取消", new Runnable() {
					@Override public void run() {
						if (MotorRootHelper.isRoot(MotorActivity.this)) {
							boolean ok = MotorRootHelper.fixAccessibility(MotorActivity.this);
							toast(ok ? "已尝试修复，请重新打开无障碍" : "修复失败");
						} else {
							try { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); }
							catch (Throwable t) { toast("无法打开设置"); }
						}
						refreshStatus();
					}
				});
	}

	/** 选择要监听的 App：图标 + 搜索 + 多选 + 计数 + 确认（对齐 MainActivity.kt） */
	private void pickApp() {
		if (!MotorRootHelper.isTriggerEnabled(this)) {
			toast("触发功能已关闭，请先开启总开关");
			return;
		}
		try {
			int userApps = 0;
			for (ApplicationInfo ai : getPackageManager().getInstalledApplications(0)) {
				if ((ai.flags & ApplicationInfo.FLAG_SYSTEM) == 0) userApps++;
			}
			if (userApps < 5) {
				UiDialog.confirm(this, "⚠️ 缺少应用列表权限",
						"当前仅检测到极少数应用。请前往系统设置，允许本应用“获取应用列表”的权限。",
						"去设置", "仍然尝试", new Runnable() {
							@Override public void run() {
								try {
									Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
									intent.setData(Uri.parse("package:" + getPackageName()));
									startActivity(intent);
								} catch (Throwable ignored) { }
							}
						}, new Runnable() {
							@Override public void run() { showAppListDialog(); }
						});
			} else {
				showAppListDialog();
			}
		} catch (Throwable t) {
			toast("无法获取应用列表");
		}
	}

	private void showAppListDialog() {
		final android.app.Dialog dlg = new android.app.Dialog(this);
		dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
		final View v = getLayoutInflater().inflate(R.layout.dialog_select_app, null);
		v.setBackground(UiTheme.card(this));
		dlg.setContentView(v);

		final EditText etSearch = (EditText) v.findViewById(R.id.etSearch);
		final TextView tvCount = (TextView) v.findViewById(R.id.tvCountInfo);
		final TextView tvTitle = (TextView) v.findViewById(R.id.tvSelTitle);
		final ListView lv = (ListView) v.findViewById(R.id.lvApps);
		final ProgressBar pbLoading = (ProgressBar) v.findViewById(R.id.pbLoading);
		final TextView btnConfirm = (TextView) v.findViewById(R.id.btnConfirm);
		final TextView btnCancel = (TextView) v.findViewById(R.id.btnCancel);

		int text = UiTheme.text(this);
		int sub = UiTheme.sub(this);
		etSearch.setTextColor(text);
		etSearch.setHintTextColor(sub);
		tvCount.setTextColor(sub);
		tvTitle.setTextColor(text);
		btnConfirm.setTextColor(UiTheme.accent(this));
		btnCancel.setTextColor(sub);
		try {
			pbLoading.getIndeterminateDrawable().setColorFilter(
					UiTheme.accent(this), android.graphics.PorterDuff.Mode.SRC_IN);
		} catch (Throwable ignored) { }
		tvCount.setText("加载中…");

		final List<AppInfo> allApps = new ArrayList<AppInfo>();
		final List<AppInfo> filteredApps = new ArrayList<AppInfo>();
		final LinkedHashSet<String> selectedPkgs = new LinkedHashSet<String>();

		btnCancel.setOnClickListener(new View.OnClickListener() {
			@Override public void onClick(View x) { dlg.dismiss(); }
		});

		new Thread(new Runnable() {
			@Override public void run() {
				try {
					PackageManager pm = getPackageManager();
					for (ApplicationInfo pkg : pm.getInstalledApplications(0)) {
						if (pkg.packageName.equals(getPackageName())) continue;
						Drawable ic = null;
						try { ic = pkg.loadIcon(pm); } catch (Throwable ignored) { }
						allApps.add(new AppInfo(String.valueOf(pkg.loadLabel(pm)), pkg.packageName, ic));
					}
					Collections.sort(allApps, new Comparator<AppInfo>() {
						@Override public int compare(AppInfo a, AppInfo b) {
							return a.name.compareToIgnoreCase(b.name);
						}
					});
					filteredApps.addAll(allApps);
				} catch (Throwable ignored) { }

				runOnUiThread(new Runnable() {
					@Override public void run() {
						pbLoading.setVisibility(View.GONE);
						lv.setVisibility(View.VISIBLE);
						final BaseAdapter adapter = new BaseAdapter() {
							@Override public int getCount() { return filteredApps.size(); }
							@Override public Object getItem(int pos) { return filteredApps.get(pos); }
							@Override public long getItemId(int pos) { return pos; }
							@Override public View getView(int pos, View convert, ViewGroup parent) {
								View row = convert != null ? convert
										: getLayoutInflater().inflate(R.layout.item_select_app, parent, false);
								AppInfo app = filteredApps.get(pos);
								ImageView iv = (ImageView) row.findViewById(R.id.ivIcon);
								if (app.icon != null) iv.setImageDrawable(app.icon);
								TextView nm = (TextView) row.findViewById(R.id.tvAppName);
								nm.setText(app.name);
								nm.setTextColor(UiTheme.text(MotorActivity.this));
								TextView pk = (TextView) row.findViewById(R.id.tvPkgInfo);
								pk.setText(app.pkg);
								pk.setTextColor(UiTheme.sub(MotorActivity.this));
								CheckBox cb = (CheckBox) row.findViewById(R.id.cbSelect);
								cb.setChecked(selectedPkgs.contains(app.pkg));
								return row;
							}
						};
						lv.setAdapter(adapter);
						tvCount.setText("共 " + filteredApps.size() + " 个应用，已选 " + selectedPkgs.size() + " 个");

						etSearch.addTextChangedListener(new TextWatcher() {
							@Override public void beforeTextChanged(CharSequence s, int st, int c, int a) { }
							@Override public void onTextChanged(CharSequence s, int st, int b, int c) { }
							@Override public void afterTextChanged(Editable s) {
								String kw = s.toString().toLowerCase();
								filteredApps.clear();
								for (AppInfo ai : allApps) {
									if (ai.name.toLowerCase().contains(kw)
											|| ai.pkg.toLowerCase().contains(kw)) {
										filteredApps.add(ai);
									}
								}
								adapter.notifyDataSetChanged();
								tvCount.setText("共 " + filteredApps.size() + " 个应用，已选 " + selectedPkgs.size() + " 个");
							}
						});

						lv.setOnItemClickListener(new AdapterView.OnItemClickListener() {
							@Override public void onItemClick(AdapterView<?> p, View view, int pos, long id) {
								AppInfo ai = filteredApps.get(pos);
								if (selectedPkgs.contains(ai.pkg)) selectedPkgs.remove(ai.pkg);
								else selectedPkgs.add(ai.pkg);
								adapter.notifyDataSetChanged();
								tvCount.setText("共 " + filteredApps.size() + " 个应用，已选 " + selectedPkgs.size() + " 个");
							}
						});

						btnConfirm.setOnClickListener(new View.OnClickListener() {
							@Override public void onClick(View x) {
								if (selectedPkgs.isEmpty()) {
									toast("请至少选择一个应用");
									return;
								}
								StringBuilder sb = new StringBuilder();
								for (String p : selectedPkgs) {
									if (sb.length() > 0) sb.append(',');
									sb.append(p);
								}
								etPkg.setText(sb.toString());
								dlg.dismiss();
							}
						});
					}
				});
			}
		}).start();

		Window w = dlg.getWindow();
		if (w != null) {
			w.setBackgroundDrawable(new ColorDrawable(0));
			int width = (int) (getResources().getDisplayMetrics().widthPixels * 0.92f);
			int height = (int) (getResources().getDisplayMetrics().heightPixels * 0.8f);
			w.setLayout(width, height);
		}
		dlg.show();
	}

	/** 添加监听（支持逗号分隔多个包名 + 重复检测） */
	private void addTargets() {
		if (!MotorRootHelper.isTriggerEnabled(this)) {
			toast("触发功能已关闭，请先开启总开关");
			return;
		}
		String pkgInput = etPkg.getText().toString().trim();
		String durationStr = etDur.getText().toString().trim();
		if (pkgInput.isEmpty() || durationStr.isEmpty()) {
			toast("请输入包名和时长");
			return;
		}
		long dur;
		try { dur = Long.parseLong(durationStr); } catch (Throwable t) {
			toast("请输入包名和时长");
			return;
		}
		if (dur <= 0) dur = 500;
		if (dur > 10000) dur = 10000;
		// 震动强度（滑块当前值，与 APP、时长一起保存）
		int amp = strengthVal;
		if (amp > 255) amp = 255;
		if (amp < 0) amp = -1;
		LinkedHashMap<String, Long> m = MotorTargets.load(this);
		LinkedHashMap<String, Integer> amps = MotorTargets.loadAmps(this);
		int added = 0;
		for (String p : pkgInput.split(",")) {
			String clean = p.trim();
			if (clean.isEmpty()) continue;
			if (m.containsKey(clean)) continue;
			m.put(clean, dur);
			amps.put(clean, amp);
			added++;
		}
		if (added > 0) {
			MotorTargets.save(this, m);
			MotorTargets.saveAmps(this, amps);
			if (MotorRootHelper.isRootMode(this)) MotorRootHelper.syncRootScripts(this);
			etPkg.setText("");
			refreshList();
			toast("成功添加 " + added + " 个应用（时长 " + dur + "ms，强度 "
					+ (amp < 0 ? "默认" : String.valueOf(amp)) + "）");
		} else {
			toast("应用已在列表中");
		}
	}

	private void removeTarget(final String pkg) {
		if (!MotorRootHelper.isTriggerEnabled(this)) {
			toast("触发功能已关闭，请先开启总开关");
			return;
		}
		UiDialog.confirm(this, "删除确认",
				"确定要移除对 " + pkg + " 的监听吗？",
				"移除", "取消", new Runnable() {
					@Override public void run() {
						LinkedHashMap<String, Long> m = MotorTargets.load(MotorActivity.this);
						m.remove(pkg);
						MotorTargets.save(MotorActivity.this, m);
						LinkedHashMap<String, Integer> amps = MotorTargets.loadAmps(MotorActivity.this);
						amps.remove(pkg);
						MotorTargets.saveAmps(MotorActivity.this, amps);
						if (MotorRootHelper.isRootMode(MotorActivity.this)) MotorRootHelper.syncRootScripts(MotorActivity.this);
						refreshList();
						toast("已移除");
					}
				});
	}

	/** 已添加目标列表（图标 + 应用名 + 包名 + 时长，点击删除） */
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
		PackageManager pm = getPackageManager();
		for (final Map.Entry<String, Long> e : m.entrySet()) {
			View row = getLayoutInflater().inflate(R.layout.item_target_app, listBox, false);
			String pkg = e.getKey();
			ImageView iv = (ImageView) row.findViewById(R.id.ivIcon);
			TextView nm = (TextView) row.findViewById(R.id.tvAppName);
			TextView pk = (TextView) row.findViewById(R.id.tvPkgInfo);
			String label;
			try {
				ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
				iv.setImageDrawable(pm.getApplicationIcon(ai));
				label = String.valueOf(pm.getApplicationLabel(ai));
			} catch (Throwable t) {
				iv.setImageResource(android.R.drawable.ic_dialog_alert);
				label = "未知应用(未安装)";
			}
			nm.setText(label);
			nm.setTextColor(text);
			int a = MotorTargets.getAmp(this, pkg);
			pk.setText(pkg + " (震动: " + e.getValue() + "ms"
					+ (a < 0 ? "" : ", 强度: " + a) + ")\n点击删除");
			pk.setTextColor(sub);
			row.setBackground(UiTheme.card(this));
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
					LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
			lp.topMargin = 8;
			row.setLayoutParams(lp);
			if (MotorRootHelper.isTriggerEnabled(this)) {
				row.setOnClickListener(new View.OnClickListener() {
					@Override public void onClick(View v) { removeTarget(e.getKey()); }
				});
			}
			listBox.addView(row);
		}
	}

	private void showStrength() {
		if (strengthSeek == null) return;
		int amp = MotorRootHelper.getAmplitude(this);
		strengthVal = amp < 0 ? 255 : amp;
		strengthSeek.setProgress(strengthVal);
		updateStrengthDisplay(strengthVal);
	}

	private void saveStrength() {
		MotorRootHelper.setAmplitude(this, strengthVal);
		toast("震动强度已保存：" + (strengthVal >= 255 ? "MAX" : String.valueOf(strengthVal)));
		refreshStatus();
	}

	/** 震动强度滑块：实时显示值；到最大显示彩色 MAX 并震动一次 */
	private void initStrengthSlider() {
		if (strengthSeek == null) return;
		int saved = MotorRootHelper.getAmplitude(this);
		strengthVal = saved < 0 ? 255 : saved;
		strengthSeek.setMax(255);
		strengthSeek.setProgress(strengthVal);
		updateStrengthDisplay(strengthVal);
		strengthSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
			@Override public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
				strengthVal = progress;
				updateStrengthDisplay(progress);
				if (progress >= 255) {
					if (!maxVibDone) {
						maxVibDone = true;
						MotorVibrator.vibrate(MotorActivity.this, 250, 255);
					}
				} else {
					maxVibDone = false;
				}
			}
			@Override public void onStartTrackingTouch(SeekBar sb) { }
			@Override public void onStopTrackingTouch(SeekBar sb) { }
		});
	}

	private void updateStrengthDisplay(int v) {
		if (strengthValue == null) return;
		if (v >= 255) {
			strengthValue.setText("MAX");
			strengthValue.setTextColor(0xFFFF3D00);
			if (rainbowHandler == null) rainbowHandler = new android.os.Handler(android.os.Looper.getMainLooper());
			if (!rainbowRunning) {
				rainbowRunning = true;
				rainbowHandler.post(rainbowRun);
			}
		} else {
			rainbowRunning = false;
			if (rainbowHandler != null) rainbowHandler.removeCallbacks(rainbowRun);
			strengthValue.getPaint().setShader(null);
			strengthValue.setText(String.valueOf(v));
			strengthValue.setTextColor(UiTheme.text(MotorActivity.this));
		}
		strengthValue.invalidate();
	}

	/** MAX 彩色流动（动态变化） */
	private final Runnable rainbowRun = new Runnable() {
		@Override public void run() {
			if (!rainbowRunning || strengthValue == null) return;
			rainbowPhase += 10;
			if (rainbowPhase > 300) rainbowPhase = 0;
			strengthValue.getPaint().setShader(new android.graphics.LinearGradient(
					rainbowPhase - 150, 0, rainbowPhase, 0,
					new int[]{0xFFFF1744, 0xFFFF9100, 0xFFFFEA00, 0xFF00E676, 0xFF00B0FF, 0xFFD500F9, 0xFFFF1744},
					null, android.graphics.Shader.TileMode.MIRROR));
			strengthValue.invalidate();
			if (rainbowHandler != null) rainbowHandler.postDelayed(this, 40);
		}
	};


	private void testGlow() {
		if (!MotorRootHelper.isTriggerEnabled(this)) {
			toast("触发功能已关闭，动画/震动已拒绝");
			return;
		}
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
		MotorEdgeGlow.show(this, 800);
	}

	/** 测试震动按钮：按当前时长/滑块强度震动一次 */
	private void testVibrate() {
		if (!MotorRootHelper.isTriggerEnabled(this)) {
			toast("触发功能已关闭，动画/震动已拒绝");
			return;
		}
		long dur = 500;
		try {
			String s = etDur.getText().toString().trim();
			if (!s.isEmpty()) dur = Long.parseLong(s);
		} catch (Throwable ignored) { }
		if (dur <= 0) dur = 500;
		if (dur > 10000) dur = 10000;
		MotorVibrator.vibrate(this, dur, strengthVal);
		toast("测试震动：" + dur + "ms / " + (strengthVal >= 255 ? "MAX" : String.valueOf(strengthVal)));
	}


	/** 申请授权：Shizuku 弹授权 / 打开 root 管理器（KSU、Magisk 等）申请 root */
	private void requestAuthorization() {
		try {
			if (MotorRootHelper.isRoot(this)
					|| (ShizukuHelper.isAvailable() && ShizukuHelper.hasPermission())) {
				toast("已授权");
				refreshStatus();
				return;
			}
			if (ShizukuHelper.isAvailable()) {
				ShizukuHelper.requestPermission(ShizukuHelper.REQ_CODE);
				toast("请在 Shizuku 弹窗中允许授权");
				return;
			}
			String rp = ShizukuHelper.rootManagerPackage(this);
			if (rp != null) {
				try {
					Intent i = getPackageManager().getLaunchIntentForPackage(rp);
					if (i != null) {
						startActivity(i);
						toast("请在 " + ShizukuHelper.rootManagerName(this) + " 中授予 Root 权限");
						return;
					}
				} catch (Throwable ignored) { }
			}
			if (ShizukuHelper.isInstalled(this)) {
				try {
					Intent i = getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api");
					if (i != null) {
						startActivity(i);
						toast("请启动 Shizuku 后返回再点授权");
						return;
					}
				} catch (Throwable ignored) { }
			}
			// 其他 root 管理器：直接触发一次 su 授权申请
			new Thread(new Runnable() {
				@Override public void run() {
					final boolean ok = MotorRootHelper.isRoot(MotorActivity.this);
					runOnUiThread(new Runnable() {
						@Override public void run() {
							toast(ok ? "已授权" : "未找到权限管理器（Shizuku / KSU 等）");
							refreshStatus();
						}
					});
				}
			}).start();
		} catch (Throwable t) {
			toast("申请授权失败");
		}
	}

	/** 触发功能重新开启：恢复之前模式（有 root 默认恢复 root 模式；否则走无障碍） */
	private void resumeAfterStop() {
		new Thread(new Runnable() {
			@Override public void run() {
				final boolean hasRoot = MotorRootHelper.isRoot(MotorActivity.this);
				// 默认：有 root 就恢复 root 模式（用户手动关闭过 root 模式的按 pref=false 处理）
				final boolean wasRootMode = getSharedPreferences("ekmhckq", 0)
						.getBoolean("motor_root_mode_on", true);
				if (hasRoot && wasRootMode) {
					MotorRootHelper.syncRootScripts(MotorActivity.this);
					MotorRootHelper.enableAnimationAccessibility(MotorActivity.this);
					MotorRootHelper.startRootDaemon(MotorActivity.this);
				}
				runOnUiThread(new Runnable() {
					@Override public void run() {
						if (!(hasRoot && wasRootMode)) checkAndActivateRootMode();
						refreshStatus();
					}
				});
			}
		}).start();
	}

	/** 模式切换时播放震动动画（受「模式切换震动动画」开关 + 触发功能总开关控制） */
	private void playModeSwitchAnim() {
		try {
			if (!getSharedPreferences("ekmhckq", 0).getBoolean("motor_mode_switch_anim", true)) return;
			if (!MotorRootHelper.isTriggerEnabled(this)) return;
			long dur = 500;
			MotorEdgeGlow.show(this, dur);
			MotorVibrator.vibrate(this, dur, MotorRootHelper.getAmplitude(this));
		} catch (Throwable ignored) { }
	}
}
