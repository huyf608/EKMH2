package com.ekmhckq.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.LruCache;
import android.graphics.PorterDuff;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import androidx.compose.ui.platform.ComposeView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 主界面：底部两个 Tab —— 已导入 / 导入。
 */
public class MainActivity extends androidx.activity.ComponentActivity {

	private static final int REQ_PICK = 1001;
	private static final int REQ_BG = 1002;
	private static final int COLOR_ON = 0xFF5B9DFF;
	private static final int COLOR_OFF = 0xFF7C7C88;

	private final Handler ui = new Handler(Looper.getMainLooper());
	/** 每个压缩包一条：目录 + 封面（第一张图）+ 张数 */
	private final List<Archive> archives = new ArrayList<Archive>();

	private static final class Archive {
		final File dir;
		final File cover;
		final int count;
		final String name;

		Archive(File dir, File cover, int count, String name) {
			this.dir = dir;
			this.cover = cover;
			this.count = count;
			this.name = name;
		}
	}

	private View rootView;
	private View pageImported, pageImport, pageBook, pageSettings;
	private GridView grid;
	private TextView empty, status;
	private TextView tvTitle, tvChip;
	private View tabImported, tabBook, tabImport2, tabSettings;
	private View topDivider;
	private ImageView icSettings;
	private TextView lbSettings, tvTheme, tvQr, tvQrMore;
	private android.widget.Switch swDark;
	private android.widget.Switch swFast;
	private TextView tvFast, tvFastDesc, tvThreads, tvThreadsValue;
	private boolean fast = false;
	private TextView tvBg, tvBgValue;
	private android.widget.Switch swTranslate;
	private android.widget.CompoundButton.OnCheckedChangeListener darkListener;
	private int currentTab = 0;
	private boolean dark = false;

	// 已导入多选
	private boolean selecting = false;
	private final java.util.Set<Integer> selItems = new java.util.HashSet<Integer>();
	private View selectBar;
	private TextView selectCount;
	// 册多选
	private boolean selectingBooks = false;
	private final java.util.Set<Integer> selBooks = new java.util.HashSet<Integer>();
	private View selectBarBook;
	private TextView selectCountBook;
	private int cCard, cStroke, cText, cSub;
	private ImageView icImported, icImport, icBook;
	private TextView lbImported, lbImport, lbBook;
	private Uri pendingUri;

	private View navBar;
	private View navIndicator;
	private boolean dragging = false;
	private float downX, downY;

	/** 缩略图内存缓存（按 1/8 可用内存计）与解码线程池 */
	private LruCache<String, Bitmap> cache;
	private ExecutorService pool;

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		// 补丁（Mod）：先应用外部补丁，再读取主题等设置
		try { PatchManager.applyAll(this); } catch (Throwable ignored) { }
		try { MotorRootHelper.syncEnabledFlag(this); } catch (Throwable ignored) { }
		// UI 风格：默认 / Miuix
		String uiStyle = getSharedPreferences("ekmhckq", 0).getString("ui_style", "default");
		int themeMode = getSharedPreferences("ekmhckq", 0).getInt("theme_mode", 0);
		if (themeMode == 1) {
			setTheme(R.style.Theme_Miuix);            // 强制浅色
		} else if (themeMode == 2) {
			setTheme(R.style.Theme_MyApplication);    // 强制深色
		} else if ("miuix".equals(uiStyle)) {
			setTheme(R.style.Theme_Miuix);
		} else if ("material".equals(uiStyle)) {
			setTheme(R.style.Theme_MaterialDesign);
		}
		super.onCreate(savedInstanceState);
		setContentView(R.layout.activity_main);

		// 内置功能的 feature 开关（mod 的 features 可关闭）
		try {
			if (!PatchManager.feature(this, "mod_system", true)) {
				View v = findViewById(R.id.row_patch); if (v != null) v.setVisibility(View.GONE);
			}
			if (!PatchManager.feature(this, "better_boot_animation", true)) {
				View v = findViewById(R.id.row_motor); if (v != null) v.setVisibility(View.GONE);
			}
			if (!PatchManager.feature(this, "image_translate", true)) {
				View v = findViewById(R.id.row_translate); if (v != null) v.setVisibility(View.GONE);
			}
		} catch (Throwable ignored) { }

		rootView = findViewById(R.id.root);
		pageImported = findViewById(R.id.page_imported);
		pageImport = findViewById(R.id.page_import);
		pageBook = findViewById(R.id.page_book);
		pageSettings = findViewById(R.id.page_settings);
		selectBar = findViewById(R.id.select_bar);
		selectCount = (TextView) findViewById(R.id.select_count);
		selectBarBook = findViewById(R.id.select_bar_book);
		selectCountBook = (TextView) findViewById(R.id.select_count_book);

		findViewById(R.id.select_all).setOnClickListener(v -> toggleSelectAll());
		findViewById(R.id.select_cancel).setOnClickListener(v -> exitSelect());
		findViewById(R.id.select_delete).setOnClickListener(v -> deleteSelected());
		findViewById(R.id.select_cancel_book).setOnClickListener(v -> exitBookSelect());
		findViewById(R.id.select_delete_book).setOnClickListener(v -> deleteSelectedBooks());
		topDivider = findViewById(R.id.top_divider);
		icSettings = (ImageView) findViewById(R.id.ic_settings);
		lbSettings = (TextView) findViewById(R.id.lb_settings);
		tvTheme = (TextView) findViewById(R.id.tv_theme);
		tvQr = (TextView) findViewById(R.id.tv_qr);
		tvQrMore = (TextView) findViewById(R.id.tv_qr_more);
		swDark = (android.widget.Switch) findViewById(R.id.sw_dark);
		swFast = (android.widget.Switch) findViewById(R.id.sw_fast);
		tvFast = (TextView) findViewById(R.id.tv_fast);
		tvFastDesc = (TextView) findViewById(R.id.tv_fast_desc);
		findViewById(R.id.row_update).setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				manualCheckUpdate();
			}
		});

		findViewById(R.id.row_notice).setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				startActivity(new Intent(MainActivity.this, NoticeActivity.class));
			}
		});

		// 主题设置行：点击弹选择（主题模式 + 主题色）
		try {
			View rowTheme = findViewById(R.id.row_theme_settings);
			final TextView tvTheme = (TextView) findViewById(R.id.tv_theme_settings_value);
			if (rowTheme != null) {
				rowTheme.setBackground(UiTheme.card(this));
				updateThemeLabel(tvTheme);
				rowTheme.setOnClickListener(new View.OnClickListener() {
					@Override public void onClick(View v) {
						startActivity(new android.content.Intent(MainActivity.this, ThemeSettingsActivity.class));
					}
				});
			}
		} catch (Throwable t) {
			TranslateHelper.log("主题设置行绑定异常: " + t);
		}

		// 补丁（Mod）
		try {
			View rowPatch = findViewById(R.id.row_patch);
			if (rowPatch != null) {
				rowPatch.setBackground(UiTheme.card(this));
				rowPatch.setOnClickListener(new View.OnClickListener() {
					@Override public void onClick(View v) {
						startActivity(new android.content.Intent(MainActivity.this, PatchActivity.class));
					}
				});
			}
		} catch (Throwable t) {
			TranslateHelper.log("row_patch: " + t);
		}

		// 更好的启动动画
		try {
			View rowMotor = findViewById(R.id.row_motor);
			if (rowMotor != null) {
				rowMotor.setBackground(UiTheme.card(this));
				rowMotor.setOnClickListener(new View.OnClickListener() {
					@Override public void onClick(View v) {
						startActivity(new android.content.Intent(MainActivity.this, MotorActivity.class));
					}
				});
			}
		} catch (Throwable t) {
			TranslateHelper.log("row_motor: " + t);
		}

		// UI 风格行：点击弹选择
		try {
			View rowUi = findViewById(R.id.row_ui_style);
			final TextView tvUi = (TextView) findViewById(R.id.tv_ui_style_value);
			if (rowUi != null) {
				rowUi.setBackground(UiTheme.card(this));
				View tvTitle = findViewById(R.id.tv_ui_style_title);
				if (tvTitle instanceof TextView) ((TextView) tvTitle).setTextColor(UiTheme.text(this));
				updateUiStyleLabel(tvUi);
				rowUi.setOnClickListener(new View.OnClickListener() {
					@Override public void onClick(View v) {
						showUiStyleDialog(tvUi);
					}
				});
			}
		} catch (Throwable t) {
			TranslateHelper.log("UI 风格行绑定异常: " + t);
		}

		swTranslate = (android.widget.Switch) findViewById(R.id.sw_translate);
		if (swTranslate != null) {
			boolean on = getSharedPreferences("ekmhckq", 0)
					.getBoolean("translate_enabled", false);
			swTranslate.setChecked(on);
			swTranslate.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
				@Override
				public void onCheckedChanged(android.widget.CompoundButton b, boolean v) {
					getSharedPreferences("ekmhckq", 0).edit()
							.putBoolean("translate_enabled", v).apply();
					Toast.makeText(MainActivity.this,
							v ? "已开启：阅读页底部会出现「繁→简」" : "已关闭图片翻译（繁→简）",
							Toast.LENGTH_SHORT).show();
				}
			});
		}

		// 翻译后的图片（保存/倒计时）设置行
		View rowTranslated = findViewById(R.id.row_translated);
		if (rowTranslated != null) {
			rowTranslated.setOnClickListener(new View.OnClickListener() {
				@Override public void onClick(View v) {
					startActivity(new android.content.Intent(MainActivity.this, TranslatedImagesActivity.class));
				}
			});
			updateTranslatedLabel();
		}


		tvBg = (TextView) findViewById(R.id.tv_bg);
		tvBgValue = (TextView) findViewById(R.id.tv_bg_value);
		findViewById(R.id.row_bg).setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				showBgMenu();
			}
		});

		tvThreads = (TextView) findViewById(R.id.tv_threads);
		tvThreadsValue = (TextView) findViewById(R.id.tv_threads_value);

		findViewById(R.id.row_threads).setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				showThreadPicker();
			}
		});

		swFast.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
			@Override
			public void onCheckedChanged(android.widget.CompoundButton b, boolean checked) {
				getSharedPreferences("ekmhckq", 0).edit().putBoolean("fast_mode", checked).apply();
				ArchiveImporter.FAST = checked;
				ArchiveImporter.THREADS = checked ? UiTheme.fastThreads(MainActivity.this) : 2;
				tvThreadsValue.setText(checked
						? UiTheme.fastThreads(MainActivity.this) + " ›" : "2（固定）");
				animateThreadRow(checked);
			}
		});
		grid = (GridView) findViewById(R.id.grid_images);
		empty = (TextView) findViewById(R.id.tv_empty);
		status = (TextView) findViewById(R.id.tv_status);
		icImported = (ImageView) findViewById(R.id.ic_imported);
		icImport = (ImageView) findViewById(R.id.ic_import);
		icBook = (ImageView) findViewById(R.id.ic_book);
		lbBook = (TextView) findViewById(R.id.lb_book);
		lbImported = (TextView) findViewById(R.id.lb_imported);
		lbImport = (TextView) findViewById(R.id.lb_import);

		int cacheKb = (int) (Runtime.getRuntime().maxMemory() / 1024 / 8);
		cache = new LruCache<String, Bitmap>(cacheKb) {
			@Override
			protected int sizeOf(String key, Bitmap value) {
				return value.getByteCount() / 1024;
			}
		};
		pool = Executors.newFixedThreadPool(2);

		tabImported = findViewById(R.id.tab_imported);
		tabBook = findViewById(R.id.tab_book);
		tabImport2 = findViewById(R.id.tab_import);
		tabSettings = findViewById(R.id.tab_settings);
		navBar = findViewById(R.id.nav_bar);
		navIndicator = findViewById(R.id.nav_indicator);
		setupNavDrag();

		grid.setAdapter(new ArchiveAdapter());

		findViewById(R.id.tab_imported).setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				selectTab(0);
			}
		});
		findViewById(R.id.tab_book).setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				selectTab(1);
			}
		});
		findViewById(R.id.btn_new_book).setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				if (countImported() == 0) {
					Toast.makeText(MainActivity.this, "还没有可用的内容，请先到「导入」添加", Toast.LENGTH_SHORT).show();
					selectTab(2);
					return;
				}
				startActivity(new Intent(MainActivity.this, BookPickerActivity.class));
			}
		});

		findViewById(R.id.tab_settings).setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				selectTab(3);
			}
		});
		findViewById(R.id.tab_import).setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				selectTab(2);
			}
		});

		((Button) findViewById(R.id.btn_pick)).setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
				i.addCategory(Intent.CATEGORY_OPENABLE);
				i.setType("*/*");
				startActivityForResult(i, REQ_PICK);
			}
		});

		darkListener = new android.widget.CompoundButton.OnCheckedChangeListener() {
			@Override
			public void onCheckedChanged(android.widget.CompoundButton b, boolean checked) {
				getSharedPreferences("ekmhckq", 0).edit().putBoolean("dark_ui", checked).apply();
				recreate();
			}
		};
		findViewById(R.id.row_qr).setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				showQr();
			}
		});

		loadImages();
		checkUpdateSilently();
		addModSettingsRows();
		applyTheme();
		setupComposeDock();
		translateTaskListenerSetup();
	}

	/** Mod 动态设置项（settings_items）：点击输入，保存到 pref；同步主题 UI */
	private void addModSettingsRows() {
		try {
			org.json.JSONArray items = PatchManager.settingsItems(this);
			if (items == null || items.length() == 0) return;
			ViewGroup ps = (ViewGroup) pageSettings;
			if (ps == null) return;
			for (int i = 0; i < items.length(); i++) {
				final org.json.JSONObject it = items.optJSONObject(i);
				if (it == null) continue;
				final String title = it.optString("title", "").trim();
				final String desc = it.optString("desc", "");
				final String pref = it.optString("pref", "").trim();
				final String def = it.optString("default", "");
				final String type = it.optString("type", "text");
				if (title.isEmpty() || pref.isEmpty()) continue;
				int pad = UiTheme.dp(this, 16);
				int text = UiTheme.text(this);
				int sub = UiTheme.sub(this);

				if ("switch".equals(type) || "bool".equals(type) || "boolean".equals(type)) {
					LinearLayout row = new LinearLayout(this);
					row.setGravity(android.view.Gravity.CENTER_VERTICAL);
					row.setOrientation(LinearLayout.HORIZONTAL);
					row.setPadding(pad, pad, pad, pad);
					row.setBackground(UiTheme.card(this));
					LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
							LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
					lp.topMargin = UiTheme.dp(this, 10);
					row.setLayoutParams(lp);
					TextView tv = new TextView(this);
					tv.setText(title);
					tv.setTextSize(15);
					tv.setTextColor(text);
					tv.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
					row.addView(tv);
					final android.widget.Switch sw = new android.widget.Switch(this);
					sw.setChecked(getSharedPreferences("ekmhckq", 0).getBoolean(pref, it.optBoolean("default", true)));
					sw.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
						@Override public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
							getSharedPreferences("ekmhckq", 0).edit().putBoolean(pref, on).apply();
						}
					});
					row.addView(sw);
					ps.addView(row);
					continue;
				}

				if ("choice".equals(type) || "select".equals(type)) {
					final org.json.JSONArray opts = it.optJSONArray("options");
					if (opts == null || opts.length() == 0) continue;
					final String[] arr = new String[opts.length()];
					for (int k = 0; k < opts.length(); k++) arr[k] = opts.optString(k, "");
					LinearLayout row = new LinearLayout(this);
					row.setOrientation(LinearLayout.VERTICAL);
					row.setPadding(pad, pad, pad, pad);
					row.setBackground(UiTheme.card(this));
					LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
							LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
					lp.topMargin = UiTheme.dp(this, 10);
					row.setLayoutParams(lp);
					TextView tv = new TextView(this);
					tv.setText(title);
					tv.setTextSize(15);
					tv.setTextColor(text);
					row.addView(tv);
					final TextView val = new TextView(this);
					val.setTextSize(12);
					val.setTextColor(sub);
					String cur = getSharedPreferences("ekmhckq", 0).getString(pref, def);
					val.setText("当前：" + cur);
					row.addView(val);
					row.setOnClickListener(new View.OnClickListener() {
						@Override public void onClick(View v) {
							String curV = getSharedPreferences("ekmhckq", 0).getString(pref, def);
							int idx = 0;
							for (int k = 0; k < arr.length; k++) if (arr[k].equals(curV)) idx = k;
							UiDialog.choice(MainActivity.this, title, arr, idx, new UiDialog.OnChoice() {
								@Override public void onChoice(int which) {
									getSharedPreferences("ekmhckq", 0).edit().putString(pref, arr[which]).apply();
									val.setText("当前：" + arr[which]);
								}
							});
						}
					});
					ps.addView(row);
					continue;
				}

				LinearLayout row = new LinearLayout(this);
				row.setOrientation(LinearLayout.VERTICAL);
				row.setPadding(pad, pad, pad, pad);
				row.setBackground(UiTheme.card(this));
				LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
						LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
				lp.topMargin = UiTheme.dp(this, 10);
				row.setLayoutParams(lp);

				TextView tv = new TextView(this);
				tv.setText(title);
				tv.setTextSize(15);
				tv.setTextColor(text);
				row.addView(tv);

				final TextView val = new TextView(this);
				val.setTextSize(12);
				val.setTextColor(sub);
				String cur = getSharedPreferences("ekmhckq", 0).getString(pref, def);
				val.setText("当前：" + cur);
				row.addView(val);

				row.setOnClickListener(new View.OnClickListener() {
					@Override public void onClick(View v) {
						String curV = getSharedPreferences("ekmhckq", 0).getString(pref, def);
						UiDialog.input(MainActivity.this, title,
								desc.isEmpty() ? "请输入" : desc, curV, "保存",
								new UiDialog.OnText() {
									@Override public void onText(String text) {
										getSharedPreferences("ekmhckq", 0).edit()
												.putString(pref, text).apply();
										val.setText("当前：" + text);
									}
								});
					}
				});
				ps.addView(row);
			}
		} catch (Throwable t) {
			TranslateHelper.log("addModSettingsRows: " + t);
		}
	}

	/** UI 风格选择：默认 / Miuix / Material */
	/** 统一对话框配色：在 show 之后递归给所有文字上色 */
	private void applyDialogTheme(final android.app.AlertDialog d) {
		try {
			d.setOnShowListener(new android.content.DialogInterface.OnShowListener() {
				@Override
				public void onShow(android.content.DialogInterface di) {
					try {
						android.view.Window w = d.getWindow();
						if (w == null) return;
						w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(UiTheme.card0(MainActivity.this)));
						int main = UiTheme.text(MainActivity.this);
						int sub = UiTheme.sub(MainActivity.this);
						int acc = UiTheme.accent(MainActivity.this);
						paintText(d.getWindow().getDecorView(), main, sub, acc);
					} catch (Throwable ex) {
						TranslateHelper.log("dialog paint: " + ex);
					}
				}
			});
		} catch (Throwable ex) {
			TranslateHelper.log("applyDialogTheme: " + ex);
		}
	}

	private void paintText(android.view.View v, int main, int sub, int acc) {
		if (v instanceof TextView) {
			TextView tv = (TextView) v;
			float sz = tv.getTextSize() / getResources().getDisplayMetrics().scaledDensity;
			if (sz >= 14.5f) tv.setTextColor(main);
			else tv.setTextColor(sub);
			return;
		}
		if (v instanceof android.view.ViewGroup) {
			android.view.ViewGroup g = (android.view.ViewGroup) v;
			for (int i = 0; i < g.getChildCount(); i++) paintText(g.getChildAt(i), main, sub, acc);
		}
	}

	private void updateThemeLabel(TextView tv) {
		if (tv == null) return;
		int mode = UiTheme.themeMode(this);
		String tc = getSharedPreferences("ekmhckq", 0).getString("theme_color", "auto");
		String m = mode == 1 ? "浅色" : (mode == 2 ? "深色" : "自动");
		String c;
		if ("green".equals(tc)) c = "绿";
		else if ("blue".equals(tc)) c = "蓝";
		else if ("purple".equals(tc)) c = "紫";
		else if ("orange".equals(tc)) c = "橙";
		else if ("red".equals(tc)) c = "红";
		else c = "自动";
		tv.setText(m + " · " + c + " ›");
	}



	private void updateUiStyleLabel(TextView tv) {
		if (tv == null) return;
		String cur = getSharedPreferences("ekmhckq", 0).getString("ui_style", "default");
		if ("miuix".equals(cur)) tv.setText("Miuix ›");
		else if ("material".equals(cur)) tv.setText("Material ›");
		else tv.setText("默认 ›");
	}

	private void showUiStyleDialog(final TextView labelTv) {
		final String cur = getSharedPreferences("ekmhckq", 0).getString("ui_style", "default");
		final String[] names = {"默认", "Miuix 风格（MIUI 蓝）", "Material 风格"};
		int checked = "miuix".equals(cur) ? 1 : ("material".equals(cur) ? 2 : 0);
		UiDialog.choice(this, "UI 风格", names, checked, new UiDialog.OnChoice() {
			@Override
			public void onChoice(int which) {
				getSharedPreferences("ekmhckq", 0).edit()
						.putString("ui_style", which == 1 ? "miuix" : (which == 2 ? "material" : "default")).apply();
				updateUiStyleLabel(labelTv);
				recreate();
			}
		});
	}

	/** 遍历设置页，把文字色统一成主题色（15sp 标题 / 其余副标题） */
	private void applyTextColors(ViewGroup root) {
		int main = UiTheme.text(this);
		int sub = UiTheme.sub(this);
		java.util.ArrayDeque<View> q = new java.util.ArrayDeque<View>();
		q.add(root);
		while (!q.isEmpty()) {
			View v = q.poll();
			if (v instanceof ViewGroup && v != root) {
				// 只遍历行内部文字
			}
			if (v instanceof TextView) {
				TextView tv = (TextView) v;
				float sz = tv.getTextSize() / getResources().getDisplayMetrics().scaledDensity;
				tv.setTextColor(sz >= 14.5f ? main : sub);
			}
			if (v instanceof ViewGroup) {
				ViewGroup g = (ViewGroup) v;
				for (int i = 0; i < g.getChildCount(); i++) q.add(g.getChildAt(i));
			}
		}
	}

	/** 设置页：背景/行卡片随主题；界面风格非默认时隐藏「深色界面」并带动画 */
	private void applySettingsTheme() {
		try {
			ViewGroup ps = (ViewGroup) findViewById(R.id.page_settings);
			if (ps == null) return;
			for (int i = 0; i < ps.getChildCount(); i++) {
				View ch = ps.getChildAt(i);
				if (ch instanceof android.widget.LinearLayout) {
					ch.setBackground(UiTheme.card(this));
				}
			}
			// 文字色统一（标题/值/说明）
			applyTextColors(ps);
			// 界面风格非默认 → 深色开关由风格决定，隐藏该行（带过渡动画）
			View rowDark = findViewById(R.id.row_theme);
			boolean custom = !"default".equals(UiTheme.style(this));
			if (rowDark != null) {
				android.animation.LayoutTransition lt = ps.getLayoutTransition();
				if (lt == null) {
					lt = new android.animation.LayoutTransition();
					lt.enableTransitionType(android.animation.LayoutTransition.CHANGING);
					ps.setLayoutTransition(lt);
				}
				int want = custom ? View.GONE : View.VISIBLE;
				if (rowDark.getVisibility() != want) rowDark.setVisibility(want);
			}
		} catch (Throwable t) {
			TranslateHelper.log("applySettingsTheme: " + t);
		}
	}

	private void translateTaskListenerSetup() {
		try {
			TranslateTaskManager.addListener(taskListener);
			updateDockTaskState();
		} catch (Throwable ignored) { }
	}

	private void setupComposeDock() {
		try {
			View nav = findViewById(R.id.nav_bar);
			if (nav != null) nav.setVisibility(View.GONE);
			View td = findViewById(R.id.top_divider);
			if (td != null) td.setVisibility(View.GONE);
			ViewGroup root = (ViewGroup) findViewById(R.id.root);
			if (root == null) return;
			ComposeView cv = new ComposeView(this);
			LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
					ViewGroup.LayoutParams.MATCH_PARENT, UiTheme.dp(this, 120));
			root.addView(cv, clp);
			EkmhDockKt.installDock(cv, UiTheme.dark(this), new kotlin.jvm.functions.Function1<Integer, kotlin.Unit>() {
				@Override public kotlin.Unit invoke(Integer idx) {
					selectTab(idx == null ? 0 : idx.intValue());
					return kotlin.Unit.INSTANCE;
				}
			});
			EkmhDockState.INSTANCE.setSelected(currentTab);
		} catch (Throwable t) {
			TranslateHelper.log("setupComposeDock: " + t);
		}
	}

	private void updateTranslatedLabel() {
		try {
			TranslatedImages.purgeExpired(this);
			int n = TranslatedImages.countImages(this);
			TextView tv = (TextView) findViewById(R.id.tv_translated_value);
			if (tv != null) tv.setText(n + " 张 ›");
		} catch (Throwable ignored) { }
	}

	private static boolean hasPng(File d) {
		File[] fs = d.listFiles();
		if (fs == null) return false;
		for (File f : fs) if (f.isFile() && f.getName().endsWith(".png")) return true;
		return false;
	}

	private void showTranslatedDialog() {
		TranslatedImages.purgeExpired(this);
		final File root = TranslatedImages.root(this);
		File[] ds = root.listFiles();
		final java.util.List<File> dirs = new java.util.ArrayList<File>();
		if (ds != null) for (File d : ds) if (d.isDirectory() && hasPng(d)) dirs.add(d);
		if (dirs.isEmpty()) {
			UiDialog.confirm(this, "翻译后的图片", "被翻译后的图片支持直接保存。\n\n当前没有已翻译的图片。",
					"关闭", "关闭", null, null);
			return;
		}
		StringBuilder sb = new StringBuilder();
		sb.append("被翻译后的图片支持直接保存。\n但是会有保存倒计时（根据缓存保留时间），没有在倒计时内保存则会消失。\n\n");
		for (File d : dirs)
			sb.append(d.getName()).append("：").append(TranslatedImages.countdown(d)).append("\n");
		UiDialog.confirm(this, "翻译后的图片", sb.toString(), "全部保存", "关闭",
				new Runnable() {
					@Override public void run() {
						StoragePerm.ensure(MainActivity.this, "保存翻译后的图片到 Download", new Runnable() {
							@Override public void run() {
								int n = 0;
								for (File d : dirs) n += TranslatedImages.saveAll(d, d.getName());
								updateTranslatedLabel();
								Toast.makeText(MainActivity.this,
										"已保存 " + n + " 张到 Download/DSH-Go/已翻译图片", Toast.LENGTH_SHORT).show();
							}
						});
					}
				},
				new Runnable() {
					@Override public void run() { updateTranslatedLabel(); }
				});
	}

	private final TranslateTaskManager.Listener taskListener = new TranslateTaskManager.Listener() {
		@Override public void onTasksChanged() {
			runOnUiThread(new Runnable() {
				@Override public void run() { updateDockTaskState(); }
			});
		}
	};

	private void updateDockTaskState() {
		try {
			EkmhDockState.INSTANCE.setTaskCount(TranslateTaskManager.activeCount());
			EkmhDockState.INSTANCE.setTaskPercent(TranslateTaskManager.activePercent());
		} catch (Throwable ignored) { }
	}

	private void showTaskProgressDialog() {
		java.util.List<TranslateTaskManager.Task> list = TranslateTaskManager.getTasks();
		if (list.isEmpty()) {
			UiDialog.confirm(this, "处理任务", "当前没有任务。\n已翻译的图片与清理缓存可在下方打开。",
					"清理缓存", "关闭",
					new Runnable() {
						@Override public void run() {
							startActivity(new android.content.Intent(MainActivity.this, TranslatedImagesActivity.class));
						}
					}, null);
			return;
		}
		StringBuilder sb = new StringBuilder();
		for (TranslateTaskManager.Task t : list) {
			sb.append(t.title).append("：").append(t.status).append("  ")
					.append(t.percent()).append("%（").append(t.done).append("/").append(t.total).append("）");
			if (t.currentName != null && !t.currentName.isEmpty() && "转换中".equals(t.status))
				sb.append("  ").append(t.currentName);
			sb.append("\n");
		}
		UiDialog.confirm(this, "处理任务", sb.toString() + "\n点「清理缓存」可选择性删除已翻译图片缓存", "清理缓存", "关闭",
				new Runnable() {
					@Override public void run() {
						startActivity(new android.content.Intent(MainActivity.this, TranslatedImagesActivity.class));
						updateDockTaskState();
					}
				},
				new Runnable() {
					@Override public void run() { updateDockTaskState(); }
				});
	}

	private void selectTab(int which) {
		if (which == 3) {
			// 底栏「处理任务」（设置前）：显示后台任务进度对话框，不切换页面
			try { EkmhDockState.INSTANCE.setSelected(currentTab); } catch (Throwable ignored) { }
			showTaskProgressDialog();
			return;
		}
		try { EkmhDockState.INSTANCE.setSelected(which); } catch (Throwable ignored) { }
		currentTab = which;
		pageImported.setVisibility(which == 0 ? View.VISIBLE : View.GONE);
		pageBook.setVisibility(which == 1 ? View.VISIBLE : View.GONE);
		pageImport.setVisibility(which == 2 ? View.VISIBLE : View.GONE);
		pageSettings.setVisibility(which == 4 ? View.VISIBLE : View.GONE);
		View settingsScroll = findViewById(R.id.page_settings_scroll);
		if (settingsScroll != null) settingsScroll.setVisibility(which == 4 ? View.VISIBLE : View.GONE);

		if (which == 1) loadBooks();
		if (which == 4) {
			try {
				if (tvThreadsValue != null) {
					tvThreadsValue.setText(UiTheme.fastMode(this)
							? UiTheme.fastThreads(this) + " ›" : "2（固定）");
				}
			} catch (Throwable t) {
				TranslateHelper.log("selectTab(4) 异常: " + t);
			}
		}
		if (which == 0) loadImages();
		if (which == 1) loadBooks();
		// 每次切换底栏都刷新 UI 状态
		try { updateDockTaskState(); updateTranslatedLabel(); } catch (Throwable ignored) { }
		if (which == 1) setHeader("册", BookStore.load(this).size() + " 本");
		if (which == 2) setHeader("导入", "");
		if (which == 4) { setHeader("设置", ""); applySettingsTheme(); }

		tint(which);
	}

	/** which：0=已导入 1=册 2=设置 3=导入 */
	private void tint(int which) {
		int on = COLOR_ON, off = dark ? 0xFF7C7C88 : 0xFF9AA0AA;
		boolean imported = which == 0, book = which == 1, set = which == 4, imp = which == 2;

		icImported.setColorFilter(imported ? on : off, PorterDuff.Mode.SRC_IN);
		lbImported.setTextColor(imported ? on : off);

		icBook.setColorFilter(book ? on : off, PorterDuff.Mode.SRC_IN);
		lbBook.setTextColor(book ? on : off);

		icSettings.setColorFilter(set ? on : off, PorterDuff.Mode.SRC_IN);
		lbSettings.setTextColor(set ? on : off);

		icImport.setColorFilter(imp ? on : off, PorterDuff.Mode.SRC_IN);
		lbImport.setTextColor(imp ? on : off);

		moveIndicator(which);
	}

	/** 顶部进度条：随选中项推进到 1/4 ~ 4/4（无圆点） */
	private void moveIndicator(final int which) {
		if (navIndicator == null) return;
		navIndicator.post(new Runnable() {
			@Override
			public void run() {
				float frac = (which + 1) / 4f;
				navIndicator.setPivotX(0f);
				navIndicator.setPivotY(navIndicator.getHeight());
				navIndicator.animate().scaleX(frac).setDuration(220).start();
			}
		});
	}

	private void setHeader(String title, String chip) {
		// 顶部标题已按需求移除，这里只保留调用兼容
	}

	// ==================== 导入 ====================

	@Override
	protected void onActivityResult(int req, int res, Intent data) {
		super.onActivityResult(req, res, data);
		if (req == REQ_BG) {
			if (res == RESULT_OK && data != null && data.getData() != null) {
				saveBackground(data.getData());
			}
			return;
		}
		if (req != REQ_PICK || res != RESULT_OK || data == null || data.getData() == null) return;
		pendingUri = data.getData();
		prepareThenImport();
	}

	private ArchiveImporter.Prepared pendingPrepared;

	/** 第一步：只拷一次包、扫顶层文件夹，再决定直接解压还是让用户选 */
	private void prepareThenImport() {
		final Uri uri = pendingUri;
		if (uri == null) return;
		status.setText("正在检查压缩包…");

		new Thread(new Runnable() {
			@Override
			public void run() {
				try {
					final ArchiveImporter.Prepared p =
							ArchiveImporter.prepare(MainActivity.this, uri);
					ui.post(new Runnable() {
						@Override
						public void run() {
							if (p.folders != null && p.folders.size() >= 2) {
								showFolderPicker(p);
							} else {
								if (ArchiveImporter.lastScanNote != null) {
									Toast.makeText(MainActivity.this,
											"未弹窗：" + ArchiveImporter.lastScanNote,
											Toast.LENGTH_LONG).show();
								}
								extractNow(p, null, null);
							}
						}
					});
				} catch (final ArchiveImporter.DuplicateArchive dup) {
					ui.post(new Runnable() {
						@Override
						public void run() {
							status.setText("该压缩包已经导入过了，无需重复导入");
							Toast.makeText(MainActivity.this, "重复的压缩包", Toast.LENGTH_SHORT).show();
							selectTab(0);
						}
					});
				} catch (final Throwable t) {
					ui.post(new Runnable() {
						@Override
						public void run() {
							status.setText("读取失败：" + t.getMessage());
						}
					});
				}
			}
		}).start();
	}

	/** 包内多文件夹：选择解压项 */
	private void showFolderPicker(final ArchiveImporter.Prepared p) {
		final android.app.Dialog d = new android.app.Dialog(this);
		d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
		View v = getLayoutInflater().inflate(R.layout.dialog_folders, null);
		v.findViewById(R.id.folder_card).setBackground(cardBg());

		TextView title = (TextView) v.findViewById(R.id.folder_title);
		TextView hint = (TextView) v.findViewById(R.id.folder_hint);
		title.setTextColor(cText);
		hint.setTextColor(cSub);
		title.setText(p.rootName.isEmpty() ? "压缩包内有多个文件夹" : p.rootName);

		final List<ArchiveImporter.Folder> folders = p.folders;
		final boolean[] checked = new boolean[folders.size()];
		ListView lv = (ListView) v.findViewById(R.id.lv_folders);
		lv.setAdapter(new BaseAdapter() {
			@Override
			public int getCount() {
				return folders.size();
			}

			@Override
			public Object getItem(int position) {
				return folders.get(position);
			}

			@Override
			public long getItemId(int position) {
				return position;
			}

			@Override
			public View getView(final int position, View convert, ViewGroup parent) {
				View row = convert == null
						? getLayoutInflater().inflate(R.layout.item_folder, parent, false) : convert;
				ArchiveImporter.Folder f = folders.get(position);
				((TextView) row.findViewById(R.id.folder_name)).setText(f.display);
				((TextView) row.findViewById(R.id.folder_name)).setTextColor(cText);
				((TextView) row.findViewById(R.id.folder_count)).setText(f.count + " 张");
				((TextView) row.findViewById(R.id.folder_count)).setTextColor(cSub);
				((android.widget.CheckBox) row.findViewById(R.id.folder_check))
						.setChecked(checked[position]);

				row.setOnClickListener(new View.OnClickListener() {
					@Override
					public void onClick(View x) {
						checked[position] = !checked[position];
						notifyDataSetChanged();
					}
				});
				return row;
			}
		});

		Button all = (Button) v.findViewById(R.id.btn_extract_all);
		Button sel = (Button) v.findViewById(R.id.btn_extract_sel);
		Button each = (Button) v.findViewById(R.id.btn_extract_each);
		all.setTextColor(cText);
		all.setBackground(buttonBg());
		sel.setTextColor(cText);
		sel.setBackground(buttonBg());
		each.setTextColor(cText);
		each.setBackground(buttonBg());

		all.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View x) {
				d.dismiss();
				extractNow(p, null, null);
			}
		});

		sel.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View x) {
				java.util.Set<String> set = new java.util.HashSet<String>();
				for (int i = 0; i < checked.length; i++) {
					if (checked[i]) set.add(folders.get(i).name);
				}
				if (set.isEmpty()) {
					Toast.makeText(MainActivity.this, "请先勾选要解压的文件夹", Toast.LENGTH_SHORT).show();
					return;
				}
				d.dismiss();
				extractNow(p, null, set);
			}
		});

		each.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View x) {
				java.util.Set<String> set = new java.util.HashSet<String>();
				for (int i = 0; i < checked.length; i++) {
					if (checked[i]) set.add(folders.get(i).name);
				}
				if (set.isEmpty()) {
					Toast.makeText(MainActivity.this, "请先勾选要解压的文件夹", Toast.LENGTH_SHORT).show();
					return;
				}
				d.dismiss();
				extractEachNow(p, null, set);
			}
		});

		d.setContentView(v);
		android.view.Window w = d.getWindow();
		if (w != null) {
			w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
			w.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.9f),
					android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
		}
		d.show();
	}

	/** 每项单独解压：每个文件夹各成一章 */
	private void extractEachNow(final ArchiveImporter.Prepared p, final String password,
								final java.util.Set<String> filter) {
		status.setText("正在逐项解压…");
		new Thread(new Runnable() {
			@Override
			public void run() {
				try {
					int n = ArchiveImporter.extractEach(MainActivity.this, p, password, filter,
							new ArchiveImporter.Progress() {
								@Override
								public void onEntry(final String name, final int count) {
									ui.post(new Runnable() {
										@Override
										public void run() {
											status.setText("已提取 " + count + " 张：" + name);
										}
									});
								}
							});
					final int total = n;
					ui.post(new Runnable() {
						@Override
						public void run() {
							status.setText("逐项解压完成，共 " + total + " 张，"
									+ filter.size() + " 个章节");
							loadImages();
							if (total > 0) selectTab(0);
						}
					});
				} catch (final EncryptedZip.PasswordRequired pr) {
					ui.post(new Runnable() {
						@Override
						public void run() {
							askPasswordEach(p, filter);
						}
					});
				} catch (final Throwable t) {
					ui.post(new Runnable() {
						@Override
						public void run() {
							String msg = String.valueOf(t.getMessage());
							status.setText("解压失败：" + msg);
						}
					});
				}
			}
		}).start();
	}

	/** 第二步：复用已拷好的临时文件解压 */
	private void extractNow(final ArchiveImporter.Prepared p, final String password,
							final java.util.Set<String> filter) {
		status.setText("正在解包…");

		new Thread(new Runnable() {
			@Override
			public void run() {
				try {
					int n = ArchiveImporter.extract(MainActivity.this, p, password, filter,
							new ArchiveImporter.Progress() {
								@Override
								public void onEntry(final String name, final int count) {
									ui.post(new Runnable() {
										@Override
										public void run() {
											status.setText("已提取 " + count + " 张：" + name);
										}
									});
								}
							});
					final int total = n;
					ui.post(new Runnable() {
						@Override
						public void run() {
							status.setText(total > 0
									? "导入完成，共 " + total + " 张图片"
									: "这个压缩包里没有图片");
							loadImages();
							if (total > 0) selectTab(0);
						}
					});
				} catch (final EncryptedZip.PasswordRequired pr) {
					ui.post(new Runnable() {
						@Override
						public void run() {
							askPassword(p, filter);
						}
					});
				} catch (final Throwable t) {
					ui.post(new Runnable() {
						@Override
						public void run() {
							String msg = String.valueOf(t.getMessage());
							status.setText("导入失败：" + msg);
							Toast.makeText(MainActivity.this, msg, Toast.LENGTH_LONG).show();
							if (msg.contains("密码")) askPassword(p, filter);
						}
					});
				}
			}
		}).start();
	}

	private interface PwdCallback {
		void onPwd(String pwd);
	}

	private void showPasswordDialog(final PwdCallback cb) {
		final android.app.Dialog d = new android.app.Dialog(this);
		d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
		View v = getLayoutInflater().inflate(R.layout.dialog_password, null);
		v.findViewById(R.id.pwd_card).setBackground(cardBg());

		((TextView) v.findViewById(R.id.pwd_title)).setTextColor(cText);
		final EditText et = (EditText) v.findViewById(R.id.et_pwd);
		et.setHintTextColor(cSub);
		et.setTextColor(cText);

		TextView cancel = (TextView) v.findViewById(R.id.pwd_cancel);
		TextView ok = (TextView) v.findViewById(R.id.pwd_ok);
		cancel.setTextColor(cSub);
		ok.setTextColor(0xFF5B9DFF);

		cancel.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View x) {
				d.dismiss();
				status.setText("已取消");
			}
		});
		ok.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View x) {
				String pwd = et.getText().toString();
				d.dismiss();
				cb.onPwd(pwd);
			}
		});

		d.setContentView(v);
		android.view.Window w = d.getWindow();
		if (w != null) {
			w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
			w.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.88f),
					android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
			w.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
		}
		d.show();
	}

	private void askPassword(final ArchiveImporter.Prepared p, final java.util.Set<String> filter) {
		showPasswordDialog(new PwdCallback() {
			@Override
			public void onPwd(String pwd) {
				extractNow(p, pwd, filter);
			}
		});
	}

	private void askPasswordEach(final ArchiveImporter.Prepared p, final java.util.Set<String> filter) {
		showPasswordDialog(new PwdCallback() {
			@Override
			public void onPwd(String pwd) {
				extractEachNow(p, pwd, filter);
			}
		});
	}

	/** 长按删除整章（含缩略图） */
	private void confirmDelete(final Archive item) {
		confirm("删除这一章？", "将删除 " + item.count + " 张图片，不可恢复。", "删除", new Runnable() {
			@Override
			public void run() {
				deleteRecursive(item.dir);
				deleteRecursive(new File(new File(getFilesDir(), "thumbs"), item.dir.getName()));
				loadImages();
				Toast.makeText(MainActivity.this, "已删除", Toast.LENGTH_SHORT).show();
			}
		});
	}

	private void deleteRecursive(File f) {
		File[] fs = f.listFiles();
		if (fs != null) for (File c : fs) deleteRecursive(c);
		f.delete();
	}

	/** 二维码：自定义深色玻璃卡片弹窗 */
	private void showQr() {
		android.app.Dialog d = new android.app.Dialog(this);
		d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
		View v = getLayoutInflater().inflate(R.layout.dialog_qr, null);
		v.findViewById(R.id.qr_card).setBackground(cardBg());

		((TextView) v.findViewById(R.id.qr_title)).setTextColor(cText);
		((TextView) v.findViewById(R.id.qr_id)).setTextColor(cText);
		((TextView) v.findViewById(R.id.qr_hint)).setTextColor(cSub);
		((Button) v.findViewById(R.id.qr_close)).setTextColor(cText);
		((Button) v.findViewById(R.id.qr_close)).setBackground(buttonBg());
		v.findViewById(R.id.qr_close).setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(android.view.View x) {
				// 由下面的匿名 Dialog 引用关闭
			}
		});

		d.setContentView(v);
		final android.app.Dialog dlg = d;
		((Button) v.findViewById(R.id.qr_close)).setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(android.view.View x) {
				dlg.dismiss();
			}
		});

		android.view.Window w = d.getWindow();
		if (w != null) {
			w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
			w.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.86f),
					android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
		}
		d.show();
	}

	private void showQrLegacy() {
		android.widget.LinearLayout box = new android.widget.LinearLayout(this);
		box.setOrientation(android.widget.LinearLayout.VERTICAL);
		box.setGravity(android.view.Gravity.CENTER);
		int pad = dp(24);
		box.setPadding(pad, pad, pad, pad);

		ImageView iv = new ImageView(this);
		iv.setImageResource(R.drawable.douyin_qr);
		box.addView(iv, new android.widget.LinearLayout.LayoutParams(dp(240), dp(240)));

		TextView id = new TextView(this);
		id.setText(R.string.qr_id);
		id.setTextSize(14);
		id.setTextColor(0xFF333333);
		id.setGravity(android.view.Gravity.CENTER);
		id.setPadding(0, dp(14), 0, dp(4));
		box.addView(id);

		TextView hint = new TextView(this);
		hint.setText(R.string.qr_hint);
		hint.setTextSize(12);
		hint.setTextColor(0xFF9A9A9A);
		hint.setGravity(android.view.Gravity.CENTER);
		box.addView(hint);

		UiDialog.content(this, "二维码", box, "关闭");
	}

	/**
	 * 底栏拖动选择：手指按住后左右滑动即可切换（同参考视频的拖动体验）。
	 * 未拖动时抬手仍算点击。
	 */
	private void setupNavDrag() {
		navBar.setOnTouchListener(new View.OnTouchListener() {
			@Override
			public boolean onTouch(View v, android.view.MotionEvent e) {
				switch (e.getActionMasked()) {
					case android.view.MotionEvent.ACTION_DOWN:
						dragging = false;
						downX = e.getX();
						downY = e.getY();
						return false;

					case android.view.MotionEvent.ACTION_MOVE:
						if (!dragging && Math.abs(e.getX() - downX) > dp(10)) {
							dragging = true;
						}
						if (dragging) {
							pickByX(e.getX());
							return true;
						}
						return false;

					case android.view.MotionEvent.ACTION_UP:
					case android.view.MotionEvent.ACTION_CANCEL:
						boolean consumed = dragging;
						dragging = false;
						return consumed;
				}
				return false;
			}
		});
	}

	private void pickByX(float x) {
		int w = navBar.getWidth();
		if (w <= 0) return;
		int idx = (int) (x * 5 / w);
		selectTab(Math.max(0, Math.min(4, idx)));
	}

	/** 统一深色确认弹窗 */
	private void confirm(String title, String msg, String okText, final Runnable onOk) {
		final android.app.Dialog d = new android.app.Dialog(this);
		d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
		View v = getLayoutInflater().inflate(R.layout.dialog_confirm, null);
		v.findViewById(R.id.confirm_card).setBackground(cardBg());

		((TextView) v.findViewById(R.id.confirm_title)).setText(title);
		((TextView) v.findViewById(R.id.confirm_title)).setTextColor(cText);
		((TextView) v.findViewById(R.id.confirm_msg)).setText(msg);
		((TextView) v.findViewById(R.id.confirm_msg)).setTextColor(cSub);

		TextView cancel = (TextView) v.findViewById(R.id.confirm_cancel);
		TextView ok = (TextView) v.findViewById(R.id.confirm_ok);
		cancel.setTextColor(cSub);
		ok.setText(okText);
		ok.setTextColor(0xFFFF6B6B);

		cancel.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View x) {
				d.dismiss();
			}
		});
		ok.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View x) {
				d.dismiss();
				onOk.run();
			}
		});

		d.setContentView(v);
		android.view.Window w = d.getWindow();
		if (w != null) {
			w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
			w.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.88f),
					android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
		}
		d.show();
	}

	/** 自定义背景文件 */
	private java.io.File bgFile() {
		return new java.io.File(getFilesDir(), "custom_bg.jpg");
	}

	/** 应用背景：有图就用图 + 半透明遮罩，没图用纯色 */
	private void applyBackground() {
		// 深色优先：深色模式下忽略自定义背景图
		java.io.File f = bgFile();
		if (!dark && f.exists() && f.length() > 0) {
			try {
				// 按屏幕尺寸采样，避免大图解码失败导致回退成纯色背景
				android.graphics.BitmapFactory.Options probe = new android.graphics.BitmapFactory.Options();
				probe.inJustDecodeBounds = true;
				android.graphics.BitmapFactory.decodeFile(f.getAbsolutePath(), probe);
				int sample = 1;
				int longest = Math.max(probe.outWidth, probe.outHeight);
				int target = Math.max(getResources().getDisplayMetrics().widthPixels,
						getResources().getDisplayMetrics().heightPixels);
				while (longest / (sample * 2) >= target && sample < 16) sample *= 2;
				android.graphics.BitmapFactory.Options opt = new android.graphics.BitmapFactory.Options();
				opt.inSampleSize = sample;
				android.graphics.Bitmap bm = android.graphics.BitmapFactory.decodeFile(f.getAbsolutePath(), opt);
				if (bm != null) {
					// 直接显示原图，不再叠半透明遮罩
					rootView.setBackground(new android.graphics.drawable.BitmapDrawable(getResources(), bm));
					if (tvBgValue != null) tvBgValue.setText("已设置 ›");
					return;
				}
			} catch (Throwable ignored) {
			}
		}
		rootView.setBackgroundColor(dark ? 0xFF0D0D11 : 0xFFF5F6F8);
		if (tvBgValue != null) tvBgValue.setText("未设置 ›");
	}

	/** 背景图菜单 */
	private void showBgMenu() {
		final android.app.Dialog d = new android.app.Dialog(this);
		d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
		View v = getLayoutInflater().inflate(R.layout.dialog_menu, null);
		v.findViewById(R.id.menu_card).setBackground(cardBg());

		String[] labels = {"选择图片", "恢复默认", null};
		int[] ids = {R.id.menu_1, R.id.menu_2, R.id.menu_3};
		for (int i = 0; i < ids.length; i++) {
			TextView tv = (TextView) v.findViewById(ids[i]);
			if (labels[i] == null) {
				tv.setVisibility(View.GONE);
				continue;
			}
			tv.setText(labels[i]);
			tv.setTextColor(cText);
			final int which = i;
			tv.setOnClickListener(new View.OnClickListener() {
				@Override
				public void onClick(View x) {
					d.dismiss();
					if (which == 0) pickBackground();
					else clearBackground();
				}
			});
		}

		d.setContentView(v);
		android.view.Window w = d.getWindow();
		if (w != null) {
			w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
			w.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.86f),
					android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
		}
		d.show();
	}

	private void pickBackground() {
		Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
		i.addCategory(Intent.CATEGORY_OPENABLE);
		i.setType("image/*");
		startActivityForResult(i, REQ_BG);
	}

	private void clearBackground() {
		bgFile().delete();
		applyBackground();
		Toast.makeText(this, "已恢复默认背景", Toast.LENGTH_SHORT).show();
	}

	/** 把选中的图片复制到内部存储 */
	private void saveBackground(Uri uri) {
		try {
			java.io.InputStream in = getContentResolver().openInputStream(uri);
			if (in == null) return;
			java.io.FileOutputStream out = new java.io.FileOutputStream(bgFile());
			try {
				byte[] buf = new byte[1 << 16];
				int n;
				while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
			} finally {
				out.close();
				in.close();
			}
			applyBackground();
			Toast.makeText(this, "背景已更新", Toast.LENGTH_SHORT).show();
		} catch (Throwable t) {
			Toast.makeText(this, "设置失败：" + t.getMessage(), Toast.LENGTH_LONG).show();
		}
	}

	/** 线程行展开/收起的滑动动画 */
	private void animateThreadRow(final boolean show) {
		final View row = findViewById(R.id.row_threads);
		final android.view.ViewGroup.LayoutParams lp = row.getLayoutParams();

		if (show) {
			row.measure(android.view.View.MeasureSpec.makeMeasureSpec(
							((View) row.getParent()).getWidth(),
							android.view.View.MeasureSpec.AT_MOST),
					android.view.View.MeasureSpec.makeMeasureSpec(0,
							android.view.View.MeasureSpec.UNSPECIFIED));
			final int target = row.getMeasuredHeight();
			lp.height = 0;
			row.setAlpha(0f);
			row.setVisibility(View.VISIBLE);
			row.requestLayout();

			android.animation.ValueAnimator va =
					android.animation.ValueAnimator.ofInt(0, target);
			va.setDuration(220);
			va.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
				@Override
				public void onAnimationUpdate(android.animation.ValueAnimator a) {
					lp.height = (Integer) a.getAnimatedValue();
					row.requestLayout();
				}
			});
			va.start();
			row.animate().alpha(1f).setDuration(220).start();
		} else {
			final int start = row.getHeight();
			android.animation.ValueAnimator va =
					android.animation.ValueAnimator.ofInt(start, 0);
			va.setDuration(200);
			va.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
				@Override
				public void onAnimationUpdate(android.animation.ValueAnimator a) {
					lp.height = (Integer) a.getAnimatedValue();
					row.requestLayout();
				}
			});
			va.addListener(new android.animation.AnimatorListenerAdapter() {
				@Override
				public void onAnimationEnd(android.animation.Animator a) {
					row.setVisibility(View.GONE);
					lp.height = android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
					row.requestLayout();
				}
			});
			va.start();
			row.animate().alpha(0f).setDuration(200).start();
		}
	}

	/** 线程数选择：3 ~ 设备最高 */
	private void showThreadPicker() {
		if (!UiTheme.fastMode(this)) {
			Toast.makeText(this, "请先开启高性能模式", Toast.LENGTH_SHORT).show();
			return;
		}
		final int max = UiTheme.maxThreads();
		final java.util.List<String> items = new java.util.ArrayList<String>();
		for (int i = 3; i <= max; i++) {
			items.add(i == max ? (i + " 线程（最高）") : (i + " 线程"));
		}
		final int cur = UiTheme.fastThreads(this) - 3;

		final android.app.Dialog d = new android.app.Dialog(this);
		d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
		View v = getLayoutInflater().inflate(R.layout.dialog_list, null);
		v.findViewById(R.id.list_card).setBackground(cardBg());

		TextView title = (TextView) v.findViewById(R.id.list_title);
		title.setText("线程数（3 ~ " + max + "）");
		title.setTextColor(cText);

		TextView cancel = (TextView) v.findViewById(R.id.list_cancel);
		cancel.setTextColor(cSub);
		cancel.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View x) {
				d.dismiss();
			}
		});

		ListView lv = (ListView) v.findViewById(R.id.lv_choice);
		lv.setAdapter(new BaseAdapter() {
			@Override
			public int getCount() {
				return items.size();
			}

			@Override
			public Object getItem(int position) {
				return items.get(position);
			}

			@Override
			public long getItemId(int position) {
				return position;
			}

			@Override
			public View getView(final int position, View convert, ViewGroup parent) {
				TextView tv = (TextView) getLayoutInflater()
						.inflate(R.layout.item_choice, parent, false);
				tv.setText(items.get(position));
				tv.setTextColor(position == cur ? 0xFF5B9DFF : cText);
				tv.setOnClickListener(new View.OnClickListener() {
					@Override
					public void onClick(View x) {
						getSharedPreferences("ekmhckq", 0).edit()
								.putInt("fast_threads", position + 3).apply();
						ArchiveImporter.THREADS = fast ? (position + 3) : 1;
						tvThreadsValue.setText((position + 3) + " ›");
						d.dismiss();
					}
				});
				return tv;
			}
		});

		d.setContentView(v);
		android.view.Window w = d.getWindow();
		if (w != null) {
			w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
			w.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.86f),
					android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
		}
		d.show();
	}

	// ==================== 多选删除 ====================

	private void enterSelect(int pos) {
		selecting = true;
		selItems.clear();
		selItems.add(pos);
		selectBar.setVisibility(View.VISIBLE);
		refreshSelectUi();
	}

	private void toggleItem(int pos) {
		if (selItems.contains(pos)) selItems.remove(pos);
		else selItems.add(pos);
		if (selItems.isEmpty()) exitSelect();
		else refreshSelectUi();
	}

	/** 一键全选 / 取消全选 */
	private void toggleSelectAll() {
		if (selItems.size() >= archives.size()) {
			selItems.clear();
		} else {
			for (int i = 0; i < archives.size(); i++) selItems.add(i);
		}
		refreshSelectUi();
	}

	private void refreshSelectUi() {
		selectCount.setText("已选 " + selItems.size() + " 项");
		((BaseAdapter) grid.getAdapter()).notifyDataSetChanged();
	}

	private void exitSelect() {
		selecting = false;
		selItems.clear();
		selectBar.setVisibility(View.GONE);
		((BaseAdapter) grid.getAdapter()).notifyDataSetChanged();
	}

	private void deleteSelected() {
		final List<Archive> targets = new ArrayList<Archive>();
		for (int i : selItems) if (i < archives.size()) targets.add(archives.get(i));
		if (targets.isEmpty()) return;

		confirm("删除选中的 " + targets.size() + " 项？",
				"会删除这些压缩包的全部图片，不可恢复。", "删除", new Runnable() {
					@Override
					public void run() {
						for (Archive a : targets) {
							deleteRecursive(a.dir);
							deleteRecursive(new File(new File(getFilesDir(), "thumbs"), a.dir.getName()));
						}
						exitSelect();
						loadImages();
					}
				});
	}

	/** 选中描边：画在内容之上的前景，图片不会盖住 */
	private android.graphics.drawable.GradientDrawable pickedOutline() {
		android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
		g.setCornerRadius(dp(14));
		g.setStroke(dp(2), 0xFF5B9DFF);
		return g;
	}

	private android.graphics.drawable.GradientDrawable pickedFrame() {
		android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
		g.setCornerRadius(dp(14));
		g.setColor(dark ? 0x335B9DFF : 0x225B9DFF);
		g.setStroke(dp(2), 0xFF5B9DFF);
		return g;
	}

	// ==================== 册多选 ====================

	private void enterBookSelect(int pos) {
		selectingBooks = true;
		selBooks.clear();
		selBooks.add(pos);
		selectBarBook.setVisibility(View.VISIBLE);
		refreshBookSelectUi();
	}

	private void toggleBook(int pos) {
		if (selBooks.contains(pos)) selBooks.remove(pos);
		else selBooks.add(pos);
		if (selBooks.isEmpty()) exitBookSelect();
		else refreshBookSelectUi();
	}

	private void refreshBookSelectUi() {
		selectCountBook.setText("已选 " + selBooks.size() + " 项");
		ListView lv = (ListView) findViewById(R.id.lv_books);
		if (lv.getAdapter() != null) ((BaseAdapter) lv.getAdapter()).notifyDataSetChanged();
	}

	private void exitBookSelect() {
		selectingBooks = false;
		selBooks.clear();
		selectBarBook.setVisibility(View.GONE);
		ListView lv = (ListView) findViewById(R.id.lv_books);
		if (lv != null && lv.getAdapter() != null) {
			((BaseAdapter) lv.getAdapter()).notifyDataSetChanged();
		}
	}

	private void deleteSelectedBooks() {
		final List<BookStore.Book> all = BookStore.load(this);
		final List<Integer> idx = new ArrayList<Integer>(selBooks);
		if (idx.isEmpty()) return;

		confirm("删除选中的 " + idx.size() + " 本册？",
				"只删除组合，不会删除图片。", "删除", new Runnable() {
					@Override
					public void run() {
						java.util.Collections.sort(idx, java.util.Collections.reverseOrder());
						for (int i : idx) if (i < all.size()) all.remove(i);
						BookStore.save(MainActivity.this, all);
						exitBookSelect();
						loadBooks();
					}
				});
	}

	// ==================== 主题 ====================

	private void applyTheme() {
		dark = getSharedPreferences("ekmhckq", 0).getBoolean("dark_ui", false);

		// 关键：先摘掉监听再改状态，否则 setChecked 会触发 recreate 造成无限重建（频闪）
		swDark.setOnCheckedChangeListener(null);
		swDark.setChecked(dark);
		swDark.setOnCheckedChangeListener(darkListener);

		int bg = dark ? 0xFF0D0D11 : 0xFFF5F6F8;
		cCard = dark ? 0x14FFFFFF : 0xFFFFFFFF;
		cStroke = dark ? 0x1FFFFFFF : 0xFFE6E8EE;
		cText = dark ? 0xFF8A8A96 : 0xFF1A1A1C;
		cSub = dark ? 0xFF8A8A96 : 0xFF6E6E78;

		rootView.setBackgroundColor(bg);
		UiTheme.applySystemBars(this);
		navBar.setBackgroundColor(dark ? 0xFF101015 : 0xFFFFFFFF);
		topDivider.setBackgroundColor(dark ? 0x14FFFFFF : 0xFFE8E8EE);

		((TextView) findViewById(R.id.select_count)).setTextColor(cText);
		((TextView) findViewById(R.id.select_count_book)).setTextColor(cText);
		((TextView) findViewById(R.id.select_delete)).setTextColor(0xFFFF6B6B);
		((TextView) findViewById(R.id.select_all)).setTextColor(0xFFFF6B6B);
		((TextView) findViewById(R.id.select_delete_book)).setTextColor(0xFFFF6B6B);
		((TextView) findViewById(R.id.select_cancel)).setTextColor(cSub);
		((TextView) findViewById(R.id.select_cancel_book)).setTextColor(cSub);
		fast = UiTheme.fastMode(this);
		ArchiveImporter.FAST = fast;
		ArchiveImporter.THREADS = fast ? UiTheme.fastThreads(this) : 2;
		swFast.setOnCheckedChangeListener(null);
		swFast.setChecked(fast);
		swFast.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
			@Override
			public void onCheckedChanged(android.widget.CompoundButton b, boolean checked) {
				getSharedPreferences("ekmhckq", 0).edit().putBoolean("fast_mode", checked).apply();
				ArchiveImporter.FAST = checked;
				ArchiveImporter.THREADS = checked ? UiTheme.fastThreads(MainActivity.this) : 2;
				tvThreadsValue.setText(checked
						? UiTheme.fastThreads(MainActivity.this) + " ›" : "2（固定）");
				animateThreadRow(checked);
			}
		});
		tvFast.setTextColor(cText);
		tvFastDesc.setTextColor(cSub);
		findViewById(R.id.row_fast).setBackground(cardBg());
		tvThreads.setTextColor(cText);
		tvThreadsValue.setTextColor(cSub);
		tvThreadsValue.setText(fast ? UiTheme.fastThreads(this) + " ›" : "2（固定）");
		findViewById(R.id.row_threads).setBackground(cardBg());
		tvBg.setTextColor(cText);
		tvBgValue.setTextColor(cSub);
		findViewById(R.id.row_bg).setBackground(cardBg());
		((TextView) findViewById(R.id.tv_translate)).setTextColor(cText);
		((TextView) findViewById(R.id.tv_translate_desc)).setTextColor(cSub);
		findViewById(R.id.row_translate).setBackground(cardBg());
		try {
			View rt = findViewById(R.id.row_translated);
			if (rt != null) rt.setBackground(cardBg());
			TextView tvTr = (TextView) findViewById(R.id.tv_translated);
			TextView tvTrDesc = (TextView) findViewById(R.id.tv_translated_desc);
			TextView tvTrVal = (TextView) findViewById(R.id.tv_translated_value);
			if (tvTr != null) tvTr.setTextColor(cText);
			if (tvTrDesc != null) tvTrDesc.setTextColor(cSub);
			if (tvTrVal != null) tvTrVal.setTextColor(cSub);
		} catch (Throwable ignored) { }
		((TextView) findViewById(R.id.tv_update)).setTextColor(cText);
		((TextView) findViewById(R.id.tv_update_value)).setTextColor(cSub);
		((TextView) findViewById(R.id.tv_update_hint)).setTextColor(cSub);
		findViewById(R.id.row_update).setBackground(cardBg());
		((TextView) findViewById(R.id.tv_notice)).setTextColor(cText);
		((TextView) findViewById(R.id.tv_notice_value)).setTextColor(cSub);
		findViewById(R.id.row_notice).setBackground(cardBg());
		applyBackground();
		findViewById(R.id.row_threads).setVisibility(fast ? View.VISIBLE : View.GONE);

		tvTheme.setTextColor(cText);
		tvQr.setTextColor(cText);
		tvQrMore.setTextColor(cSub);
		findViewById(R.id.row_theme_settings).setBackground(cardBg());
		findViewById(R.id.row_qr).setBackground(cardBg());

		((Button) findViewById(R.id.btn_new_book)).setTextColor(UiTheme.buttonText(this));
		((Button) findViewById(R.id.btn_new_book)).setBackground(buttonBg());
		((Button) findViewById(R.id.btn_pick)).setTextColor(cText);
		((Button) findViewById(R.id.btn_pick)).setBackground(buttonBg());
		((TextView) findViewById(R.id.tv_status)).setTextColor(cSub);
		((TextView) findViewById(R.id.tv_empty)).setTextColor(cSub);
		((TextView) findViewById(R.id.tv_no_book)).setTextColor(cSub);

		selectTab(currentTab);
	}

	private android.graphics.drawable.GradientDrawable cardBg() {
		android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
		g.setCornerRadius(dp(16));
		g.setColor(cCard);
		g.setStroke(dp(1), cStroke);
		return g;
	}

	private android.graphics.drawable.GradientDrawable buttonBg() {
		android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
		g.setCornerRadius(dp(14));
		g.setColor(dark ? 0x1AFFFFFF : 0xFFEDF0F5);
		g.setStroke(dp(1), cStroke);
		return g;
	}

	// ==================== 册 ====================

	/** 有多少个已导入的压缩包（有文件的目录数） */
	private int countImported() {
		File root = new File(getFilesDir(), "imported");
		File[] ds = root.listFiles();
		int n = 0;
		if (ds == null) return 0;
		for (File d : ds) {
			File[] fs = d.listFiles();
			if (fs == null) continue;
			for (File f : fs) {
				if (f.isFile()) { n++; break; }
			}
		}
		return n;
	}

	private void loadBooks() {
		final List<BookStore.Book> books = BookStore.load(this);
		ListView lv = (ListView) findViewById(R.id.lv_books);
		TextView none = (TextView) findViewById(R.id.tv_no_book);

		((Button) findViewById(R.id.btn_new_book)).setTextColor(UiTheme.buttonText(this));
		none.setTextColor(cSub);

		boolean noContent = countImported() == 0;
		none.setText(noContent
				? "还没有导入任何内容\n先到「导入」添加压缩包或图片"
				: "还没有册，点上面「新建册」");
		none.setVisibility(books.isEmpty() ? View.VISIBLE : View.GONE);
		lv.setVisibility(books.isEmpty() ? View.GONE : View.VISIBLE);

		setHeader("册", books.size() + " 本");
		lv.setAdapter(new BaseAdapter() {
			@Override
			public int getCount() {
				return books.size();
			}

			@Override
			public Object getItem(int position) {
				return books.get(position);
			}

			@Override
			public long getItemId(int position) {
				return position;
			}

			@Override
			public View getView(int position, View convert, ViewGroup parent) {
				View v = convert == null
						? getLayoutInflater().inflate(R.layout.item_book, parent, false) : convert;
				BookStore.Book b = books.get(position);
				View dim = v.findViewById(R.id.book_dim);
				if (dim != null) {
					if (dark) {
						android.graphics.drawable.GradientDrawable g =
								new android.graphics.drawable.GradientDrawable();
						g.setCornerRadius(dp(10));
						g.setColor(0x73000000);
						dim.setBackground(g);
						dim.setVisibility(View.VISIBLE);
					} else {
						dim.setVisibility(View.GONE);
					}
				}
				v.setBackground(cardBg());
				v.setForeground(selBooks.contains(position) ? pickedOutline() : null);
				((TextView) v.findViewById(R.id.book_name)).setText(b.name);
				((TextView) v.findViewById(R.id.book_name)).setTextColor(cText);
				((TextView) v.findViewById(R.id.book_info)).setText(b.dirs.size() + " 章");

				ImageView cover = (ImageView) v.findViewById(R.id.book_cover);
				bindCover(cover, b);
				return v;
			}
		});

		lv.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
			@Override
			public void onItemClick(android.widget.AdapterView<?> p, View v, int pos, long id) {
				if (selectingBooks) {
					toggleBook(pos);
					return;
				}
				BookStore.Book b = books.get(pos);
				Intent i = new Intent(MainActivity.this, BookDetailActivity.class);
				i.putExtra("dirs", b.dirs.toArray(new String[0]));
				i.putExtra("title", b.name);
				i.putExtra("bookIndex", pos);
				startActivity(i);
			}
		});

		lv.setOnItemLongClickListener(new android.widget.AdapterView.OnItemLongClickListener() {
			@Override
			public boolean onItemLongClick(android.widget.AdapterView<?> p, View v, int pos, long id) {
				final int index = pos;
				showBookMenu(index);
				return true;
			}
		});
	}

	/** 册封面 = 第一册第一张图 */
	private void bindCover(final ImageView iv, final BookStore.Book b) {
		final String key = b.dirs.get(0);
		iv.setTag(key);
		iv.setImageBitmap(null);

		pool.execute(new Runnable() {
			@Override
			public void run() {
				final Bitmap bmp = firstImageBitmap(key);
				if (bmp == null) return;
				ui.post(new Runnable() {
					@Override
					public void run() {
						if (key.equals(iv.getTag())) iv.setImageBitmap(bmp);
					}
				});
			}
		});
	}

	private Bitmap firstImageBitmap(String dirPath) {
		File dir = new File(dirPath);
		File[] fs = dir.listFiles();
		if (fs == null) return null;
		List<File> all = new ArrayList<File>();
		for (File f : fs) if (f.isFile() && !f.getName().startsWith(".")) all.add(f);
		if (all.isEmpty()) return null;
		Collections.sort(all, NaturalOrder.INSTANCE);
		File first = all.get(0);

		File thumb = new File(new File(getFilesDir(), "thumbs"), dir.getName() + "/" + first.getName() + ".jpg");
		Bitmap cached = decodeSmall(thumb);
		return cached != null ? cached : decodeSmall(first);
	}

	private Bitmap decodeSmall(File f) {
		try {
			BitmapFactory.Options o = new BitmapFactory.Options();
			o.inJustDecodeBounds = true;
			BitmapFactory.decodeFile(f.getAbsolutePath(), o);
			if (o.outWidth <= 0) return null;
			int sample = 1;
			while (o.outWidth / (sample * 2) >= 120) sample *= 2;
			BitmapFactory.Options o2 = new BitmapFactory.Options();
			o2.inSampleSize = sample;
			o2.inPreferredConfig = Bitmap.Config.RGB_565;
			return BitmapFactory.decodeFile(f.getAbsolutePath(), o2);
		} catch (Throwable t) {
			return null;
		}
	}

	/** 册的深色玻璃菜单 */
	private void showBookMenu(final int index) {
		final android.app.Dialog d = new android.app.Dialog(this);
		d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
		View v = getLayoutInflater().inflate(R.layout.dialog_menu, null);
		v.findViewById(R.id.menu_card).setBackground(cardBg());

		String[] labels = {"重命名", "多选删除", "删除"};
		int[] ids = {R.id.menu_1, R.id.menu_2, R.id.menu_3};
		for (int i = 0; i < ids.length; i++) {
			TextView tv = (TextView) v.findViewById(ids[i]);
			tv.setText(labels[i]);
			tv.setTextColor(i == 2 ? 0xFFFF6B6B : cText);
			final int which = i;
			tv.setOnClickListener(new View.OnClickListener() {
				@Override
				public void onClick(View x) {
					d.dismiss();
					if (which == 0) renameBook(index);
					else if (which == 1) enterBookSelect(index);
					else deleteBook(index);
				}
			});
		}

		d.setContentView(v);
		android.view.Window w = d.getWindow();
		if (w != null) {
			w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
			w.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.86f),
					android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
		}
		d.show();
	}

	private void renameBook(final int index) {
		final List<BookStore.Book> all = BookStore.load(this);
		if (index < 0 || index >= all.size()) return;

		UiDialog.input(this, "重命名", "册的名称", all.get(index).name, "保存",
				new UiDialog.OnText() {
					@Override
					public void onText(String text) {
						all.get(index).name = text.isEmpty() ? "未命名" : text;
						BookStore.save(MainActivity.this, all);
						loadBooks();
					}
				});
	}

	private void deleteBook(final int index) {
		final List<BookStore.Book> all = BookStore.load(this);
		if (index < 0 || index >= all.size()) return;
		BookStore.Book b = all.get(index);

		confirm("删除这一册？", b.name + "（只删除组合，不会删图片）", "删除", new Runnable() {
			@Override
			public void run() {
				all.remove(index);
				BookStore.save(MainActivity.this, all);
				loadBooks();
			}
		});
	}

	// ==================== 已导入 ====================

	/** 读章节来源名，没有则用目录名 */
	private static String readName(File dir) {
		File f = new File(dir, ".name");
		if (f.isFile()) {
			try {
				byte[] b = new byte[(int) f.length()];
				java.io.FileInputStream in = new java.io.FileInputStream(f);
				try {
					int off = 0;
					while (off < b.length) {
						int r = in.read(b, off, b.length - off);
						if (r <= 0) break;
						off += r;
					}
				} finally {
					in.close();
				}
				String s = new String(b, "UTF-8").trim();
				if (!s.isEmpty()) return s;
			} catch (Exception ignored) {
			}
		}
		return dir.getName();
	}

	private void loadImages() {
		archives.clear();

		// 已被某个册引用的章节不再出现在「已导入」
		java.util.Set<String> used = new java.util.HashSet<String>();
		for (BookStore.Book b : BookStore.load(this)) {
			used.addAll(b.dirs);
		}

		File root = new File(getFilesDir(), "imported");
		File[] dirs = root.listFiles();
		if (dirs != null) {
			Arrays.sort(dirs, new Comparator<File>() {
				@Override
				public int compare(File a, File b) {
					return Long.compare(b.lastModified(), a.lastModified());
				}
			});
			for (File d : dirs) {
				if (!d.isDirectory()) continue;
				if (used.contains(d.getAbsolutePath())) continue;
				File[] fs = d.listFiles();
				if (fs == null || fs.length == 0) continue;

				List<File> all = new ArrayList<File>();
				for (File f : fs) {
					if (f.isFile() && !f.getName().startsWith(".")) all.add(f);
				}
				if (all.isEmpty()) continue;
				java.util.Collections.sort(all, NaturalOrder.INSTANCE);

				archives.add(new Archive(d, all.get(0), all.size(), readName(d)));
			}
		}
		empty.setVisibility(archives.isEmpty() ? View.VISIBLE : View.GONE);
		grid.setVisibility(archives.isEmpty() ? View.GONE : View.VISIBLE);
		((BaseAdapter) grid.getAdapter()).notifyDataSetChanged();
		if (pageImported.getVisibility() == View.VISIBLE) {
			setHeader("已导入", archives.size() + " 个");
		}
	}

	private final class ArchiveAdapter extends BaseAdapter {

		@Override
		public int getCount() {
			return archives.size();
		}

		@Override
		public Object getItem(int position) {
			return archives.get(position);
		}

		@Override
		public long getItemId(int position) {
			return position;
		}

		@Override
		public View getView(final int position, View convert, ViewGroup parent) {
			View v = convert == null
					? getLayoutInflater().inflate(R.layout.item_archive, parent, false) : convert;
			Archive item = archives.get(position);

			ImageView cover = (ImageView) v.findViewById(R.id.iv_cover);
			TextView name = (TextView) v.findViewById(R.id.tv_name);
			TextView count = (TextView) v.findViewById(R.id.tv_count);

			name.setText(item.name);
			count.setText(item.count + " 张");

			boolean picked = selItems.contains(position);

			// 深色模式下所有预览图都压暗；选中时压得更深
			// 深色用圆角深色底：既遮住角，又让 clipToOutline 继续裁圆角
			View coverBox = v.findViewById(R.id.cover_box);
			// 卡片底色跟页面一致，避免图片圆角外出现白边
			android.graphics.drawable.GradientDrawable boxBg =
					new android.graphics.drawable.GradientDrawable();
			boxBg.setCornerRadius(dp(14));
			boxBg.setColor(dark ? 0xFF0D0D11 : 0xFFF5F6F8);
			coverBox.setBackground(boxBg);

			View dim = v.findViewById(R.id.cover_dim);
			int dimColor = picked ? 0xB3000000 : (dark ? 0x73000000 : 0x26000000);
			android.graphics.drawable.GradientDrawable g =
					new android.graphics.drawable.GradientDrawable();
			g.setCornerRadius(dp(14));
			g.setColor(dimColor);
			dim.setBackground(g);
			dim.setVisibility(View.VISIBLE);

			cover.setAlpha(1f);
			cover.clearColorFilter();
			name.setAlpha(picked ? 0.4f : 1f);
			name.setBackgroundColor(0x00000000);
			name.setTextColor(dark ? 0xFF8A8A96 : 0xFF6E6E78);
			name.setTextColor(dark ? 0xFF8A8A96 : 0xFF6E6E78);

			final ImageView iv = cover;
			final File coverFile = item.cover;
			final String key = coverFile.getAbsolutePath();
			iv.setTag(key);
			Bitmap b = cache.get(key);
			if (b != null) {
				iv.setImageBitmap(b);
			} else {
				iv.setImageBitmap(null);
				pool.execute(new Runnable() {
					@Override
					public void run() {
						final Bitmap nb = decode(coverFile, 360);
						if (nb == null) return;
						cache.put(key, nb);
						ui.post(new Runnable() {
							@Override
							public void run() {
								if (key.equals(iv.getTag())) iv.setImageBitmap(nb);
							}
						});
					}
				});
			}
			return link(v, item, position, picked);
		}

		private View link(View v, final Archive item, final int position, boolean picked) {
			v.setBackgroundColor(0x00000000);
			v.setForeground(picked ? pickedOutline() : null);

			v.setOnClickListener(new View.OnClickListener() {
				@Override
				public void onClick(View x) {
					if (selecting) {
						toggleItem(position);
						return;
					}
					Intent i = new Intent(MainActivity.this, ReaderActivity.class);
					i.putExtra("dir", item.dir.getAbsolutePath());
					i.putExtra("index", 0);
					i.putExtra("title", item.name);
					startActivity(i);
				}
			});

			v.setOnLongClickListener(new View.OnLongClickListener() {
				@Override
				public boolean onLongClick(View x) {
					if (!selecting) enterSelect(position);
					return true;
				}
			});
			return v;
		}
	}

	private Bitmap decode(File f, int target) {
		try {
			BitmapFactory.Options o = new BitmapFactory.Options();
			o.inJustDecodeBounds = true;
			BitmapFactory.decodeFile(f.getAbsolutePath(), o);
			if (o.outWidth <= 0) return null;
			int sample = 1;
			while (o.outWidth / (sample * 2) >= target) sample *= 2;
			BitmapFactory.Options o2 = new BitmapFactory.Options();
			o2.inSampleSize = sample;
			o2.inPreferredConfig = Bitmap.Config.RGB_565;
			return BitmapFactory.decodeFile(f.getAbsolutePath(), o2);
		} catch (Throwable t) {
			return null;
		}
	}

	@Override
	protected void onResume() {
		super.onResume();
		try {
			if (getSharedPreferences("ekmhckq", 0).getBoolean("theme_dirty", false)) {
				getSharedPreferences("ekmhckq", 0).edit().putBoolean("theme_dirty", false).apply();
				recreate();
				return;
			}
		} catch (Throwable ignored) { }
		if (pageBook != null && pageBook.getVisibility() == View.VISIBLE) loadBooks();
		loadImages();
		updateDockTaskState();
		updateTranslatedLabel();
	}

	@Override
	protected void onDestroy() {
		try { TranslateTaskManager.removeListener(taskListener); } catch (Throwable ignored) { }
		if (pool != null) pool.shutdownNow();
		if (cache != null) cache.evictAll();
		super.onDestroy();
	}

	private int dp(int v) {
		return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
	}

	/** 静默检查更新：界面上没有入口，只有发现新版本才弹一次 */
	private void checkUpdateSilently() {
		UpdateChecker.checkAsync(this, new UpdateChecker.OnResult() {
			@Override
			public void onUpdate(final String latestVersion, final String url) {
				runOnUiThread(new Runnable() {
					@Override
					public void run() {
						showUpdateDialog(latestVersion, url);
					}
				});
			}
		});
	}

	private void showUpdateDialog(final String latestVersion, final String url) {
		if (isFinishing()) return;
		final android.app.Dialog d = new android.app.Dialog(this);
		d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
		View v = getLayoutInflater().inflate(R.layout.dialog_confirm, null);
		v.findViewById(R.id.confirm_card).setBackground(cardBg());
		TextView title = (TextView) v.findViewById(R.id.confirm_title);
		TextView msg = (TextView) v.findViewById(R.id.confirm_msg);
		TextView cancel = (TextView) v.findViewById(R.id.confirm_cancel);
		TextView ok = (TextView) v.findViewById(R.id.confirm_ok);
		title.setTextColor(cText);
		msg.setTextColor(cSub);
		cancel.setTextColor(cSub);
		ok.setTextColor(cText);

		title.setText("发现新版本");
		msg.setText("当前版本 " + UpdateChecker.currentVersion(this)
				+ "，线上版本 " + latestVersion + "。\n是否下载新版本？");
		cancel.setText("以后再说");
		ok.setText("去下载");

		cancel.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View x) {
				UpdateChecker.skip(MainActivity.this, latestVersion);
				d.dismiss();
			}
		});
		ok.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View x) {
				try {
					startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,
							android.net.Uri.parse(url)));
				} catch (Throwable ignored) {
				}
				d.dismiss();
			}
		});

		d.setContentView(v);
		android.view.Window w = d.getWindow();
		if (w != null) {
			w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
			w.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.86f),
					android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
		}
		d.show();
	}


	/** 手动检查更新（设置页入口） */
	private void manualCheckUpdate() {
		final TextView value = (TextView) findViewById(R.id.tv_update_value);
		value.setText("检查中…");
		Toast.makeText(this, "正在检查，需联网访问 GitHub（国内请开 VPN）", Toast.LENGTH_SHORT).show();

		UpdateChecker.checkNow(this, new UpdateChecker.ManualCallback() {
			@Override
			public void onResult(final boolean ok, final String latestVersion,
								 final String url, final String currentVersion) {
				runOnUiThread(new Runnable() {
					@Override
					public void run() {
						TextView v = (TextView) findViewById(R.id.tv_update_value);
						if (!ok) {
							if (latestVersion != null) {
								v.setText("已是最新 " + currentVersion + " ›");
								Toast.makeText(MainActivity.this, "已是最新版本 " + currentVersion,
										Toast.LENGTH_SHORT).show();
							} else {
								v.setText("检查失败，重试 ›");
								Toast.makeText(MainActivity.this,
										"检查失败：请确认已联网并开启 VPN", Toast.LENGTH_LONG).show();
							}
							return;
						}
						v.setText("发现 " + latestVersion + " ›");
						showUpdateDialog(latestVersion, url);
					}
				});
			}
		});
	}

}
