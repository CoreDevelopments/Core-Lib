package dev.core.impl.imgui;

import java.util.ArrayList;
import java.util.List;

import imgui.ImDrawList;
import imgui.ImFont;
import imgui.ImGui;
import imgui.ImVec2;

/** Small drawing and color toolbox on top of ImGui's draw lists. */
public final class UiPainter {
	// Global alpha multiplier used by the screen entry fade (1.0 = normal).
	private static float masterAlpha = 1.0F;

	private UiPainter() {
	}

	/** Fades every color that passes through this painter. Reset to 1.0 after drawing. */
	public static void setMasterAlpha(float alpha) {
		masterAlpha = clamp(alpha);
	}

	public static float masterAlpha() {
		return masterAlpha;
	}

	// ------------------------------------------------------------------
	// Colors (ARGB in, ABGR out)
	// ------------------------------------------------------------------

	public static int rgb(int r, int g, int b) {
		return 0xFF000000 | (r << 16) | (g << 8) | b;
	}

	public static int rgba(int r, int g, int b, float alpha) {
		return (clamp255(Math.round(clamp(alpha) * 255.0F)) << 24) | (r << 16) | (g << 8) | b;
	}

	public static int alpha(int argb, float alpha) {
		int a = (argb >>> 24) & 0xFF;
		return (clamp255(Math.round(a * clamp(alpha))) << 24) | (argb & 0x00FFFFFF);
	}

	public static int withAlpha(int argb, float alpha) {
		return (clamp255(Math.round(clamp(alpha) * 255.0F)) << 24) | (argb & 0x00FFFFFF);
	}

	public static int mix(int first, int second, float amount) {
		float t = clamp(amount);
		int aa = Math.round(((first >>> 24) & 0xFF) * (1.0F - t) + ((second >>> 24) & 0xFF) * t);
		int rr = Math.round(((first >> 16) & 0xFF) * (1.0F - t) + ((second >> 16) & 0xFF) * t);
		int gg = Math.round(((first >> 8) & 0xFF) * (1.0F - t) + ((second >> 8) & 0xFF) * t);
		int bb = Math.round((first & 0xFF) * (1.0F - t) + (second & 0xFF) * t);
		return (aa << 24) | (rr << 16) | (gg << 8) | bb;
	}

	public static int lighten(int argb, float amount) {
		return mix(argb, 0xFFFFFFFF, amount);
	}

	public static int darken(int argb, float amount) {
		return mix(argb, 0xFF000000, amount);
	}

	/** Converts an ARGB color to the ABGR integer that ImGui expects, with the entry fade applied. */
	public static int imgui(int argb) {
		int a = (argb >>> 24) & 0xFF;

		if (masterAlpha < 0.999F) {
			a = Math.round(a * masterAlpha);
		}

		return (a << 24) | ((argb & 0xFF) << 16) | (argb & 0x0000FF00) | ((argb >>> 16) & 0xFF);
	}

	public static int alphaOf(int argb) {
		return (argb >>> 24) & 0xFF;
	}

	public static int redOf(int argb) {
		return (argb >> 16) & 0xFF;
	}

	public static int greenOf(int argb) {
		return (argb >> 8) & 0xFF;
	}

	public static int blueOf(int argb) {
		return argb & 0xFF;
	}

	// ------------------------------------------------------------------
	// Shapes
	// ------------------------------------------------------------------

	public static void rect(ImDrawList drawList, float x, float y, float w, float h, float radius, int argb) {
		if (w <= 0.0F || h <= 0.0F || ((argb >>> 24) & 0xFF) == 0) {
			return;
		}

		drawList.addRectFilled(x, y, x + w, y + h, imgui(argb), Math.max(0.0F, Math.min(radius, Math.min(w, h) * 0.5F)));
	}

	public static void rectOutline(ImDrawList drawList, float x, float y, float w, float h, float radius, int argb, float thickness) {
		if (w <= 0.0F || h <= 0.0F || ((argb >>> 24) & 0xFF) == 0) {
			return;
		}

		drawList.addRect(x, y, x + w, y + h, imgui(argb), Math.max(0.0F, Math.min(radius, Math.min(w, h) * 0.5F)), 0, thickness);
	}

	/** A subtle soft shadow drawn as concentric translucent rounded rects. */
	public static void shadow(ImDrawList drawList, float x, float y, float w, float h, float radius, int argb, float spread, float offsetY) {
		int baseAlpha = (argb >>> 24) & 0xFF;

		if (baseAlpha <= 0 || spread <= 0.0F) {
			return;
		}

		int layers = 7;
		int rgb = argb & 0x00FFFFFF;

		for (int i = layers; i >= 1; i--) {
			float t = i / (float) layers;
			float grow = spread * t;
			float layerT = 1.0F - t;
			int layerAlpha = Math.round(baseAlpha * (0.10F + 0.22F * layerT * layerT));
			drawList.addRectFilled(x - grow, y - grow + offsetY, x + w + grow, y + h + grow + offsetY, imgui((layerAlpha << 24) | rgb), radius + grow);
		}
	}

	public static void circle(ImDrawList drawList, float cx, float cy, float radius, int fill, int border, float borderWidth) {
		if (((fill >>> 24) & 0xFF) > 0) {
			drawList.addCircleFilled(cx, cy, radius, imgui(fill), Math.max(12, (int) Math.ceil(radius)));
		}

		if (((border >>> 24) & 0xFF) > 0 && borderWidth > 0.0F) {
			drawList.addCircle(cx, cy, radius, imgui(border), Math.max(12, (int) Math.ceil(radius)), borderWidth);
		}
	}

	// ------------------------------------------------------------------
	// Text (baked Poppins fonts picked by weight and wanted pixel size)
	// ------------------------------------------------------------------

	public static void text(ImDrawList drawList, FontWeight weight, float size, float x, float y, int argb, String text) {
		if (text == null || text.isEmpty() || ((argb >>> 24) & 0xFF) == 0) {
			return;
		}

		ImFont font = ImGuiLayer.font(weight, size);

		if (font == null) {
			return;
		}

		ImGui.pushFont(font);
		drawList.addText(x, y, imgui(argb), text);
		ImGui.popFont();
	}

	public static void textCentered(ImDrawList drawList, FontWeight weight, float size, float centerX, float y, int argb, String text) {
		if (text == null || text.isEmpty()) {
			return;
		}

		text(drawList, weight, size, centerX - textWidth(weight, size, text) * 0.5F, y, argb, text);
	}

	public static void textCenteredBox(ImDrawList drawList, FontWeight weight, float size, float x, float y, float w, float h, int argb, String text) {
		if (text == null || text.isEmpty()) {
			return;
		}

		float tw = textWidth(weight, size, text);
		float th = lineHeight(weight, size);
		text(drawList, weight, size, x + (w - tw) * 0.5F, y + (h - th) * 0.5F, argb, text);
	}

	public static void textRight(ImDrawList drawList, FontWeight weight, float size, float rightX, float y, int argb, String text) {
		if (text == null || text.isEmpty()) {
			return;
		}

		text(drawList, weight, size, rightX - textWidth(weight, size, text), y, argb, text);
	}

	public static float textWidth(FontWeight weight, float size, String text) {
		if (text == null || text.isEmpty()) {
			return 0.0F;
		}

		ImFont font = ImGuiLayer.font(weight, size);

		if (font == null) {
			return 0.0F;
		}

		return font.calcTextSizeA(ImGuiLayer.bakedSize(size), Float.MAX_VALUE, 0.0F, text).x;
	}

	public static float lineHeight(FontWeight weight, float size) {
		float baked = ImGuiLayer.bakedSize(size);
		ImFont font = ImGuiLayer.font(weight, size);

		if (font == null) {
			return baked;
		}

		ImVec2 measured = font.calcTextSizeA(baked, Float.MAX_VALUE, 0.0F, "Ag");
		return Math.max(baked * 0.9F, measured.y);
	}

	/** Word-wraps text to {@code maxWidth}. */
	public static List<String> wrap(FontWeight weight, float size, String text, float maxWidth) {
		List<String> lines = new ArrayList<>();

		if (text == null || text.isEmpty()) {
			return lines;
		}

		for (String paragraph : text.split("\n", -1)) {
			if (paragraph.isEmpty()) {
				lines.add("");
				continue;
			}

			String[] words = paragraph.split(" ");
			StringBuilder line = new StringBuilder();

			for (String word : words) {
				String candidate = line.isEmpty() ? word : line + " " + word;

				if (!line.isEmpty() && textWidth(weight, size, candidate) > maxWidth) {
					lines.add(line.toString());
					line.setLength(0);
					line.append(word);
				} else {
					line.setLength(0);
					line.append(candidate);
				}
			}

			if (!line.isEmpty()) {
				lines.add(line.toString());
			}
		}

		return lines;
	}

	/** Shortens text to {@code maxWidth}, adding an ellipsis when needed. */
	public static String trim(FontWeight weight, float size, String text, float maxWidth) {
		if (text == null || text.isEmpty() || textWidth(weight, size, text) <= maxWidth) {
			return text == null ? "" : text;
		}

		String ellipsis = "...";
		float ellipsisWidth = textWidth(weight, size, ellipsis);

		if (ellipsisWidth >= maxWidth) {
			return ellipsis;
		}

		int low = 0;
		int high = text.length();

		while (low < high) {
			int mid = (low + high + 1) >>> 1;

			if (textWidth(weight, size, text.substring(0, mid)) + ellipsisWidth <= maxWidth) {
				low = mid;
			} else {
				high = mid - 1;
			}
		}

		return text.substring(0, low).stripTrailing() + ellipsis;
	}

	public static float clamp(float value) {
		return Math.max(0.0F, Math.min(1.0F, value));
	}

	public static float clamp(float value, float min, float max) {
		return Math.max(min, Math.min(max, value));
	}

	public static float lerp(float a, float b, float t) {
		return a + (b - a) * t;
	}

	public static float easeOut(float t) {
		float c = clamp(t);
		return 1.0F - (1.0F - c) * (1.0F - c) * (1.0F - c);
	}

	public static float smooth(float t) {
		float c = clamp(t);
		return c * c * (3.0F - 2.0F * c);
	}

	private static int clamp255(int value) {
		return Math.max(0, Math.min(255, value));
	}
}
