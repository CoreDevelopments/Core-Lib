package dev.core.api.hud;

import java.util.List;
import java.util.function.Supplier;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/**
 * A tiny HUD registry with a drag and drop position editor.
 *
 * <p>Modules register text lines (or custom renderers). The player moves them in
 * {@code CoreLib.openHudEditor()}. Positions, anchors and scales persist in
 * {@code config/corelib/hud.json}.
 */
public interface Hud {
	/** Where a widget is anchored on screen. */
	enum Anchor {
		TOP_LEFT,
		TOP_CENTER,
		TOP_RIGHT,
		CENTER_LEFT,
		CENTER,
		CENTER_RIGHT,
		BOTTOM_LEFT,
		BOTTOM_CENTER,
		BOTTOM_RIGHT
	}

	/** Custom draw code. Coordinates are already scaled. */
	@FunctionalInterface
	interface Renderer {
		void render(GuiGraphics graphics, Font font, Widget widget, int x, int y, float scale);
	}

	/** One registered HUD element. */
	interface Widget {
		String moduleId();

		String id();

		String label();

		int x();

		int y();

		void setPosition(int x, int y);

		float scale();

		void setScale(float scale);

		Anchor anchor();

		void setAnchor(Anchor anchor);

		/** @return width in GUI pixels at scale 1 */
		int width();

		/** @return height in GUI pixels at scale 1 */
		int height();

		boolean visible();

		void setVisible(boolean visible);
	}

	/**
	 * Registers a text line.
	 *
	 * @param moduleId the owning module
	 * @param id       the widget id
	 * @param label    the name shown in the editor
	 * @param text     the text supplier, called every frame; must be cheap
	 * @param color    the ARGB text color
	 * @return the widget
	 */
	Widget registerText(String moduleId, String id, String label, Supplier<String> text, int color);

	/**
	 * Registers a custom widget.
	 *
	 * @param moduleId the owning module
	 * @param id       the widget id
	 * @param label    the editor label
	 * @param width    the width in GUI pixels
	 * @param height   the height in GUI pixels
	 * @param renderer the draw code
	 * @return the widget
	 */
	Widget register(String moduleId, String id, String label, int width, int height, Renderer renderer);

	/** @return all widgets */
	List<Widget> widgets();

	/** @return widgets of one module */
	List<Widget> widgets(String moduleId);

	/**
	 * Draws one widget at an absolute position. Used by the editor.
	 *
	 * @param graphics the graphics
	 * @param font     the font
	 * @param widget   the widget
	 * @param x        the absolute x
	 * @param y        the absolute y
	 */
	void renderWidget(GuiGraphics graphics, Font font, Widget widget, int x, int y);

	/** Saves positions now. */
	void save();

	/** @return true when the editor is open */
	boolean editorOpen();
}
