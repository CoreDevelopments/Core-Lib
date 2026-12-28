package dev.core.impl.hud;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Util;

import dev.core.api.CoreLib;
import dev.core.api.hud.Hud;
import dev.core.impl.util.Io;

/** HUD widgets with persisted anchors and a drag editor. */
public final class HudManagerImpl implements Hud {
	private final Map<String, WidgetImpl> widgets = new LinkedHashMap<>();
	private final Path file = Io.baseDir().resolve("hud.json");
	private boolean editorOpen;
	private ScheduledFuture<?> pendingSave;
	private final Map<String, Stored> storedWidgets = new LinkedHashMap<>();

	public HudManagerImpl() {
		load();
	}

	private void load() {
		JsonObject json = Io.readObject(file);

		if (json == null || !json.has("widgets") || !json.get("widgets").isJsonObject()) {
			return;
		}

		for (Map.Entry<String, JsonElement> entry : json.getAsJsonObject("widgets").entrySet()) {
			if (!entry.getValue().isJsonObject()) {
				continue;
			}

			JsonObject object = entry.getValue().getAsJsonObject();
			Stored stored = new Stored(
				object.has("x") ? object.get("x").getAsInt() : 0,
				object.has("y") ? object.get("y").getAsInt() : 0,
				object.has("scale") ? object.get("scale").getAsFloat() : 1.0F,
				parseAnchor(object.has("anchor") ? object.get("anchor").getAsString() : "TOP_LEFT"),
				!object.has("visible") || object.get("visible").getAsBoolean()
			);
			storedWidgets.put(entry.getKey(), stored);
		}
	}

	@Override
	public Widget registerText(String moduleId, String id, String label, Supplier<String> text, int color) {
		WidgetImpl widget = new WidgetImpl(moduleId, id, label, text, null, 0, 0, color);
		add(widget);
		return widget;
	}

	@Override
	public Widget register(String moduleId, String id, String label, int width, int height, Renderer renderer) {
		WidgetImpl widget = new WidgetImpl(moduleId, id, label, null, renderer, width, height, 0xFFFFFFFF);
		add(widget);
		return widget;
	}

	private void add(WidgetImpl widget) {
		String key = widget.moduleId() + ":" + widget.id();
		Stored stored = storedWidgets.get(key);

		if (stored != null) {
			widget.setPosition(stored.x(), stored.y());
			widget.setScale(stored.scale());
			widget.setAnchor(stored.anchor());
			widget.setVisible(stored.visible());
		}

		widgets.put(key, widget);
	}

	@Override
	public List<Widget> widgets() {
		return new ArrayList<>(widgets.values());
	}

	@Override
	public List<Widget> widgets(String moduleId) {
		List<Widget> list = new ArrayList<>();

		for (WidgetImpl widget : widgets.values()) {
			if (widget.moduleId().equals(moduleId)) {
				list.add(widget);
			}
		}

		return list;
	}

	@Override
	public void renderWidget(GuiGraphics graphics, Font font, Widget widget, int x, int y) {
		if (!(widget instanceof WidgetImpl impl)) {
			return;
		}

		graphics.pose().pushMatrix();
		graphics.pose().translate(x, y);
		graphics.pose().scale(impl.scale, impl.scale);

		if (impl.text != null) {
			String value = impl.text.get();

			if (value == null || value.isEmpty()) {
				value = impl.label;
			}

			graphics.drawString(font, value, 0, 0, impl.color, false);
		} else if (impl.renderer != null) {
			impl.renderer.render(graphics, font, impl, 0, 0, impl.scale);
		}

		graphics.pose().popMatrix();
	}

	@Override
	public void save() {
		JsonObject root = new JsonObject();
		root.addProperty("schema", 1);
		JsonObject stored = new JsonObject();

		for (WidgetImpl widget : widgets.values()) {
			JsonObject object = new JsonObject();
			object.addProperty("x", widget.x());
			object.addProperty("y", widget.y());
			object.addProperty("scale", widget.scale());
			object.addProperty("anchor", widget.anchor().name());
			object.addProperty("visible", widget.visible());
			stored.add(widget.moduleId() + ":" + widget.id(), object);
		}

		root.add("widgets", stored);
		Io.writeAsync(file, root);
	}

	void saveLater() {
		if (pendingSave != null) {
			pendingSave.cancel(false);
		}

		pendingSave = Io.executor().schedule(this::save, 300L, TimeUnit.MILLISECONDS);
	}

	@Override
	public boolean editorOpen() {
		return editorOpen;
	}

	public void setEditorOpen(boolean open) {
		editorOpen = open;
	}

	/** Draws every enabled widget. */
	public void render(GuiGraphics graphics, DeltaTracker delta) {
		if (editorOpen || widgets.isEmpty()) {
			return;
		}

		Minecraft minecraft = Minecraft.getInstance();

		if (minecraft.options.hideGui || minecraft.player == null) {
			return;
		}

		Font font = minecraft.font;
		int screenWidth = minecraft.getWindow().getGuiScaledWidth();
		int screenHeight = minecraft.getWindow().getGuiScaledHeight();
		int[] position = new int[2];

		for (WidgetImpl widget : widgets.values()) {
			if (!widget.visible()) {
				continue;
			}

			if (!widget.moduleId().equals("corelib") && !CoreLib.isEnabled(widget.moduleId())) {
				continue;
			}

			positionOf(widget, screenWidth, screenHeight, position);
			graphics.pose().pushMatrix();
			graphics.pose().translate(position[0], position[1]);
			graphics.pose().scale(widget.scale(), widget.scale());

			if (widget.text != null) {
				String text = widget.text.get();

				if (text != null && !text.isEmpty()) {
					graphics.drawString(font, text, 0, 0, widget.color, false);
				}
			} else if (widget.renderer != null) {
				widget.renderer.render(graphics, font, widget, 0, 0, widget.scale());
			}

			graphics.pose().popMatrix();
		}
	}

	/** @return the absolute x and y of a widget */
	public static int[] positionOf(Widget widget, int screenWidth, int screenHeight) {
		int[] out = new int[2];
		positionOf(widget, screenWidth, screenHeight, out);
		return out;
	}

	/** Writes the absolute x and y of a widget into {@code out}. No allocation. */
	public static void positionOf(Widget widget, int screenWidth, int screenHeight, int[] out) {
		int width = widget.width();
		int height = widget.height();
		int margin = 6;
		int x;
		int y;

		switch (widget.anchor()) {
			case TOP_LEFT -> { x = margin; y = margin; }
			case TOP_CENTER -> { x = screenWidth / 2 - width / 2; y = margin; }
			case TOP_RIGHT -> { x = screenWidth - width - margin; y = margin; }
			case CENTER_LEFT -> { x = margin; y = screenHeight / 2 - height / 2; }
			case CENTER -> { x = screenWidth / 2 - width / 2; y = screenHeight / 2 - height / 2; }
			case CENTER_RIGHT -> { x = screenWidth - width - margin; y = screenHeight / 2 - height / 2; }
			case BOTTOM_LEFT -> { x = margin; y = screenHeight - height - margin; }
			case BOTTOM_CENTER -> { x = screenWidth / 2 - width / 2; y = screenHeight - height - margin; }
			case BOTTOM_RIGHT -> { x = screenWidth - width - margin; y = screenHeight - height - margin; }
			default -> { x = margin; y = margin; }
		}

		out[0] = x + widget.x();
		out[1] = y + widget.y();
	}

	private static Anchor parseAnchor(String value) {
		try {
			return Anchor.valueOf(value);
		} catch (RuntimeException exception) {
			return Anchor.TOP_LEFT;
		}
	}

	private static final class WidgetImpl implements Widget {
		private final String moduleId;
		private final String id;
		private final String label;
		private final Supplier<String> text;
		private final Renderer renderer;
		private final int declaredWidth;
		private final int declaredHeight;
		private final int color;
		private int x;
		private int y;
		private float scale = 1.0F;
		private Anchor anchor = Anchor.TOP_LEFT;
		private boolean visible = true;

		private WidgetImpl(String moduleId, String id, String label, Supplier<String> text, Renderer renderer, int width, int height, int color) {
			this.moduleId = moduleId;
			this.id = id;
			this.label = label;
			this.text = text;
			this.renderer = renderer;
			this.declaredWidth = width;
			this.declaredHeight = height;
			this.color = color;
		}

		@Override
		public String moduleId() {
			return moduleId;
		}

		@Override
		public String id() {
			return id;
		}

		@Override
		public String label() {
			return label;
		}

		@Override
		public int x() {
			return x;
		}

		@Override
		public int y() {
			return y;
		}

		@Override
		public void setPosition(int newX, int newY) {
			x = newX;
			y = newY;
		}

		@Override
		public float scale() {
			return scale;
		}

		@Override
		public void setScale(float newScale) {
			scale = Math.max(0.5F, Math.min(3.0F, newScale));
		}

		@Override
		public Anchor anchor() {
			return anchor;
		}

		@Override
		public void setAnchor(Anchor newAnchor) {
			anchor = newAnchor == null ? Anchor.TOP_LEFT : newAnchor;
		}

		@Override
		public int width() {
			if (text == null) {
				return declaredWidth;
			}

			String value = text.get();
			return value == null || value.isEmpty() ? 0 : Minecraft.getInstance().font.width(value);
		}

		@Override
		public int height() {
			return text == null ? declaredHeight : Minecraft.getInstance().font.lineHeight;
		}

		@Override
		public boolean visible() {
			return visible;
		}

		@Override
		public void setVisible(boolean value) {
			visible = value;
		}
	}

	private record Stored(int x, int y, float scale, Anchor anchor, boolean visible) {
	}
}
