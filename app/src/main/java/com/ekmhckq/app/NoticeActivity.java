package com.ekmhckq.app;

import android.app.Activity;
import android.os.Bundle;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

/** 应用内更新公告（内容来自 res/raw/notice.txt） */
public class NoticeActivity extends Activity {

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		setContentView(R.layout.activity_notice);

		findViewById(R.id.notice_root).setBackgroundColor(UiTheme.bg(this));
		((TextView) findViewById(R.id.notice_title)).setTextColor(UiTheme.text(this));
		findViewById(R.id.notice_card).setBackground(UiTheme.card(this));

		TextView body = (TextView) findViewById(R.id.notice_text);
		body.setTextColor(UiTheme.sub(this));
		body.setText(readRaw());

		UiTheme.applySystemBars(this);
	}

	private String readRaw() {
		try {
			String ov = getSharedPreferences("ekmhckq", 0).getString("ui_notice_override", null);
			if (ov != null && !ov.isEmpty()) return ov;
		} catch (Throwable ignored) { }
		try {
			InputStream in = getResources().openRawResource(R.raw.notice);
			ByteArrayOutputStream bos = new ByteArrayOutputStream();
			byte[] buf = new byte[4096];
			int n;
			while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
			in.close();
			return new String(bos.toByteArray(), "UTF-8");
		} catch (Throwable t) {
			return "读取公告失败";
		}
	}
}
