package com.ekmhckq.app;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

/** 首次进入时的使用说明（第一步）。点「下一步」进入视频演示。 */
public class GuideActivity extends Activity {

	static final String PREF = "ekmhckq";
	static final String KEY_SHOWN = "guide_shown";
	static final String KEY_VERSION = "guide_version";

	/** 记录当前版本已看过说明，避免每次启动都弹 */
	private void markShown() {
		try {
			int v = getPackageManager().getPackageInfo(getPackageName(), 0).versionCode;
			getSharedPreferences(PREF, 0).edit()
					.putInt(KEY_VERSION, v)
					.putBoolean(KEY_SHOWN, true)
					.apply();
		} catch (Exception ignored) {
		}
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		setContentView(R.layout.activity_guide);

		View root = findViewById(R.id.guide_root);
		TextView title = (TextView) findViewById(R.id.guide_title);
		TextView body = (TextView) findViewById(R.id.tv_guide);
		View card = findViewById(R.id.guide_card);
		Button next = (Button) findViewById(R.id.btn_start);

		root.setBackgroundColor(UiTheme.bg(this));
		title.setTextColor(UiTheme.text(this));
		body.setTextColor(UiTheme.sub(this));
		card.setBackground(UiTheme.card(this));
		next.setTextColor(UiTheme.text(this));
		next.setBackground(UiTheme.button(this));

		markShown();

		next.setText("开始");
		next.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				startActivity(new Intent(GuideActivity.this, MainActivity.class));
				finish();
			}
		});
	}
}
