package com.ekmhckq.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.graphics.drawable.AnimatedImageDrawable;
import android.graphics.drawable.Drawable;
import android.media.MediaPlayer;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.SeekBar;
import android.widget.MediaController;
import android.widget.TextView;
import android.widget.VideoView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 条漫阅读器：上下拼接连续滚动。
 * 功能对应图一：上一章 / 进度条 / 下一章 + 目录 / 夜间 / 设置
 * （顶栏、悬浮按钮、"订阅更新"已按要求去掉）
 */
public class ReaderActivity extends Activity {

	private final List<File> archives = new ArrayList<File>();   // 所有压缩包（= 章节）
	private final List<File> pages = new ArrayList<File>();
	private List<File> originalPages = null;   // 翻译前的原始页面
	private boolean translated = false;
	private final List<Integer> heights = new ArrayList<Integer>();
	private final List<int[]> sizes = new ArrayList<int[]>(); // [w,h]
	private final Handler ui = new Handler(Looper.getMainLooper());

	private LruCache<String, Bitmap> cache;
	private LruCache<String, Bitmap> previews;
	private boolean FAST = false;
	private ExecutorService thumbPool;   // 小图：只解 360px 并落盘
	private ExecutorService fullPool;    // 大图：当前页高清
	private ListView list;
	private SeekBar seek;
	private TextView indicator;
	private View panelCtrl, panelNav;
	private TextView loading;
	private View overlay;
	private android.widget.ProgressBar barLoading;
	private TextView loadingPct;
	private ExecutorService prepPool;
	private int loadToken = 0;
	private int width;
	private int chapter = 0;
	private String bookTitle;
	private boolean bookMode;
	private boolean chapterReset;   // 刚切章：进度条锁 0，直到本章加载完
	private boolean night = true;
	private boolean dragging = false;
	private boolean autoPlaying = false;
	private int autoSpeed = 2;              // 每帧滚动像素（1≈60px/s）
	private TextView navAuto;
	private View ivBack;
	private boolean chromeVisible = true;
	private final Handler autoHandler = new Handler(Looper.getMainLooper());
	private final Runnable autoTick = new Runnable() {
		@Override
		public void run() {
			if (!autoPlaying) return;
			list.scrollListBy(autoSpeed);
			if (!list.canScrollVertically(1)) {
				stopAuto();
				return;
			}
			autoHandler.postDelayed(this, 16);
		}
	};

	@Override
	protected void onCreate(Bundle savedInstanceState) {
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
		setContentView(R.layout.activity_reader);

		// 「翻译」按钮：仅在设置里开启「屏幕翻译（实验性）」后显示
		final View navTranslate = findViewById(R.id.nav_translate);
		if (navTranslate != null) {
			boolean on = getSharedPreferences("ekmhckq", 0)
					.getBoolean("translate_enabled", false);
			navTranslate.setVisibility(on ? View.VISIBLE : View.GONE);
			navTranslate.setOnClickListener(new View.OnClickListener() {
				@Override
				public void onClick(View v) {
					openTranslator();
				}
			});
		}

		list = (ListView) findViewById(R.id.lv_pages);
		seek = (SeekBar) findViewById(R.id.seek);
		indicator = null;
		panelCtrl = findViewById(R.id.panel_ctrl);
		panelNav = findViewById(R.id.panel_nav);
		loading = (TextView) findViewById(R.id.tv_loading);
		overlay = findViewById(R.id.overlay_loading);
		barLoading = (android.widget.ProgressBar) findViewById(R.id.bar_loading);
		loadingPct = (TextView) findViewById(R.id.tv_loading_pct);
		prepPool = Executors.newSingleThreadExecutor();
		width = getResources().getDisplayMetrics().widthPixels;

		cache = new LruCache<String, Bitmap>((int) (Runtime.getRuntime().maxMemory() / 1024 / 6)) {
			@Override
			protected int sizeOf(String key, Bitmap value) {
				return value.getByteCount() / 1024;
			}
		};
		previews = new LruCache<String, Bitmap>((int) (Runtime.getRuntime().maxMemory() / 1024 / 10)) {
			@Override
			protected int sizeOf(String key, Bitmap value) {
				return value.getByteCount() / 1024;
			}
		};
		FAST = UiTheme.fastMode(this);
		thumbPool = Executors.newFixedThreadPool(FAST ? UiTheme.fastThreads(this) : 2);
		fullPool = Executors.newFixedThreadPool(1);

		bookTitle = getIntent().getStringExtra("title");
		bookMode = getIntent().getStringArrayExtra("dirs") != null;
		loadArchives(getIntent().getStringExtra("dir"));
		if (archives.isEmpty()) {
			toast("没有可读内容");
			finish();
			return;
		}

		list.setAdapter(new PageAdapter());
		list.setOnScrollListener(new AbsListView.OnScrollListener() {
			@Override
			public void onScrollStateChanged(AbsListView v, int s) {
			}

			@Override
			public void onScroll(AbsListView v, int first, int visible, int total) {
				if (chapterReset) {
					seek.setProgress(0);
				} else if (total > 0 && !dragging) {
					// 到底且已经滚动过才拉满；新章 first=0 时保持 0
					boolean atEnd = v.getLastVisiblePosition() >= total - 1;
					seek.setProgress(atEnd && first > 0 ? seek.getMax() : first);
				}
				prefetchRange(first, first + visible + 4);
			}
		});

		seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
			@Override
			public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
				if (fromUser) liveJump(p);
			}

			@Override
			public void onStartTrackingTouch(SeekBar sb) {
				dragging = true;
			}

			@Override
			public void onStopTrackingTouch(SeekBar sb) {
				dragging = false;
				jumpTo(sb.getProgress());
			}
		});

		if (!bookMode) {
			// 单章阅读：没有章节可切换，隐藏按钮让进度条占满
			findViewById(R.id.btn_prev_chapter).setVisibility(View.GONE);
			findViewById(R.id.btn_next_chapter).setVisibility(View.GONE);
		}

		findViewById(R.id.btn_prev_chapter).setOnClickListener(v -> switchChapter(-1));
		findViewById(R.id.btn_next_chapter).setOnClickListener(v -> switchChapter(1));
		navAuto = (TextView) findViewById(R.id.nav_auto);
		findViewById(R.id.nav_night).setOnClickListener(v -> toggleNight());
		findViewById(R.id.nav_auto).setOnClickListener(v -> toggleAuto());
		findViewById(R.id.nav_speed).setOnClickListener(v -> pickSpeed());
		ivBack = findViewById(R.id.iv_back);
		ivBack.setOnClickListener(v -> finish());
		setupTapToggle();

		openChapter(chapter);

		if (getIntent().getBooleanExtra("showTranslated", false)) {
			list.post(new Runnable() {
				@Override public void run() { openTranslator(); }
			});
		}

		int page = getIntent().getIntExtra("page", 0);
		if (page > 0) {
			final int target = page;
			list.post(new Runnable() {
				@Override
				public void run() {
					list.setSelectionFromTop(target, 0);
				}
			});
		}
	}

	@Override
	protected void onPause() {
		super.onPause();
		saveProgress();
	}

	/** 记录册的阅读位置（章 + 页） */
	private void saveProgress() {
		if (bookTitle == null || archives.isEmpty()) return;
		try {
			int pos = list.getFirstVisiblePosition();
			getSharedPreferences("ekmhckq", 0).edit()
					.putString("book_progress_" + bookTitle, chapter + "|" + pos)
					.apply();
		} catch (Throwable ignored) {
		}
	}

	/**
	 * 轻点阅读区：显示/隐藏 底部控制栏 + 左上角返回键。
	 * 用 GestureDetector 判定"轻点"，上下滑动不会触发。
	 */
	private void setupTapToggle() {
		final android.view.GestureDetector gd = new android.view.GestureDetector(this,
				new android.view.GestureDetector.SimpleOnGestureListener() {
					@Override
					public boolean onDown(android.view.MotionEvent e) {
						return true;
					}

					@Override
					public boolean onSingleTapUp(android.view.MotionEvent e) {
						toggleChrome();
						return true;
					}
				});
		list.setOnTouchListener(new View.OnTouchListener() {
			private float downY;
			private int downFirst;

			@Override
			public boolean onTouch(View v, android.view.MotionEvent event) {
				gd.onTouchEvent(event);

				if (bookMode) {
					if (event.getAction() == android.view.MotionEvent.ACTION_DOWN) {
						downY = event.getY();
						downFirst = list.getFirstVisiblePosition();
					} else if (event.getAction() == android.view.MotionEvent.ACTION_UP) {
						float dy = downY - event.getY();   // >0：手指向上滑（继续往下翻）
						boolean noScroll = list.getFirstVisiblePosition() == downFirst;
						if (dy > dp(50) && noScroll && isAtEnd()) {
							if (chapter < archives.size() - 1) {
								openChapter(chapter + 1);
							} else {
								toast("已经是最后一章");
							}
						}
					}
				}
				return false;   // 不吞事件，列表照常滚动
			}
		});
	}

	/** 切换界面元素：返回键左移淡出，控制栏下移淡出 */
	private void toggleChrome() {
		chromeVisible = !chromeVisible;

		int first = list.getFirstVisiblePosition();
		View child = list.getChildAt(0);
		int top = child == null ? 0 : child.getTop();

		if (chromeVisible) showChrome(); else hideChrome();

		list.setSelectionFromTop(first, top);
	}

	private static final long DURATION = 260L;

	private void hideChrome() {
		list.setPadding(0, 0, 0, 0);   // 控制栏不在了，底部不再留空
		ivBack.animate().translationX(-dp(80)).alpha(0f).setDuration(DURATION)
				.withEndAction(new Runnable() {
					@Override
					public void run() {
						ivBack.setVisibility(View.GONE);
						ivBack.setTranslationX(0f);
						ivBack.setAlpha(1f);
					}
				}).start();

		slideOut(panelCtrl);
		slideOut(panelNav);
	}

	private void slideOut(final View v) {
		v.animate().translationY(dp(160)).alpha(0f).setDuration(DURATION)
				.withEndAction(new Runnable() {
					@Override
					public void run() {
						v.setVisibility(View.GONE);
						v.setTranslationY(0f);
						v.setAlpha(1f);
					}
				}).start();
	}

	private void showChrome() {
		list.setPadding(0, 0, 0, dp(104));  // 给浮层让出位置
		ivBack.animate().cancel();
		ivBack.setVisibility(View.VISIBLE);
		ivBack.setTranslationX(-dp(80));
		ivBack.setAlpha(0f);
		ivBack.animate().translationX(0f).alpha(1f).setDuration(DURATION).start();

		slideIn(panelCtrl);
		slideIn(panelNav);
	}

	private void slideIn(View v) {
		v.animate().cancel();
		v.setVisibility(View.VISIBLE);
		v.setTranslationY(dp(160));
		v.setAlpha(0f);
		v.animate().translationY(0f).alpha(1f).setDuration(DURATION).start();
	}

	private int dp(int v) {
		return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
	}

	// ==================== 章节 ====================

	private void loadArchives(String dir) {
		// 从「册」进入：按用户选择的顺序排列章节
		String[] bookDirs = getIntent().getStringArrayExtra("dirs");
		if (bookDirs != null && bookDirs.length > 0) {
			for (String d : bookDirs) {
				File f = new File(d);
				if (f.isDirectory()) archives.add(f);
			}
			int start = getIntent().getIntExtra("start", 0);
			if (start > 0 && start < archives.size()) chapter = start;
			return;
		}

		File parent = dir == null ? null : new File(dir).getParentFile();
		if (parent == null) parent = new File(getFilesDir(), "imported");
		File[] ds = parent.listFiles();
		if (ds == null) return;
		List<File> all = new ArrayList<File>();
		for (File d : ds) {
			if (!d.isDirectory()) continue;
			File[] inner = d.listFiles();
			boolean hasFile = false;
			if (inner != null) {
				for (File f : inner) if (f.isFile()) { hasFile = true; break; }
			}
			if (hasFile) all.add(d);
		}
		Collections.sort(all, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
		archives.addAll(all);
		for (int i = 0; i < archives.size(); i++) {
			if (dir != null && archives.get(i).getAbsolutePath().equals(dir)) {
				chapter = i;
				break;
			}
		}
	}

	/** 当前是否已经翻到本章最底 */
	private boolean isAtEnd() {
		int total = list.getAdapter() == null ? 0 : list.getAdapter().getCount();
		return total > 0 && list.getLastVisiblePosition() >= total - 1;
	}

	private void switchChapter(int delta) {
		int n = chapter + delta;
		if (n < 0 || n >= archives.size()) {
			toast(delta < 0 ? "已经是第一章" : "已经是最后一章");
			return;
		}
		openChapter(n);
	}

	private void openChapter(int index) {
		chapter = index;
		pages.clear();
		heights.clear();
		sizes.clear();
		File[] fs = archives.get(index).listFiles();
		if (fs != null) {
			for (File f : fs) {
				if (f.isFile() && !f.getName().startsWith(".")) pages.add(f);
			}
			Collections.sort(pages, NaturalOrder.INSTANCE);
		}
		for (File f : pages) {
			int[] wh = measureSize(f);
			sizes.add(wh);
			heights.add(scaleHeight(wh));
		}
		seek.setMax(Math.max(1, pages.size() - 1));
		chapterReset = true;
		seek.setProgress(0);
		((BaseAdapter) list.getAdapter()).notifyDataSetChanged();

		// 立即把列表拉回顶部，避免旧滚动位置把进度条算回去
		list.post(new Runnable() {
			@Override
			public void run() {
				list.setSelection(0);
				seek.setProgress(0);
			}
		});

		prepareChapter();
	}

	/**
	 * 拖动时实时跳转：立刻定位，不清空画面。
	 * 目标页若有预览图会先显示，全清版随后异步替换，所以不会黑屏。
	 */
	private void liveJump(int position) {
		if (pages.isEmpty()) return;
		int p = Math.max(0, Math.min(pages.size() - 1, position));
		list.setSelectionFromTop(p, 0);

		final File f = pages.get(p);
		final String key = f.getAbsolutePath();
		ensurePreview(f);
		if (cache.get(key) == null) {
			fullPool.execute(new Runnable() {
				@Override
				public void run() {
					final Bitmap b = decode(f, width);
					if (b == null) return;
					cache.put(key, b);
					ui.post(new Runnable() {
						@Override
						public void run() {
							((BaseAdapter) list.getAdapter()).notifyDataSetChanged();
						}
					});
				}
			});
		}
	}

	/** 松手：把目标页换成全清图 */
	/** 跳页：先把目标页解出来，再定位，避免跳过去是黑的 */
	private void jumpTo(int position) {
		if (pages.isEmpty()) return;
		int p = Math.max(0, Math.min(pages.size() - 1, position));

		File f = pages.get(p);
		String key = f.getAbsolutePath();
		if (cache.get(key) == null) {
			Bitmap b = decode(f, width);
			if (b != null) cache.put(key, b);
		}
		((BaseAdapter) list.getAdapter()).notifyDataSetChanged();
		list.setSelectionFromTop(p, 0);
		prefetch(p);
	}

	/**
	 * 准备章节：后台把所有页缩略图生成好，进度条走满后再露出列表。
	 * 缩略图有磁盘缓存，二次进入会很快。
	 */
	private void prepareChapter() {
		final int token = ++loadToken;
		final int total = pages.size();
		overlay.setVisibility(View.VISIBLE);
		barLoading.setProgress(0);
		loadingPct.setText("正在加载 0 / " + total);

		final java.util.concurrent.atomic.AtomicInteger done =
				new java.util.concurrent.atomic.AtomicInteger();
		for (int i = 0; i < total; i++) {
			final int idx = i;
			thumbPool.execute(new Runnable() {
				@Override
				public void run() {
					if (token != loadToken) return;
					thumbFor(pages.get(idx));
					final int d = done.incrementAndGet();
					ui.post(new Runnable() {
						@Override
						public void run() {
							if (token != loadToken) return;
							barLoading.setProgress(total == 0 ? 100 : d * 100 / total);
							loadingPct.setText("正在加载 " + d + " / " + total);
							if (d >= total) {
								chapterReset = false;
								list.setSelection(0);
								seek.setProgress(0);
								// 页数 <= 2 或滚动余量不足时禁用进度条：
								// 这类章节一屏就能看完，拖动会因滚不动而弹回
								int contentH = 0;
								for (int hh : heights) contentH += hh;
								final boolean scrollable = pages.size() > 2
										&& contentH - list.getHeight() > dp(40);
								seek.setEnabled(scrollable);
								seek.setAlpha(scrollable ? 1f : 0.35f);
								overlay.setVisibility(View.GONE);
								((BaseAdapter) list.getAdapter()).notifyDataSetChanged();
								list.setSelection(0);
							}
						}
					});
				}
			});
		}
	}

	/** 同步解前 3 页预览，进页面立刻有内容 */
	private void warmUp() {
		for (int i = 0; i < Math.min(3, pages.size()); i++) {
			File f = pages.get(i);
			String key = f.getAbsolutePath();
			if (previews.get(key) != null) continue;
			Bitmap b = thumbFor(f);
			if (b != null) previews.put(key, b);
		}
	}

	/** 只预取视口附近的页，滑动时优先保证这一屏有图 */
	private void prefetchRange(int from, int to) {
		int end = Math.min(pages.size(), Math.max(from, to));
		for (int i = Math.max(0, from - 1); i < end; i++) prefetchPage(i);
	}

	private void prefetchPage(int i) {
		ensurePreview(pages.get(i));
	}

	/** 后台把所有页的 360px 预览图铺进缓存（用于拖动时垫底） */
	private void prefillPreviews() {
		prefetchRange(0, 6);
	}

	/** 预取当前页附近的高清图 */
	private void prefetch(final int p) {
		for (int i = p; i <= p + 2 && i < pages.size(); i++) {
			final File f = pages.get(i);
			final String key = f.getAbsolutePath();
			if (cache.get(key) != null) continue;
			fullPool.execute(new Runnable() {
				@Override
				public void run() {
					Bitmap b = decode(f, width);
					if (b != null) cache.put(key, b);
				}
			});
		}
	}

	// ==================== 目录 / 夜间 / 设置 ====================

	private void toggleNight() {
		night = !night;
		int bg = night ? Color.BLACK : Color.WHITE;
		int bar = night ? 0xF21A1A1A : 0xF2F2F2F2;
		int fg = night ? 0xFFDDDDDD : 0xFF333333;

		findViewById(android.R.id.content).setBackgroundColor(bg);
		panelCtrl.setBackgroundColor(bar);
		panelNav.setBackgroundColor(bar);
		((TextView) findViewById(R.id.btn_prev_chapter)).setTextColor(fg);
		((TextView) findViewById(R.id.btn_next_chapter)).setTextColor(fg);
		((TextView) findViewById(R.id.nav_night)).setTextColor(fg);
		((TextView) findViewById(R.id.nav_auto)).setTextColor(fg);
		((TextView) findViewById(R.id.nav_speed)).setTextColor(fg);
		((BaseAdapter) list.getAdapter()).notifyDataSetChanged();
	}

	private void toggleAuto() {
		if (autoPlaying) {
			stopAuto();
			return;
		}
		if (!list.canScrollVertically(1)) {
			toast("已经到最后一页了");
			return;
		}
		autoPlaying = true;
		navAuto.setText(R.string.nav_pause);
		autoHandler.post(autoTick);
	}

	private void stopAuto() {
		autoPlaying = false;
		autoHandler.removeCallbacks(autoTick);
		if (navAuto != null) navAuto.setText(R.string.nav_auto);
	}

	/** 调速：每帧滚动像素数，越大越快 */
	private void pickSpeed() {
		final String[] items = {"0.5×（慢）", "1×", "1.5×", "2×（默认）", "3×", "4×（快）"};
		final int[] values = {1, 2, 3, 4, 6, 8};
		UiDialog.choice(this, "自动播放速度", items, speedIndex(), new UiDialog.OnChoice() {
			@Override
			public void onChoice(int which) {
				autoSpeed = values[which];
				toast("速度：" + items[which]);
			}
		});
	}

	private int speedIndex() {
		int[] values = {1, 2, 3, 4, 6, 8};
		for (int i = 0; i < values.length; i++) if (values[i] == autoSpeed) return i;
		return 3;
	}

	// ==================== 列表 ====================

	private static boolean isVideo(File f) {
		return f != null && ArchiveImporter.isVideoName(f.getName());
	}

	private static boolean isAnimatedImage(File f) {
		if (f == null) return false;
		String n = f.getName().toLowerCase();
		return n.endsWith(".gif") || n.endsWith(".webp") || n.endsWith(".apng");
	}

	private int[] measureSize(File f) {
		if (isVideo(f)) return new int[]{16, 9};
		BitmapFactory.Options o = new BitmapFactory.Options();
		o.inJustDecodeBounds = true;
		BitmapFactory.decodeFile(f.getAbsolutePath(), o);
		int w = Math.max(1, o.outWidth);
		int h = Math.max(1, o.outHeight);
		return new int[]{w, h};
	}

	private int scaleHeight(int[] wh) {
		return (int) ((long) width * wh[1] / wh[0]);
	}

	private final class PageAdapter extends BaseAdapter {

		@Override
		public int getCount() {
			return pages.size();
		}

		@Override
		public Object getItem(int position) {
			return pages.get(position);
		}

		@Override
		public long getItemId(int position) {
			return position;
		}

		@Override
		public View getView(int position, View convert, ViewGroup parent) {
			final File f = pages.get(position);
			final int rowH = Math.max(1, heights.get(position));
			if (isVideo(f)) {
				final VideoView vv;
				if (convert instanceof VideoView) {
					vv = (VideoView) convert;
				} else {
					vv = new VideoView(ReaderActivity.this);
					MediaController mc = new MediaController(ReaderActivity.this);
					mc.setAnchorView(vv);
					vv.setMediaController(mc);
				}
				vv.setLayoutParams(new AbsListView.LayoutParams(width, rowH));
				vv.setBackgroundColor(Color.BLACK);
				vv.setVideoPath(f.getAbsolutePath());
				vv.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
					@Override public void onPrepared(MediaPlayer mp) {
						mp.setLooping(false);
						vv.start();
					}
				});
				return vv;
			}
			ImageView iv;
			if (convert instanceof ImageView) {
				iv = (ImageView) convert;
			} else {
				iv = new ImageView(ReaderActivity.this);
				iv.setScaleType(ImageView.ScaleType.FIT_XY);
			}
			iv.setLayoutParams(new AbsListView.LayoutParams(width, rowH));
			iv.setBackgroundColor(night ? Color.BLACK : Color.WHITE);

			final String key = f.getAbsolutePath();
			iv.setTag(key);

			// 动图（GIF / WebP / APNG）：用 ImageDecoder 播放动画
			if (isAnimatedImage(f)) {
				iv.setImageDrawable(null);
				try {
					ImageDecoder.Source src = ImageDecoder.createSource(f);
					Drawable d = ImageDecoder.decodeDrawable(src, new ImageDecoder.OnHeaderDecodedListener() {
						@Override public void onHeaderDecoded(ImageDecoder dec, ImageDecoder.ImageInfo info, ImageDecoder.Source source) {
							int iw = info.getSize().getWidth();
							int ih = info.getSize().getHeight();
							if (iw > 0 && iw > width * 2) {
								dec.setTargetSize(width * 2, Math.max(1, Math.round(ih * (width * 2f) / iw)));
							}
						}
					});
					iv.setImageDrawable(d);
					if (d instanceof AnimatedImageDrawable) ((AnimatedImageDrawable) d).start();
				} catch (Throwable t) {
					iv.setImageBitmap(previews.get(key));
				}
				return iv;
			}

			Bitmap b = cache.get(key);
			if (b != null) {
				iv.setImageBitmap(b);
				return iv;
			}
			Bitmap prev = previews.get(key);
			if (prev != null) {
				iv.setImageBitmap(prev);   // 先垫缩略图，避免黑屏
			} else {
				iv.setImageBitmap(null);
				ensurePreview(f);
			}
			fullPool.execute(() -> {
				final Bitmap nb = decode(f, width);
				if (nb == null) return;
				cache.put(key, nb);
				ui.post(() -> {
					if (key.equals(iv.getTag())) iv.setImageBitmap(nb);
					if (loading != null && loading.getVisibility() == View.VISIBLE) {
						loading.setVisibility(View.GONE);
					}
				});
			});
			return iv;
		}
	}

	/** 缩略图文件：filesDir/thumbs/<章节目录>/<原文件名>.jpg */
	private File thumbFile(File f) {
		File dir = new File(new File(getFilesDir(), "thumbs"), f.getParentFile().getName());
		dir.mkdirs();
		return new File(dir, f.getName() + ".jpg");
	}

	/**
	 * 预览图：优先读磁盘缩略图（几十 KB，秒开）；
	 * 没有就用原图解一张 360px 的并写回磁盘，以后不再解 PNG。
	 */
	private Bitmap thumbFor(File f) {
		if (isVideo(f)) return null;
		try {
			File tf = thumbFile(f);
			if (tf.exists()) {
				Bitmap t = BitmapFactory.decodeFile(tf.getAbsolutePath());
				if (t != null) return t;
			}
			Bitmap src = decode(f, FAST ? 280 : 360);
			if (src == null) return null;
			FileOutputStream out = new FileOutputStream(tf);
			try {
				src.compress(Bitmap.CompressFormat.JPEG, 78, out);
			} finally {
				out.close();
			}
			return src;
		} catch (Throwable t) {
			return null;
		}
	}

	/** 确保某页有预览图（没有就排进小图线程） */
	private void ensurePreview(final File f) {
		if (isVideo(f)) return;
		final String key = f.getAbsolutePath();
		if (previews.get(key) != null) return;
		thumbPool.execute(new Runnable() {
			@Override
			public void run() {
				final Bitmap b = thumbFor(f);
				if (b == null) return;
				previews.put(key, b);
				ui.post(new Runnable() {
					@Override
					public void run() {
						((BaseAdapter) list.getAdapter()).notifyDataSetChanged();
					}
				});
			}
		});
	}

	/** targetW 下采样解码：采样率直接由已知宽度算出，不再二次解析文件头 */
	private Bitmap decode(File f, int targetW) {
		try {
			int w = sizeOf(f)[0];
			int sample = sampleFor(w, targetW);
			BitmapFactory.Options o = new BitmapFactory.Options();
			o.inSampleSize = sample;
			o.inPreferredConfig = Bitmap.Config.RGB_565;
			o.inDither = false;
			return BitmapFactory.decodeFile(f.getAbsolutePath(), o);
		} catch (Throwable t) {
			return null;
		}
	}

	private int[] sizeOf(File f) {
		int idx = pages.indexOf(f);
		return idx >= 0 ? sizes.get(idx) : measureSize(f);
	}

	/** 取 2 的幂采样率，让解码宽度不低于 target */
	private static int sampleFor(int w, int target) {
		int ratio = Math.max(1, w / Math.max(1, target));
		int sample = Integer.highestOneBit(ratio);
		return Math.max(1, sample);
	}

	@Override
	protected void onDestroy() {
		stopAuto();
		if (prepPool != null) prepPool.shutdownNow();
		if (thumbPool != null) thumbPool.shutdownNow();
		if (fullPool != null) fullPool.shutdownNow();
		if (cache != null) cache.evictAll();
		super.onDestroy();
	}

	/** 内置繁→简：当前章节逐张把繁体转成简体，再点一次切回原图 */
	private void openTranslator() {
		if (pages.isEmpty()) {
			toast("还没有可转换的页面");
			return;
		}
		if (translated && originalPages != null && !originalPages.isEmpty()) {
			pages.clear();
			pages.addAll(originalPages);
			translated = false;
			refreshPages();
			toast("已切回原图");
			return;
		}

		final List<File> src = new ArrayList<File>();
		for (File pg : pages) if (!isVideo(pg)) src.add(pg);
		if (src.isEmpty()) {
			toast("本章没有可翻译的图片");
			return;
		}
		final File chapterDir = archives.get(chapter);
		final File outDir = new File(getCacheDir(), "translated/" + chapterDir.getName());
		// 已有完整译文缓存 → 直接显示
		java.util.List<File> cached = new ArrayList<File>();
		int have = 0;
		for (File f : src) {
			File t = new File(outDir, baseName(f.getName()) + ".png");
			if (t.exists() && t.length() >= 1024) have++;
			cached.add(t);
		}
		if (have >= src.size()) {
			originalPages = new ArrayList<File>(src);
			pages.clear();
			pages.addAll(cached);
			translated = true;
			refreshPages();
			toast("已显示译文（繁→简），再点一次可切回原图");
			return;
		}
		// 深色主题进度对话框
		final android.app.Dialog d = new android.app.Dialog(this);
		d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
		View pv = getLayoutInflater().inflate(R.layout.dialog_progress, null);
		pv.findViewById(R.id.progress_card).setBackground(UiTheme.card(this));
		((android.widget.TextView) pv.findViewById(R.id.progress_title)).setTextColor(UiTheme.text(this));
		final android.widget.TextView msg = (android.widget.TextView) pv.findViewById(R.id.progress_msg);
		final android.widget.TextView pct = (android.widget.TextView) pv.findViewById(R.id.progress_pct);
		final android.widget.ProgressBar bar = (android.widget.ProgressBar) pv.findViewById(R.id.progress_bar);
		msg.setTextColor(UiTheme.sub(this));
		pct.setTextColor(UiTheme.sub(this));
		bar.setMax(src.size());
		d.setContentView(pv);
		android.view.Window w = d.getWindow();
		if (w != null) {
			w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
			w.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.86f),
					android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
		}
		d.setCancelable(false);
		d.show();

		// 「后台处理」按钮：弹窗消失但继续处理（完成后顶部横幅提示）
		final boolean[] bg = {false};
		android.widget.TextView bgBtn = (android.widget.TextView) pv.findViewById(R.id.progress_bg);
		if (bgBtn != null) {
			bgBtn.setTextColor(UiTheme.accent(this));
			bgBtn.setOnClickListener(new View.OnClickListener() {
				@Override public void onClick(View v) {
					bg[0] = true;
					try { d.dismiss(); } catch (Throwable ignored) { }
					toast("已转入后台处理，完成后会提示");
				}
			});
		}

		// 交给后台队列（串行处理），弹窗只读取进度；点「后台处理」后弹窗消失但任务继续
		final TranslateTaskManager.Task task = TranslateTaskManager.enqueue(this, chapterDir.getName(), src, outDir);
		final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
		final boolean[] finished = {false};
		Runnable tick = new Runnable() {
			@Override public void run() {
				if (finished[0]) return;
				try {
					int p = task.percent();
					bar.setIndeterminate(false);
					bar.setMax(100);
					bar.setProgress(p);
					pct.setText(p + "%");
					msg.setText("正在转换 " + task.done + "/" + task.total + "：" + task.currentName);
				} catch (Throwable ignored) { }
				if (!task.active()) {
					finished[0] = true;
					try { d.dismiss(); } catch (Throwable ignored) { }
					if (!"完成".equals(task.status)) { toast("转换失败"); return; }
					if (bg[0]) {
						TranslateDoneBanner.show(ReaderActivity.this, chapterDir.getName(), chapterDir);
						return;
					}
					try {
						List<File> outs = new ArrayList<File>();
						for (File f : src) outs.add(new File(outDir, baseName(f.getName()) + ".png"));
						originalPages = new ArrayList<File>(src);
						pages.clear();
						pages.addAll(outs);
						translated = true;
						refreshPages();
						toast("已显示译文（繁→简），再点一次可切回原图");
					} catch (Throwable ignored) { }
					return;
				}
				h.postDelayed(this, 300);
			}
		};
		h.post(tick);
	}

	/** 逐页转换（繁 → 简） */
	private void startPageTranslate(final List<File> src, final File chapterDir,
			final android.app.Dialog d, final android.widget.ProgressBar bar,
			final android.widget.TextView msg, final android.widget.TextView pct,
			final boolean[] bg) {
		new Thread(new Runnable() {
			@Override
			public void run() {
				File outDir = new File(getCacheDir(), "translated/" + chapterDir.getName());
				final List<File> outs = TranslateHelper.translateAll(ReaderActivity.this, src, outDir,
						new TranslateHelper.Progress() {
							@Override
							public void onPage(final int index, final int total, final String name) {
								ui.post(new Runnable() {
									@Override
									public void run() {
										bar.setIndeterminate(false);
										bar.setMax(total);
										bar.setProgress(index + 1);
										pct.setText((index + 1) * 100 / Math.max(1, total) + "%");
										msg.setText("正在转换 " + (index + 1) + "/" + total + "：" + name);
									}
								});
							}
						});
				ui.post(new Runnable() {
					@Override
					public void run() {
						try { d.dismiss(); } catch (Throwable ignored) { }
						if (outs == null || outs.isEmpty()) {
							toast("转换失败");
							return;
						}
						if (bg[0]) {
							TranslateDoneBanner.show(ReaderActivity.this, chapterDir.getName(), chapterDir);
							return;
						}
						originalPages = new ArrayList<File>(src);
						pages.clear();
						pages.addAll(outs);
						translated = true;
						refreshPages();
						toast("已显示译文（识别 " + TranslateHelper.statLines
								+ " 行，译出 " + TranslateHelper.statTranslated
								+ " 行），再点一次可切回原图");
					}
				});
			}
		}).start();
	}

	private static String baseName(String n) {
		int i = n.lastIndexOf('.');
		return i > 0 ? n.substring(0, i) : n;
	}

	/** 换图后重新测量并刷新列表 */
	private void refreshPages() {
		heights.clear();
		sizes.clear();
		for (File f : pages) {
			int[] wh = measureSize(f);
			sizes.add(wh);
			heights.add(scaleHeight(wh));
		}
		cache.evictAll();
		seek.setMax(Math.max(1, pages.size() - 1));
		((android.widget.BaseAdapter) list.getAdapter()).notifyDataSetChanged();
		list.post(new Runnable() {
			@Override
			public void run() {
				list.setSelection(0);
				seek.setProgress(0);
			}
		});
		prepareChapter();
	}

	private void toast(String s) {
		Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
	}
}
