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
		final Activity a = (Activity) c;
		final android.app.Dialog d = new android.app.Dialog(a);
		d.requestWindowFeature(Window.FEATURE_NO_TITLE);
		View v = a.getLayoutInflater().inflate(R.layout.dialog_list, null);

		v.findViewById(R.id.list_card).setBackground(UiTheme.card(c));
		TextView t = (TextView) v.findViewById(R.id.list_title);
		t.setText(title);
		t.setTextColor(UiTheme.text(c));

		ListView lv = (ListView) v.findViewById(R.id.lv_choice);
		final int[] sel = {checked};
		lv.setAdapter(new ArrayAdapter<String>(c, R.layout.item_choice, R.id.choice_text, items) {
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
}
