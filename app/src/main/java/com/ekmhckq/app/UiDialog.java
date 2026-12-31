package com.ekmhckq.app;

import android.app.Activity;
import android.content.Context;
import android.graphics.drawable.ColorDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;

/** 统一的弹窗样式：全部跟随 UiTheme，别再直接用系统 AlertDialog */
public class UiDialog {

	public interface OnText {
		void onText(String text);
	}

	public interface OnChoice {
		void onChoice(int index);
	}

	public interface OnMulti {
		void onMulti(boolean[] checked);
	}

	/** 标题 + 多选列表 + 取消/确定（圆角卡片，与 App 其他弹窗一致） */
	public static void multiSelect(Context c, String title, String[] items, final boolean[] checked,
								   String okText, String cancelText, final OnMulti cb) {
		final Activity a = (Activity) c;
		final android.app.Dialog d = new android.app.Dialog(a);
		d.requestWindowFeature(Window.FEATURE_NO_TITLE);
		View v = a.getLayoutInflater().inflate(R.layout.dialog_confirm, null);

		v.findViewById(R.id.confirm_card).setBackground(UiTheme.card(c));
		TextView t = (TextView) v.findViewById(R.id.confirm_title);
		t.setText(title);
		t.setTextColor(UiTheme.text(c));

		TextView msg = (TextView) v.findViewById(R.id.confirm_msg);
		android.view.ViewParent vp = msg.getParent();
		if (vp instanceof ViewGroup) {
			ViewGroup parent = (ViewGroup) vp;
			int idx = parent.indexOfChild(msg);
			android.widget.ScrollView sv = new android.widget.ScrollView(c);
			android.widget.LinearLayout box = new android.widget.LinearLayout(c);
			box.setOrientation(android.widget.LinearLayout.VERTICAL);
			sv.addView(box);
			for (int i = 0; i < items.length; i++) {
				android.widget.CheckBox ck = new android.widget.CheckBox(c);
				ck.setText(items[i]);
				ck.setTextColor(UiTheme.text(c));
				ck.setChecked(checked[i]);
				final int pos = i;
				ck.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
					@Override public void onCheckedChanged(android.widget.CompoundButton b, boolean isChecked) {
						checked[pos] = isChecked;
					}
				});
				box.addView(ck);
			}
			parent.addView(sv, idx);
		}
		msg.setVisibility(View.GONE);

		TextView cancel = (TextView) v.findViewById(R.id.confirm_cancel);
		cancel.setText(cancelText == null ? "取消" : cancelText);
		cancel.setTextColor(UiTheme.sub(c));
		cancel.setOnClickListener(new View.OnClickListener() {
			@Override public void onClick(View x) { d.dismiss(); }
		});

		TextView ok = (TextView) v.findViewById(R.id.confirm_ok);
		ok.setText(okText);
		ok.setTextColor(UiTheme.accent(c));
		ok.setOnClickListener(new View.OnClickListener() {
			@Override public void onClick(View x) {
				d.dismiss();
				if (cb != null) cb.onMulti(checked);
			}
		});

		show(a, d, v);
	}

	/** 标题 + 输入框 + 取消/保存 */
	public static void input(Context c, String title, String hint, String initial,
							 String okText, final OnText cb) {
		final Activity a = (Activity) c;
		final android.app.Dialog d = new android.app.Dialog(a);
		d.requestWindowFeature(Window.FEATURE_NO_TITLE);
		View v = a.getLayoutInflater().inflate(R.layout.dialog_password, null);

		v.findViewById(R.id.pwd_card).setBackground(UiTheme.card(c));
		TextView t = (TextView) v.findViewById(R.id.pwd_title);
		t.setText(title);
		t.setTextColor(UiTheme.text(c));

		final EditText et = (EditText) v.findViewById(R.id.et_pwd);
		et.setHint(hint);
		et.setTextColor(UiTheme.text(c));
		et.setHintTextColor(UiTheme.sub(c));
		if (initial != null) {
			et.setText(initial);
			et.setSelection(et.getText().length());
		}

		TextView cancel = (TextView) v.findViewById(R.id.pwd_cancel);
		TextView ok = (TextView) v.findViewById(R.id.pwd_ok);
		cancel.setTextColor(UiTheme.sub(c));
		ok.setTextColor(UiTheme.text(c));
		ok.setText(okText);

		cancel.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View x) {
				d.dismiss();
			}
		});
		ok.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View x) {
				String s = et.getText().toString().trim();
				d.dismiss();
				cb.onText(s);
			}
		});

		show(a, d, v);
	}

	/** 标题 + 单选列表 */
	public static void choice(Context c, String title, final String[] items, int checked,
							  final OnChoice cb) {
		choice(c, title, items, checked, null, null, cb);
	}

	/** 标题 + 单选列表 + 可选右侧按钮（如「主题色」）；含 \n 的项用双行布局 */
	public static void choice(Context c, String title, final String[] items, int checked,
							  String positiveText, final Runnable onPositive, final OnChoice cb) {
		final Activity a = (Activity) c;
		final android.app.Dialog d = new android.app.Dialog(a);
		d.requestWindowFeature(Window.FEATURE_NO_TITLE);
		View v = a.getLayoutInflater().inflate(R.layout.dialog_list, null);

		v.findViewById(R.id.list_card).setBackground(UiTheme.card(c));
		TextView t = (TextView) v.findViewById(R.id.list_title);
		t.setText(title);
		t.setTextColor(UiTheme.text(c));

		int itemLayout = R.layout.item_choice;
		if (items != null) {
			for (String it : items) {
				if (it != null && it.indexOf('\n') >= 0) {
					itemLayout = R.layout.item_choice2;
					break;
				}
			}
		}

		ListView lv = (ListView) v.findViewById(R.id.lv_choice);
		final int[] sel = {checked};
		lv.setAdapter(new ArrayAdapter<String>(c, itemLayout, R.id.choice_text, items) {
			@Override
			public View getView(int pos, View convert, ViewGroup parent) {
				TextView tv = (TextView) super.getView(pos, convert, parent);
				tv.setTextColor(sel[0] == pos ? UiTheme.text(c) : UiTheme.sub(c));
				return tv;
			}
		});

		lv.setOnItemClickListener(new AdapterView.OnItemClickListener() {
			@Override
			public void onItemClick(AdapterView<?> p, View view, int pos, long id) {
				sel[0] = pos;
				d.dismiss();
				cb.onChoice(pos);
			}
		});

		TextView posTv = (TextView) v.findViewById(R.id.list_positive);
		if (posTv != null && positiveText != null) {
			posTv.setVisibility(View.VISIBLE);
			posTv.setText(positiveText);
			posTv.setTextColor(UiTheme.accent(c));
			posTv.setOnClickListener(new View.OnClickListener() {
				@Override
				public void onClick(View x) {
					d.dismiss();
					if (onPositive != null) onPositive.run();
				}
			});
		}

		TextView cancel = (TextView) v.findViewById(R.id.list_cancel);
		cancel.setTextColor(UiTheme.sub(c));
		cancel.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View x) {
				d.dismiss();
			}
		});

		show(a, d, v);
	}

	/** 标题 + 消息 + 取消/确定（圆角卡片，对齐「自定义背景图」弹窗样式） */
	public static void confirm(Context c, String title, String message, String okText,
							   String cancelText, final Runnable onOk) {
		confirm(c, title, message, okText, cancelText, onOk, null);
	}

	public static void confirm(Context c, String title, String message, String okText,
							   String cancelText, final Runnable onOk, final Runnable onCancel) {
		final Activity a = (Activity) c;
		final android.app.Dialog d = new android.app.Dialog(a);
		d.requestWindowFeature(Window.FEATURE_NO_TITLE);
		View v = a.getLayoutInflater().inflate(R.layout.dialog_confirm, null);

		v.findViewById(R.id.confirm_card).setBackground(UiTheme.card(c));
		TextView t = (TextView) v.findViewById(R.id.confirm_title);
		t.setText(title);
		t.setTextColor(UiTheme.text(c));

		TextView msg = (TextView) v.findViewById(R.id.confirm_msg);
		msg.setText(message);
		msg.setTextColor(UiTheme.sub(c));

		TextView cancel = (TextView) v.findViewById(R.id.confirm_cancel);
		cancel.setText(cancelText == null ? "取消" : cancelText);
		cancel.setTextColor(UiTheme.sub(c));
		cancel.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View x) {
				d.dismiss();
				if (onCancel != null) onCancel.run();
			}
		});

		TextView ok = (TextView) v.findViewById(R.id.confirm_ok);
		ok.setText(okText);
		ok.setTextColor(UiTheme.accent(c));
		ok.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View x) {
				d.dismiss();
				if (onOk != null) onOk.run();
			}
		});

		show(a, d, v);
	}

	/** 标题 + 自定义内容 + 单个按钮 */
	public static void content(Context c, String title, final View body, String okText) {
		final Activity a = (Activity) c;
		final android.app.Dialog d = new android.app.Dialog(a);
		d.requestWindowFeature(Window.FEATURE_NO_TITLE);
		View v = a.getLayoutInflater().inflate(R.layout.dialog_confirm, null);

		v.findViewById(R.id.confirm_card).setBackground(UiTheme.card(c));
		TextView t = (TextView) v.findViewById(R.id.confirm_title);
		t.setText(title);
		t.setTextColor(UiTheme.text(c));

		TextView msg = (TextView) v.findViewById(R.id.confirm_msg);
		msg.setVisibility(View.GONE);
		if (body != null) {
			// 把自定义内容插到原来的消息位置
			android.view.ViewParent vp = msg.getParent();
			if (vp instanceof ViewGroup) {
				ViewGroup parent = (ViewGroup) vp;
				parent.addView(body, parent.indexOfChild(msg));
			}
		}

		TextView cancel = (TextView) v.findViewById(R.id.confirm_cancel);
		cancel.setVisibility(View.GONE);
		TextView ok = (TextView) v.findViewById(R.id.confirm_ok);
		ok.setText(okText);
		ok.setTextColor(UiTheme.text(c));
		ok.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View x) {
				d.dismiss();
			}
		});

		show(a, d, v);
	}

	private static void show(Activity a, android.app.Dialog d, View v) {
		d.setContentView(v);
		Window w = d.getWindow();
		if (w != null) {
			w.setBackgroundDrawable(new ColorDrawable(0));
			w.setLayout((int) (a.getResources().getDisplayMetrics().widthPixels * 0.86f),
					ViewGroup.LayoutParams.WRAP_CONTENT);
		}
		d.show();
	}

	// ============ AlertDialog（系统弹窗）动态配色 ============

	/** 按当前深/浅模式选择 Dialog 主题 */
	public static android.app.AlertDialog.Builder builder(Context c) {
		return new android.app.AlertDialog.Builder(c, UiTheme.dark(c) ? R.style.Dialog_Dark : R.style.Dialog_Light);
	}

	/** 在 show 之前调用：show 后自动给背景/文字/按钮上色 */
	public static void apply(final android.app.AlertDialog d, final Context c) {
		try {
			d.setOnShowListener(new android.content.DialogInterface.OnShowListener() {
				@Override
				public void onShow(android.content.DialogInterface di) {
					paint(d, c);
				}
			});
		} catch (Throwable ignored) { }
	}

	public static void show(final android.app.AlertDialog d, final Context c) {
		apply(d, c);
		d.show();
	}

	public static void paint(android.app.AlertDialog d, Context c) {
		try {
			Window w = d.getWindow();
			if (w == null) return;
			w.setBackgroundDrawable(new ColorDrawable(UiTheme.card0(c)));
			paintText(w.getDecorView(), UiTheme.text(c), UiTheme.sub(c));
			android.widget.Button bp = d.getButton(android.app.AlertDialog.BUTTON_POSITIVE);
			if (bp != null) bp.setTextColor(UiTheme.accent(c));
			android.widget.Button bn = d.getButton(android.app.AlertDialog.BUTTON_NEGATIVE);
			if (bn != null) bn.setTextColor(UiTheme.sub(c));
			android.widget.Button bnu = d.getButton(android.app.AlertDialog.BUTTON_NEUTRAL);
			if (bnu != null) bnu.setTextColor(UiTheme.sub(c));
		} catch (Throwable ignored) { }
	}

	private static void paintText(View v, int main, int sub) {
		if (v instanceof TextView) {
			TextView tv = (TextView) v;
			float sz = tv.getTextSize() / v.getResources().getDisplayMetrics().scaledDensity;
			tv.setTextColor(sz >= 14.5f ? main : sub);
			return;
		}
		if (v instanceof ViewGroup) {
			ViewGroup g = (ViewGroup) v;
			for (int i = 0; i < g.getChildCount(); i++) paintText(g.getChildAt(i), main, sub);
		}
	}
}
