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

/** 册的章节列表：可指定看某一章，也可从第一章连续阅读；支持增删章节 */
public class BookDetailActivity extends Activity {

	private final Handler ui = new Handler(Looper.getMainLooper());
	private final ExecutorService pool = Executors.newFixedThreadPool(2);
	private final List<File> chapters = new ArrayList<File>();
	private final List<Integer> counts = new ArrayList<Integer>();
	private BaseAdapter adapter;
	private Button resumeBtn;
	private TextView subView;
	private TextView titleView;
	private String bookName;
	private String[] bookDirs = new String[0];
	private int bookIndex = -1;
	private Button removeBtn;

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		setContentView(R.layout.activity_book_detail);

		bookIndex = getIntent().getIntExtra("bookIndex", -1);
		String[] dirs = getIntent().getStringArrayExtra("dirs");
		String name = getIntent().getStringExtra("title");
		bookName = name;

		View root = findViewById(R.id.detail_root);
		titleView = (TextView) findViewById(R.id.detail_title);
		subView = (TextView) findViewById(R.id.detail_sub);
		Button all = (Button) findViewById(R.id.btn_read_all);
		Button resume = (Button) findViewById(R.id.btn_resume);
		Button addBtn = (Button) findViewById(R.id.btn_add_chapter);
		removeBtn = (Button) findViewById(R.id.btn_remove_chapter);
		ListView lv = (ListView) findViewById(R.id.lv_chapters);

		root.setBackgroundColor(UiTheme.bg(this));
		titleView.setTextColor(UiTheme.text(this));
		subView.setTextColor(UiTheme.sub(this));
		all.setTextColor(UiTheme.buttonText(this));
		all.setBackground(UiTheme.button(this));
	resume.setTextColor(UiTheme.buttonText(this));
		resume.setBackground(UiTheme.button(this));
		if (addBtn != null) {
			addBtn.setTextColor(UiTheme.buttonText(this));
			addBtn.setBackground(UiTheme.button(this));
		}
		if (removeBtn != null) {
			removeBtn.setTextColor(UiTheme.buttonText(this));
			removeBtn.setBackground(UiTheme.button(this));
		}
		UiTheme.applySystemBars(this);

		titleView.setText(name == null ? "册" : name);

		if (bookIndex >= 0) loadFromStore();
		else buildChapters(dirs == null ? new String[0] : dirs);

		resumeBtn = resume;
		refreshResume();

		all.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				Intent i = new Intent(BookDetailActivity.this, ReaderActivity.class);
				i.putExtra("dirs", bookDirs);
				i.putExtra("start", 0);
				i.putExtra("title", bookName);
				startActivity(i);
			}
		});

		if (addBtn != null) {
			addBtn.setVisibility(View.VISIBLE);
			addBtn.setOnClickListener(new View.OnClickListener() {
				@Override
				public void onClick(View v) {
					if (bookIndex < 0) return;
					Intent i = new Intent(BookDetailActivity.this, BookPickerActivity.class);
					i.putExtra("bookIndex", bookIndex);
					startActivity(i);
				}
			});
		}

		if (removeBtn != null) {
			removeBtn.setVisibility(View.VISIBLE);
			removeBtn.setOnClickListener(new View.OnClickListener() {
				@Override
				public void onClick(View v) { showRemoveChapters(); }
			});
		}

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
						i.putExtra("dirs", bookDirs);
						i.putExtra("start", position);
						i.putExtra("title", bookName);
						startActivity(i);
					}
				});
				return v;
			}
		};
		lv.setAdapter(adapter);

		// 长按章节：从这一册删除（图片保留，回到「已导入」）
		lv.setOnItemLongClickListener(new android.widget.AdapterView.OnItemLongClickListener() {
			@Override
			public boolean onItemLongClick(android.widget.AdapterView<?> p, View v, final int position, long id) {
				if (bookIndex < 0 || position < 0 || position >= chapters.size()) return true;
				confirmRemoveSingle(position);
				return true;
			}
		});
	}

	/** 从 BookStore 重新读取当前册（增删章节后调用） */
	private void loadFromStore() {
		List<BookStore.Book> books = BookStore.load(this);
		if (bookIndex < 0 || bookIndex >= books.size()) {
			finish();
			return;
		}
		BookStore.Book b = books.get(bookIndex);
		bookName = b.name;
		titleView.setText(bookName == null ? "册" : bookName);
		buildChapters(b.dirs.toArray(new String[0]));
	}

	private void buildChapters(String[] dirs) {
		chapters.clear();
		counts.clear();
		for (String d : dirs) {
			File f = new File(d);
			if (!f.isDirectory()) continue;
			chapters.add(f);
			counts.add(countImages(f));
		}
		String[] all = new String[chapters.size()];
		for (int i = 0; i < chapters.size(); i++) all[i] = chapters.get(i).getAbsolutePath();
		bookDirs = all;
		subView.setText(chapters.size() + " 章，点击任一章单独阅读；长按可删除章节");
		if (adapter != null) adapter.notifyDataSetChanged();
		refreshResume();
	}

	/** 减少章节：多选章节后从这一册移除（图片保留，回到「已导入」） */
	private void showRemoveChapters() {
		if (bookIndex < 0 || chapters.isEmpty()) {
			android.widget.Toast.makeText(this, "这一册没有章节", android.widget.Toast.LENGTH_SHORT).show();
			return;
		}
		final String[] names = new String[chapters.size()];
		for (int i = 0; i < chapters.size(); i++) names[i] = readName(chapters.get(i));
		final boolean[] checked = new boolean[chapters.size()];
		android.app.AlertDialog.Builder b = UiDialog.builder(this);
		b.setTitle("选择要从这一册移除的章节");
		b.setMultiChoiceItems(names, checked, new android.content.DialogInterface.OnMultiChoiceClickListener() {
			@Override public void onClick(android.content.DialogInterface d, int which, boolean isChecked) {
				checked[which] = isChecked;
			}
		});
		b.setNegativeButton("取消", null);
		b.setPositiveButton("移除所选", new android.content.DialogInterface.OnClickListener() {
			@Override public void onClick(android.content.DialogInterface d, int which) {
				List<BookStore.Book> books = BookStore.load(BookDetailActivity.this);
				if (bookIndex < 0 || bookIndex >= books.size()) return;
				BookStore.Book bk = books.get(bookIndex);
				int removed = 0;
				for (int i = 0; i < chapters.size(); i++) {
					if (checked[i] && bk.dirs.remove(chapters.get(i).getAbsolutePath())) removed++;
				}
				BookStore.save(BookDetailActivity.this, books);
				loadFromStore();
				android.widget.Toast.makeText(BookDetailActivity.this,
						"已移除 " + removed + " 章", android.widget.Toast.LENGTH_SHORT).show();
			}
		});
		android.app.AlertDialog dlg = b.create();
		UiDialog.show(dlg, this);
	}

	private void confirmRemoveSingle(int position) {
		if (position < 0 || position >= chapters.size()) return;
		final File dir = chapters.get(position);
		UiDialog.confirm(BookDetailActivity.this, "从册中删除这一章？",
				readName(dir) + "（只从这一册移除，图片仍保留在「已导入」）",
				"删除", "取消", new Runnable() {
					@Override public void run() { removeChapter(dir.getAbsolutePath()); }
				});
	}

	private void removeChapter(String path) {
		List<BookStore.Book> books = BookStore.load(this);
		if (bookIndex < 0 || bookIndex >= books.size()) return;
		BookStore.Book b = books.get(bookIndex);
		b.dirs.remove(path);
		BookStore.save(this, books);
		loadFromStore();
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
		if (bookIndex >= 0) loadFromStore();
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
