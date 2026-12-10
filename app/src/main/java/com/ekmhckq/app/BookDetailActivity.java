package com.ekmhckq.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 册的章节列表：可指定看某一章，也可从第一章连续阅读 */
public class BookDetailActivity extends Activity {

	private final Handler ui = new Handler(Looper.getMainLooper());
	private final ExecutorService pool = Executors.newFixedThreadPool(2);
	private final List<File> chapters = new ArrayList<File>();
	private final List<Integer> counts = new ArrayList<Integer>();
	private BaseAdapter adapter;
	private Button resumeBtn;
	private String bookName;
	private String[] bookDirs;

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		setContentView(R.layout.activity_book_detail);

		String[] dirs = getIntent().getStringArrayExtra("dirs");
		String name = getIntent().getStringExtra("title");
		bookName = name;

		View root = findViewById(R.id.detail_root);
		TextView title = (TextView) findViewById(R.id.detail_title);
		TextView sub = (TextView) findViewById(R.id.detail_sub);
		Button all = (Button) findViewById(R.id.btn_read_all);
		Button resume = (Button) findViewById(R.id.btn_resume);
		ListView lv = (ListView) findViewById(R.id.lv_chapters);

		int bg = UiTheme.bg(this);
		int cText = UiTheme.text(this);
		int cSub = UiTheme.sub(this);
		root.setBackgroundColor(bg);
		title.setTextColor(cText);
		sub.setTextColor(cSub);
		all.setTextColor(UiTheme.buttonText(this));
		all.setBackground(UiTheme.button(this));
		resume.setTextColor(UiTheme.buttonText(this));
		resume.setBackground(UiTheme.button(this));
		UiTheme.applySystemBars(this);

		title.setText(name == null ? "册" : name);

		if (dirs != null) {
			for (String d : dirs) {
				File f = new File(d);
				if (!f.isDirectory()) continue;
				chapters.add(f);
				counts.add(countImages(f));
			}
		}

		sub.setText(chapters.size() + " 章，点击任一章单独阅读");

		final String[] allDirs = new String[chapters.size()];
		for (int i = 0; i < chapters.size(); i++) allDirs[i] = chapters.get(i).getAbsolutePath();
		bookDirs = allDirs;
		resumeBtn = resume;

		refreshResume();

		all.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				Intent i = new Intent(BookDetailActivity.this, ReaderActivity.class);
				i.putExtra("dirs", allDirs);
				i.putExtra("start", 0);
				i.putExtra("title", bookName);
				startActivity(i);
			}
		});

		adapter = new BaseAdapter() {
			@Override
			public int getCount() {
				return chapters.size();
			}

			@Override
			public Object getItem(int position) {
				return chapters.get(position);
			}

			@Override
			public long getItemId(int position) {
				return position;
			}

			@Override
			public View getView(final int position, View convert, ViewGroup parent) {
				View v = convert == null
						? getLayoutInflater().inflate(R.layout.item_chapter, parent, false) : convert;
				v.setBackground(UiTheme.card(BookDetailActivity.this));

				TextView nm = (TextView) v.findViewById(R.id.ch_name);
				TextView sb = (TextView) v.findViewById(R.id.ch_sub);
				ImageView cv = (ImageView) v.findViewById(R.id.ch_cover);

				nm.setTextColor(UiTheme.text(BookDetailActivity.this));
				sb.setTextColor(UiTheme.sub(BookDetailActivity.this));

				final File dir = chapters.get(position);
				nm.setText(readName(dir));
				sb.setText(counts.get(position) + " 张 · 第 " + (position + 1) + " 章");

				final ImageView iv = cv;
				iv.setTag(dir.getAbsolutePath());
				pool.execute(new Runnable() {
					@Override
					public void run() {
						final Bitmap bm = coverOf(dir);
						ui.post(new Runnable() {
							@Override
							public void run() {
								if (dir.getAbsolutePath().equals(iv.getTag())) iv.setImageBitmap(bm);
							}
						});
					}
				});

				v.setOnClickListener(new View.OnClickListener() {
					@Override
					public void onClick(View x) {
						Intent i = new Intent(BookDetailActivity.this, ReaderActivity.class);
						i.putExtra("dirs", allDirs);
						i.putExtra("start", position);
						i.putExtra("title", bookName);
						startActivity(i);
					}
				});
				return v;
			}
		};
		lv.setAdapter(adapter);
	}

	/** 刷新「从上次阅读开始」按钮 */
	private void refreshResume() {
		if (resumeBtn == null || bookDirs == null) return;
		String progress = getSharedPreferences("ekmhckq", 0)
				.getString("book_progress_" + (bookName == null ? "" : bookName), null);
		if (progress == null || !progress.contains("|")) {
			resumeBtn.setVisibility(View.GONE);
			return;
		}
		String[] parts = progress.split("\\|");
		final int ch = parseInt(parts[0], 0);
		final int pg = parseInt(parts[1], 0);
		if (ch < 0 || ch >= chapters.size()) {
			resumeBtn.setVisibility(View.GONE);
			return;
		}
		resumeBtn.setVisibility(View.VISIBLE);
		resumeBtn.setText("从上次阅读开始（第 " + (ch + 1) + " 章 · 第 " + (pg + 1) + " 页）");
		resumeBtn.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				Intent i = new Intent(BookDetailActivity.this, ReaderActivity.class);
				i.putExtra("dirs", bookDirs);
				i.putExtra("start", ch);
				i.putExtra("page", pg);
				i.putExtra("title", bookName);
				startActivity(i);
			}
		});
	}

	@Override
	protected void onResume() {
		super.onResume();
		refreshResume();
	}

	private int parseInt(String s, int def) {
		try {
			return Integer.parseInt(s.trim());
		} catch (Throwable t) {
			return def;
		}
	}

	private int countImages(File dir) {
		File[] fs = dir.listFiles();
		int n = 0;
		if (fs != null) {
			for (File f : fs) {
				if (f.isFile() && !f.getName().startsWith(".")) n++;
			}
		}
		return n;
	}

	private String readName(File dir) {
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

	private Bitmap coverOf(File dir) {
		File[] fs = dir.listFiles();
		if (fs == null) return null;
		List<File> all = new ArrayList<File>();
		for (File f : fs) {
			if (f.isFile() && !f.getName().startsWith(".")) all.add(f);
		}
		if (all.isEmpty()) return null;
		java.util.Collections.sort(all, NaturalOrder.INSTANCE);
		try {
			BitmapFactory.Options o = new BitmapFactory.Options();
			o.inJustDecodeBounds = true;
			BitmapFactory.decodeFile(all.get(0).getAbsolutePath(), o);
			int sample = 1;
			while (o.outWidth / (sample * 2) >= 112) sample *= 2;
			BitmapFactory.Options o2 = new BitmapFactory.Options();
			o2.inSampleSize = sample;
			return BitmapFactory.decodeFile(all.get(0).getAbsolutePath(), o2);
		} catch (Throwable t) {
			return null;
		}
	}

	@Override
	protected void onDestroy() {
		super.onDestroy();
		pool.shutdownNow();
	}
}
