package com.ekmhckq.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 按顺序多选章节，组合成册 */
public class BookPickerActivity extends Activity {

	/** 章节元数据：预加载一次，滚动时不再读盘 */
	private static final class Meta {
		File dir;
		String name;
		int count;
		File first;
	}

	private final List<Meta> metas = new ArrayList<Meta>();
	private final List<Integer> order = new ArrayList<Integer>();
	private final Map<String, Bitmap> covers = new HashMap<String, Bitmap>();
	private final Handler ui = new Handler(Looper.getMainLooper());
	private final ExecutorService pool = Executors.newFixedThreadPool(2);
	private BaseAdapter adapter;
	private Button done;
	private int appendIndex = -1;
	private boolean appendMode = false;

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		setContentView(R.layout.activity_book_picker);

		applyTheme();

		appendIndex = getIntent().getIntExtra("bookIndex", -1);
		appendMode = appendIndex >= 0;
		if (appendMode) {
			TextView hint = (TextView) findViewById(R.id.picker_hint);
			if (hint != null) hint.setText("选择要添加到这一册的章节，再点「完成」");
		}

		ListView list = (ListView) findViewById(R.id.lv_pick);
		done = (Button) findViewById(R.id.btn_done);

		adapter = new Adapter();
		list.setAdapter(adapter);
		list.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
			@Override
			public void onItemClick(android.widget.AdapterView<?> p, View v, int pos, long id) {
				toggle(pos);
			}
		});

		done.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				if (appendMode) appendToBook();
				else askName();
			}
		});
		updateDone();
		loadMetas();
	}

	private void applyTheme() {
		findViewById(R.id.picker_root).setBackgroundColor(UiTheme.bg(this));
		((TextView) findViewById(R.id.picker_hint)).setTextColor(UiTheme.sub(this));

		Button d = (Button) findViewById(R.id.btn_done);
		d.setTextColor(UiTheme.buttonText(this));
		d.setBackground(UiTheme.button(this));

		UiTheme.applySystemBars(this);
	}

	/** 后台一次性读取目录信息，避免在 getView 里 listFiles */
	private void loadMetas() {
		new Thread(new Runnable() {
			@Override
			public void run() {
				final List<Meta> out = new ArrayList<Meta>();
				// 已被合成册引用的章节不再出现在选择列表中
				java.util.Set<String> used = new java.util.HashSet<String>();
				for (BookStore.Book b : BookStore.load(BookPickerActivity.this)) used.addAll(b.dirs);
				File root = new File(getFilesDir(), "imported");
				File[] ds = root.listFiles();
				if (ds != null) {
					List<File> all = new ArrayList<File>();
					for (File d : ds) {
						if (used.contains(d.getAbsolutePath())) continue;
						File[] fs = d.listFiles();
						if (fs == null) continue;
						boolean hasMedia = false, hasVideo = false;
						for (File f : fs) {
							if (!f.isFile() || f.getName().startsWith(".")) continue;
							hasMedia = true;
							if (ArchiveImporter.isVideoName(f.getName())) { hasVideo = true; break; }
						}
						// 视频不允许组成册（动图/图片可以）
						if (hasMedia && !hasVideo) all.add(d);
					}
					Collections.sort(all, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));

					for (File d : all) {
						Meta m = new Meta();
						m.dir = d;
						m.name = readName(d);
						File[] fs = d.listFiles();
						if (fs != null) {
							for (File f : fs) {
								if (!f.isFile() || f.getName().startsWith(".")) continue;
								m.count++;
								if (m.first == null) m.first = f;
							}
						}
						out.add(m);
					}
				}
				ui.post(new Runnable() {
					@Override
					public void run() {
						metas.clear();
						metas.addAll(out);
						adapter.notifyDataSetChanged();
					}
				});
			}
		}).start();
	}

	private void toggle(int pos) {
		Integer boxed = pos;
		if (order.contains(boxed)) order.remove(boxed);
		else order.add(boxed);
		adapter.notifyDataSetChanged();
		updateDone();
	}

	private void updateDone() {
		if (appendMode)
			done.setText(order.isEmpty() ? "添加" : "添加（已选 " + order.size() + " 章）");
		else
			done.setText(order.isEmpty() ? "完成" : "完成（已选 " + order.size() + " 章）");
		done.setEnabled(!order.isEmpty());
	}

	/** 添加章节到已有册（a+b） */
	private void appendToBook() {
		List<BookStore.Book> books = BookStore.load(this);
		if (appendIndex < 0 || appendIndex >= books.size()) {
			Toast.makeText(this, "册已不存在", Toast.LENGTH_SHORT).show();
			finish();
			return;
		}
		BookStore.Book b = books.get(appendIndex);
		int added = 0;
		for (int idx : order) {
			String path = metas.get(idx).dir.getAbsolutePath();
			if (!b.dirs.contains(path)) { b.dirs.add(path); added++; }
		}
		BookStore.save(this, books);
		Toast.makeText(this, "已添加 " + added + " 章", Toast.LENGTH_SHORT).show();
		finish();
	}

	private void askName() {
		UiDialog.input(this, "新建册", "给这一册起个名字", null, "保存",
				new UiDialog.OnText() {
					@Override
					public void onText(String text) {
						save(text.isEmpty() ? "未命名" : text);
					}
				});
	}

	private void save(String name) {
		List<BookStore.Book> books = BookStore.load(this);
		BookStore.Book b = new BookStore.Book(name);
		for (int idx : order) b.dirs.add(metas.get(idx).dir.getAbsolutePath());
		books.add(0, b);
		BookStore.save(this, books);
		Toast.makeText(this, "已创建：" + name, Toast.LENGTH_SHORT).show();
		finish();
	}

	private final class Adapter extends BaseAdapter {
		@Override
		public int getCount() {
			return metas.size();
		}

		@Override
		public Object getItem(int position) {
			return metas.get(position);
		}

		@Override
		public long getItemId(int position) {
			return position;
		}

		@Override
		public View getView(int position, View convert, ViewGroup parent) {
			View v = convert == null
					? getLayoutInflater().inflate(R.layout.item_pick, parent, false) : convert;
			Meta m = metas.get(position);

			TextView name = (TextView) v.findViewById(R.id.pick_name);
			TextView count = (TextView) v.findViewById(R.id.pick_count);
			TextView orderView = (TextView) v.findViewById(R.id.pick_order);
			ImageView cover = (ImageView) v.findViewById(R.id.pick_cover);

			v.setBackground(UiTheme.card(BookPickerActivity.this));
			name.setTextColor(UiTheme.text(BookPickerActivity.this));
			count.setTextColor(UiTheme.sub(BookPickerActivity.this));

			name.setText(m.name == null ? "" : m.name);
			count.setText(m.count + " 张 · 第 " + (position + 1) + " 章");

			String key = m.first == null ? null : m.first.getAbsolutePath();
			cover.setTag(key);
			if (key == null) {
				cover.setImageBitmap(null);
			} else {
				Bitmap b = covers.get(key);
				if (b != null) {
					cover.setImageBitmap(b);
				} else {
					cover.setImageBitmap(null);
					final ImageView iv = cover;
					final File f = m.first;
					pool.execute(new Runnable() {
						@Override
						public void run() {
							final Bitmap nb = thumb(f);
							if (nb == null) return;
							covers.put(f.getAbsolutePath(), nb);
							ui.post(new Runnable() {
								@Override
								public void run() {
									if (f.getAbsolutePath().equals(iv.getTag())) iv.setImageBitmap(nb);
								}
							});
						}
					});
				}
			}

			int idx = order.indexOf(position);
			orderView.setText(idx >= 0 ? String.valueOf(idx + 1) : "");
			orderView.setVisibility(idx >= 0 ? View.VISIBLE : View.INVISIBLE);
			return v;
		}
	}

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

	private static Bitmap thumb(File f) {
		try {
			BitmapFactory.Options o = new BitmapFactory.Options();
			o.inJustDecodeBounds = true;
			BitmapFactory.decodeFile(f.getAbsolutePath(), o);
			int sample = 1;
			while (o.outWidth / (sample * 2) >= 168) sample *= 2;
			BitmapFactory.Options o2 = new BitmapFactory.Options();
			o2.inSampleSize = sample;
			return BitmapFactory.decodeFile(f.getAbsolutePath(), o2);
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
