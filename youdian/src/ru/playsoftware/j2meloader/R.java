package ru.playsoftware.j2meloader;

/**
 * 游典: the runtime carries no Android resources. The few J2ME Loader's runtime asked for are here
 * as values: its strings as the text itself (Chinese), so setText / setTitle / Toast take them as
 * CharSequence; its colours as ARGB.
 */
public final class R {
	public static final class string {
		public static final String cmd_menu = "菜单";
		public static final String dismiss = "忽略";
		public static final String show = "显示";
		public static final String midlet_name = "名称：%s";
		public static final String midlet_vendor = "开发商：%s";
		public static final String midlet_version = "版本：%s";
		public static final String midlet_size = "大小：%s";
		public static final String msg_error_loading_shader = "不支持的着色器，用默认的";
		public static final String msg_immediate_mode_disabled = "堆栈溢出，已关闭立即模式";
		public static final String msg_mascot_capsule = "Mascot Capsule 3D";
		public static final String msg_unsupported_soundbank = "不支持的音色库，用默认的";
	}

	public static final class color {
		public static final int accent = 0xFF0099FF;
		public static final int background = 0xFF20272F;
		public static final int primary = 0xFF262E37;
	}

	public static final class mipmap {
		public static final int ic_launcher = android.R.drawable.sym_def_app_icon;
	}
}
