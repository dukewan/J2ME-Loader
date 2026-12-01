package ru.playsoftware.j2meloader.databinding;

import android.content.Context;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;

/** 游典: soft_button_bar.xml built in code (the runtime carries no Android resources). */
public final class SoftButtonBarBinding {
	public final LinearLayout rootLayout;
	public final Button leftButton;
	public final Button middleButton;
	public final Button rightButton;

	private SoftButtonBarBinding(Context context) {
		rootLayout = new LinearLayout(context, null, android.R.attr.buttonBarStyle);
		rootLayout.setOrientation(LinearLayout.HORIZONTAL);
		int pad = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 4, context.getResources().getDisplayMetrics());
		rootLayout.setPadding(pad, 0, pad, 0);
		leftButton = button(context, Gravity.CENTER_VERTICAL | Gravity.LEFT);
		middleButton = button(context, Gravity.CENTER);
		rightButton = button(context, Gravity.CENTER_VERTICAL | Gravity.RIGHT);
	}

	private Button button(Context context, int gravity) {
		Button b = new Button(context, null, android.R.attr.buttonBarButtonStyle);
		b.setGravity(gravity);
		b.setClickable(true);
		b.setFocusable(true);
		b.setLines(1);
		rootLayout.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
		return b;
	}

	public static SoftButtonBarBinding inflate(LayoutInflater inflater, ViewGroup parent, boolean attach) {
		SoftButtonBarBinding binding = new SoftButtonBarBinding(inflater.getContext());
		if (attach && parent != null) parent.addView(binding.rootLayout);
		return binding;
	}

	public static SoftButtonBarBinding inflate(LayoutInflater inflater) {
		return inflate(inflater, null, false);
	}

	public View getRoot() {
		return rootLayout;
	}
}
