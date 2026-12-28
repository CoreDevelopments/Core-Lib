package dev.core.impl.notify;

import java.util.ArrayList;
import java.util.List;

import imgui.ImDrawList;
import imgui.ImGui;
import imgui.ImGuiIO;
import imgui.flag.ImGuiWindowFlags;
import imgui.flag.ImGuiStyleVar;
import net.minecraft.util.Util;

import dev.core.api.CoreLib;
import dev.core.api.notify.NotificationType;
import dev.core.api.notify.Notifier;
import dev.core.api.theme.Theme;
import dev.core.impl.imgui.FontWeight;
import dev.core.impl.imgui.ImGuiLayer;
import dev.core.impl.imgui.UiPainter;

/**
 * Draws the toast stack as dark frosted pills: a coloured ring icon, a bold
 * title, wrapped text and a slide-in animation from the configured corner.
 */
public final class ToastRenderer {
	/** Time the fade out takes; also used by the notifier to prune old toasts. */
	public static final int FADE_OUT_MS = 260;
	private static final long FADE_IN_MS = 240L;

	private static final int COLOR_INFO = 0xFF1E9BFF;
	private static final int COLOR_SUCCESS = 0xFF35C36A;
	private static final int COLOR_WARNING = 0xFFF2B233;
	private static final int COLOR_ERROR = 0xFFF25866;

	private ToastRenderer() {
	}

	public static boolean isActive() {
		NotifierImpl notifier = NotifierImpl.active();
		return notifier != null && notifier.hasActive();
	}

	/** Draws every visible toast. Called inside an active ImGui frame. */
	public static void render() {
		NotifierImpl notifier = NotifierImpl.active();

		if (notifier == null || !ImGuiLayer.isReady()) {
			return;
		}

		long now = Util.getMillis();
		List<NotifierImpl.Toast> toasts = notifier.activeToasts(now);

		if (toasts.isEmpty()) {
			return;
		}

		ImGuiIO io = ImGui.getIO();
		float displayW = io.getDisplaySizeX();
		float displayH = io.getDisplaySizeY();
		Theme theme = CoreLib.themes().current();
		float scale = UiPainter.clamp(Math.min(displayW / 1400.0F, displayH / 800.0F), 0.75F, 2.2F) * Math.max(0.85F, Math.min(1.25F, theme.uiScale()));
		float titlePx = 16.5F * scale;
		float bodyPx = 13.5F * scale;
		float iconD = 34.0F * scale;
		float padLeft = 18.0F * scale;
		float padRight = 22.0F * scale;
		float padY = 18.0F * scale;
		float iconGap = 14.0F * scale;
		float margin = 16.0F * scale;
		float gapY = 10.0F * scale;
		float toastW = Math.min(460.0F * scale, displayW - margin * 2.0F);
		float bodyW = toastW - padLeft - iconD - iconGap - padRight;
		float titleLineH = UiPainter.lineHeight(FontWeight.BOLD, titlePx);
		float bodyLineH = UiPainter.lineHeight(FontWeight.REGULAR, bodyPx);
		float bodyStep = bodyLineH * 1.08F;
		float titleGap = 3.0F * scale;
		boolean right = notifier.position() == Notifier.Position.TOP_RIGHT || notifier.position() == Notifier.Position.BOTTOM_RIGHT;
		boolean bottom = notifier.position() == Notifier.Position.BOTTOM_LEFT || notifier.position() == Notifier.Position.BOTTOM_RIGHT;

		List<Layout> layouts = new ArrayList<>();
		float cursor = 0.0F;
		float minX = Float.MAX_VALUE;
		float minY = Float.MAX_VALUE;
		float maxX = -Float.MAX_VALUE;
		float maxY = -Float.MAX_VALUE;

		for (NotifierImpl.Toast toast : toasts) {
			long age = Math.max(0L, now - toast.createdAt());
			long remaining = toast.createdAt() + toast.durationMs() - now;
			float in = UiPainter.easeOut(age / (float) FADE_IN_MS);
			float out = UiPainter.clamp(remaining / (float) FADE_OUT_MS);
			float alpha = Math.min(in, out);

			if (alpha <= 0.01F) {
				continue;
			}

			List<String> lines = toast.message().isEmpty() ? List.of() : UiPainter.wrap(FontWeight.REGULAR, bodyPx, toast.message(), bodyW);

			if (lines.size() > 5) {
				lines = new ArrayList<>(lines.subList(0, 5));
				lines.set(4, UiPainter.trim(FontWeight.REGULAR, bodyPx, lines.get(4) + " ...", bodyW));
			}

			float contentH = titleLineH + (lines.isEmpty() ? 0.0F : titleGap + (lines.size() - 1) * bodyStep + bodyLineH);
			float toastH = Math.max(contentH + padY * 2.0F, iconD + padY * 1.5F);
			float slide = (1.0F - in) * 40.0F * scale;
			float x = right ? displayW - margin - toastW + slide : margin - slide;
			float y = bottom ? displayH - margin - cursor - toastH : margin + cursor;
			cursor += toastH + gapY;

			layouts.add(new Layout(toast, lines, x, y, toastW, toastH, alpha, titleLineH, bodyLineH, bodyStep, titleGap, padY, padLeft, padRight, iconGap, iconD));
			minX = Math.min(minX, x);
			minY = Math.min(minY, y);
			maxX = Math.max(maxX, x + toastW);
			maxY = Math.max(maxY, y + toastH);
		}

		if (layouts.isEmpty()) {
			return;
		}

		// A tight window around the stack: it only takes input where the toasts are.
		float winX = Math.max(0.0F, minX - 20.0F * scale);
		float winY = Math.max(0.0F, minY - 20.0F * scale);
		float winW = Math.min(displayW, maxX + 20.0F * scale) - winX;
		float winH = Math.min(displayH, maxY + 24.0F * scale) - winY;
		int flags = ImGuiWindowFlags.NoTitleBar | ImGuiWindowFlags.NoResize | ImGuiWindowFlags.NoMove | ImGuiWindowFlags.NoCollapse
			| ImGuiWindowFlags.NoSavedSettings | ImGuiWindowFlags.NoBringToFrontOnFocus | ImGuiWindowFlags.NoNavFocus
			| ImGuiWindowFlags.NoScrollbar | ImGuiWindowFlags.NoScrollWithMouse | ImGuiWindowFlags.NoBackground
			| ImGuiWindowFlags.NoFocusOnAppearing;

		ImGui.setNextWindowPos(winX, winY, imgui.flag.ImGuiCond.Always);
		ImGui.setNextWindowSize(winW, winH, imgui.flag.ImGuiCond.Always);
		ImGui.pushStyleVar(ImGuiStyleVar.WindowPadding, 0.0F, 0.0F);
		ImGui.begin("##corelib_toasts", flags);
		ImDrawList drawList = ImGui.getWindowDrawList();

		for (Layout layout : layouts) {
			drawToast(drawList, layout, scale, notifier);
		}

		ImGui.end();
		ImGui.popStyleVar();
	}

	private static void drawToast(ImDrawList drawList, Layout layout, float scale, NotifierImpl notifier) {
		NotifierImpl.Toast toast = layout.toast;
		float alpha = layout.alpha;
		float radius = Math.min(21.0F * scale, layout.h * 0.5F);

		ImGui.setCursorScreenPos(layout.x, layout.y);
		ImGui.pushID(toast.createdAt());
		ImGui.invisibleButton("toast", layout.w, layout.h);
		boolean hovered = ImGui.isItemHovered();
		boolean clicked = ImGui.isItemClicked();
		ImGui.popID();

		int shadow = UiPainter.rgba(0, 0, 0, 0.32F * alpha);
		UiPainter.shadow(drawList, layout.x, layout.y, layout.w, layout.h, radius, shadow, 9.0F * scale, 4.0F * scale);

		int background = UiPainter.rgba(27, 29, 27, 0.86F * alpha);

		if (hovered) {
			background = UiPainter.rgba(42, 45, 42, 0.92F * alpha);
		}

		UiPainter.rect(drawList, layout.x, layout.y, layout.w, layout.h, radius, background);
		// Soft top sheen and a light border give the pill its frosted glass look.
		UiPainter.rect(drawList, layout.x + radius * 0.6F, layout.y + 1.0F, layout.w - radius * 1.2F, 1.2F * scale, 0.6F * scale, UiPainter.rgba(255, 255, 255, 0.10F * alpha));
		UiPainter.rectOutline(drawList, layout.x + 0.5F, layout.y + 0.5F, layout.w - 1.0F, layout.h - 1.0F, radius, UiPainter.rgba(255, 255, 255, 0.20F * alpha), 1.2F);

		int typeColor = typeColor(toast.type());
		typeColor = UiPainter.alpha(typeColor, alpha);
		float cx = layout.x + layout.padLeft + layout.iconD * 0.5F;
		float cy = layout.y + layout.h * 0.5F;
		float r = layout.iconD * 0.5F - 1.0F * scale;
		drawList.addCircle(cx, cy, r, UiPainter.imgui(typeColor), 0, 3.0F * scale);
		drawTypeGlyph(drawList, toast.type(), cx, cy, scale, typeColor);

		float textX = layout.x + layout.padLeft + layout.iconD + layout.iconGap;
		float contentH = layout.titleLineH + (layout.lines.isEmpty() ? 0.0F : layout.titleGap + (layout.lines.size() - 1) * layout.bodyStep + layout.bodyLineH);
		float textY = layout.y + (layout.h - contentH) * 0.5F;
		String title = UiPainter.trim(FontWeight.BOLD, 16.5F * scale, toast.title(), layout.w - (textX - layout.x) - layout.padRight);
		UiPainter.text(drawList, FontWeight.BOLD, 16.5F * scale, textX, textY, UiPainter.rgba(255, 255, 255, 0.97F * alpha), title);

		if (!layout.lines.isEmpty()) {
			float lineY = textY + layout.titleLineH + layout.titleGap;
			int bodyColor = UiPainter.rgba(213, 215, 210, 0.93F * alpha);

			for (String line : layout.lines) {
				UiPainter.text(drawList, FontWeight.REGULAR, 13.5F * scale, textX, lineY, bodyColor, line);
				lineY += layout.bodyStep;
			}
		}

		if (clicked) {
			notifier.dismiss(toast);
		}
	}

	private static int typeColor(NotificationType type) {
		return switch (type) {
			case INFO -> COLOR_INFO;
			case SUCCESS -> COLOR_SUCCESS;
			case WARNING -> COLOR_WARNING;
			case ERROR -> COLOR_ERROR;
		};
	}

	private static void drawTypeGlyph(ImDrawList drawList, NotificationType type, float cx, float cy, float s, int color) {
		int imguiColor = UiPainter.imgui(color);
		float thickness = 2.2F * s;
		float x = cx;
		float y = cy;

		switch (type) {
			case INFO -> {
				// Info glyph: a downward arrow over a tray.
				drawList.addLine(x, y - 7.0F * s, x, y + 4.0F * s, imguiColor, thickness);
				drawList.addLine(x - 4.2F * s, y, x, y + 4.2F * s, imguiColor, thickness);
				drawList.addLine(x + 4.2F * s, y, x, y + 4.2F * s, imguiColor, thickness);
				drawList.addLine(x - 6.5F * s, y + 8.0F * s, x + 6.5F * s, y + 8.0F * s, imguiColor, thickness);
			}
			case SUCCESS -> {
				drawList.addLine(x - 6.0F * s, y + 0.5F * s, x - 1.8F * s, y + 4.6F * s, imguiColor, thickness);
				drawList.addLine(x - 1.8F * s, y + 4.6F * s, x + 6.2F * s, y - 4.2F * s, imguiColor, thickness);
			}
			case WARNING -> {
				drawList.addLine(x, y - 6.5F * s, x, y + 1.8F * s, imguiColor, thickness);
				drawList.addCircleFilled(x, y + 6.2F * s, 1.6F * s, imguiColor);
			}
			case ERROR -> {
				drawList.addLine(x - 5.2F * s, y - 5.2F * s, x + 5.2F * s, y + 5.2F * s, imguiColor, thickness);
				drawList.addLine(x + 5.2F * s, y - 5.2F * s, x - 5.2F * s, y + 5.2F * s, imguiColor, thickness);
			}
		}
	}

	private record Layout(
		NotifierImpl.Toast toast,
		List<String> lines,
		float x,
		float y,
		float w,
		float h,
		float alpha,
		float titleLineH,
		float bodyLineH,
		float bodyStep,
		float titleGap,
		float padY,
		float padLeft,
		float padRight,
		float iconGap,
		float iconD
	) {
	}
}
