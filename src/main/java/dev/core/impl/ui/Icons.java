package dev.core.impl.ui;

import imgui.ImDrawList;

import dev.core.impl.imgui.UiPainter;

/** Vector icons drawn with ImGui primitives. All icons live in a 24x24 box. */
public final class Icons {
	public static final int DOWNLOAD = 1;
	public static final int SEARCH = 2;
	public static final int RESET = 3;
	public static final int CHEVRON_DOWN = 4;
	public static final int CHEVRON_RIGHT = 5;
	public static final int CHEVRON_UP = 6;
	public static final int CHECK = 7;
	public static final int CLOSE = 8;
	public static final int PLUS = 9;
	public static final int MINUS = 10;
	public static final int TRASH = 11;
	public static final int GRID = 12;
	public static final int USERS = 13;
	public static final int USER = 14;
	public static final int BOOKMARK = 15;
	public static final int PALETTE = 16;
	public static final int KEYBOARD = 17;
	public static final int HISTORY = 18;
	public static final int MONITOR = 19;
	public static final int BUG = 20;
	public static final int SLIDERS = 21;
	public static final int SPARKLE = 22;
	public static final int GLOBE = 23;
	public static final int SWORDS = 24;
	public static final int BOX = 25;
	public static final int COPY = 26;
	public static final int FILE = 27;
	public static final int INFO = 28;
	public static final int ARROW_RIGHT = 29;
	public static final int LINK = 30;
	public static final int BRAND = 31;
	public static final int LAYERS = 32;
	public static final int CHEVRON_LEFT = 33;

	private Icons() {
	}

	public static void draw(ImDrawList drawList, int icon, float cx, float cy, float size, int argb, float stroke) {
		if (icon <= 0 || size <= 0.0F || ((argb >>> 24) & 0xFF) == 0) {
			return;
		}

		DrawContext context = new DrawContext(drawList, cx, cy, size / 24.0F, UiPainter.imgui(argb), Math.max(1.0F, stroke));
		context.icon(icon);
	}

	private static final class DrawContext {
		private final ImDrawList dl;
		private final float cx;
		private final float cy;
		private final float u;
		private final int color;
		private final float stroke;

		private DrawContext(ImDrawList dl, float cx, float cy, float u, int color, float stroke) {
			this.dl = dl;
			this.cx = cx;
			this.cy = cy;
			this.u = u;
			this.color = color;
			this.stroke = stroke;
		}

		private float x(float v) {
			return cx + v * u;
		}

		private float y(float v) {
			return cy + v * u;
		}

		private void line(float x1, float y1, float x2, float y2) {
			dl.addLine(x(x1), y(y1), x(x2), y(y2), color, stroke);
		}

		private void polyline(float... points) {
			for (int i = 0; i + 3 < points.length; i += 2) {
				line(points[i], points[i + 1], points[i + 2], points[i + 3]);
			}
		}

		private void circleOutline(float ox, float oy, float r) {
			dl.addCircle(x(ox), y(oy), r * u, color, 0, stroke);
		}

		private void circleFilled(float ox, float oy, float r) {
			dl.addCircleFilled(x(ox), y(oy), r * u, color, Math.max(10, (int) Math.ceil(r * 1.5F)));
		}

		private void rect(float ox, float oy, float w, float h, float radius) {
			dl.addRectFilled(x(ox), y(oy), x(ox + w), y(oy + h), color, radius * u);
		}

		private void rectOutline(float ox, float oy, float w, float h, float radius) {
			dl.addRect(x(ox), y(oy), x(ox + w), y(oy + h), color, radius * u, 0, stroke);
		}

		/** Arc in degrees, 0 = right, clockwise. */
		private void arc(float ox, float oy, float r, float startDeg, float endDeg) {
			int segments = Math.max(8, Math.round(Math.abs(endDeg - startDeg) / 15.0F));
			float prevX = 0.0F;
			float prevY = 0.0F;

			for (int i = 0; i <= segments; i++) {
				double angle = Math.toRadians(startDeg + (endDeg - startDeg) * (i / (float) segments));
				float px = ox + (float) Math.cos(angle) * r;
				float py = oy + (float) Math.sin(angle) * r;

				if (i > 0) {
					line(prevX, prevY, px, py);
				}

				prevX = px;
				prevY = py;
			}
		}

		private void ellipse(float ox, float oy, float rx, float ry) {
			int segments = 28;
			float prevX = 0.0F;
			float prevY = 0.0F;

			for (int i = 0; i <= segments; i++) {
				double angle = Math.PI * 2.0 * i / segments;
				float px = ox + (float) Math.cos(angle) * rx;
				float py = oy + (float) Math.sin(angle) * ry;

				if (i > 0) {
					line(prevX, prevY, px, py);
				}

				prevX = px;
				prevY = py;
			}
		}

		private void icon(int id) {
			switch (id) {
				case DOWNLOAD -> {
					line(0, -7, 0, 3);
					polyline(-4, -1, 0, 3.2F, 4, -1);
					polyline(-6, 6.2F, 6, 6.2F);
				}
				case SEARCH -> {
					circleOutline(-1.6F, -1.6F, 5.4F);
					line(2.6F, 2.6F, 7.2F, 7.2F);
				}
				case RESET -> {
					arc(0, 0, 6.4F, -50, 240);
					polyline(-0.2F, -7.6F, 4.6F, -6.2F, 2.6F, -1.8F);
				}
				case CHEVRON_DOWN -> polyline(-5, -2.4F, 0, 2.6F, 5, -2.4F);
				case CHEVRON_RIGHT -> polyline(-2.4F, -5, 2.6F, 0, -2.4F, 5);
				case CHEVRON_LEFT -> polyline(2.4F, -5, -2.6F, 0, 2.4F, 5);
				case CHEVRON_UP -> polyline(-5, 2.4F, 0, -2.6F, 5, 2.4F);
				case CHECK -> polyline(-6.2F, 0.6F, -2.0F, 4.8F, 6.6F, -4.6F);
				case CLOSE -> {
					line(-5.4F, -5.4F, 5.4F, 5.4F);
					line(5.4F, -5.4F, -5.4F, 5.4F);
				}
				case PLUS -> {
					line(0, -6.5F, 0, 6.5F);
					line(-6.5F, 0, 6.5F, 0);
				}
				case MINUS -> line(-6.5F, 0, 6.5F, 0);
				case TRASH -> {
					line(-6.5F, -4.4F, 6.5F, -4.4F);
					polyline(-2.4F, -4.4F, -2.4F, -7, 2.4F, -7, 2.4F, -4.4F);
					polyline(-4.6F, -4.4F, -3.6F, 7, 3.6F, 7, 4.6F, -4.4F);
					line(-1.4F, -1.2F, -1.4F, 4);
					line(1.4F, -1.2F, 1.4F, 4);
				}
				case GRID -> {
					rect(-8.2F, -8.2F, 7, 7, 2.0F);
					rect(1.2F, -8.2F, 7, 7, 2.0F);
					rect(-8.2F, 1.2F, 7, 7, 2.0F);
					rect(1.2F, 1.2F, 7, 7, 2.0F);
				}
				case USERS -> {
					circleOutline(-3.2F, -3.6F, 2.8F);
					arc(-3.2F, 7.4F, 5.4F, 195, 345);
					circleOutline(4.2F, -2.2F, 2.2F);
					arc(4.2F, 8.2F, 4.0F, 200, 330);
				}
				case USER -> {
					circleOutline(0, -4.0F, 3.3F);
					arc(0, 8.2F, 5.8F, 200, 340);
				}
				case BOOKMARK -> {
					polyline(-4.4F, -7, 4.4F, -7, 4.4F, 7.2F, 0, 3.2F, -4.4F, 7.2F, -4.4F, -7);
				}
				case LAYERS -> {
					polyline(0, -7.4F, 7.2F, -3.4F, 0, 0.6F, -7.2F, -3.4F, 0, -7.4F);
					polyline(-7.2F, 1.4F, 0, 5.4F, 7.2F, 1.4F);
					polyline(-7.2F, 5.2F, 0, 9.0F, 7.2F, 5.2F);
				}
				case PALETTE -> {
					circleOutline(0, 0, 6.6F);
					circleFilled(-3.3F, -2.0F, 1.2F);
					circleFilled(0.2F, -4.0F, 1.2F);
					circleFilled(3.7F, -2.2F, 1.2F);
					circleFilled(3.4F, 2.0F, 1.2F);
					circleOutline(-1.6F, 2.6F, 1.9F);
				}
				case KEYBOARD -> {
					rectOutline(-8.6F, -5.6F, 17.2F, 11.2F, 2.6F);
					rect(-5.8F, -2.8F, 2.0F, 2.0F, 0.6F);
					rect(-2.8F, -2.8F, 2.0F, 2.0F, 0.6F);
					rect(0.2F, -2.8F, 2.0F, 2.0F, 0.6F);
					rect(-5.8F, 0.4F, 2.0F, 2.0F, 0.6F);
					rect(-2.8F, 0.4F, 7.6F, 2.0F, 0.6F);
				}
				case HISTORY -> {
					circleOutline(0, 0, 6.6F);
					line(0, 0, 0, -4.2F);
					line(0, 0, 3.2F, 1.6F);
					polyline(-6.4F, -5.4F, -6.4F, -1.4F, -2.4F, -1.4F);
				}
				case MONITOR -> {
					rectOutline(-8.2F, -6.6F, 16.4F, 11.2F, 2.4F);
					line(0, 4.6F, 0, 8.0F);
					line(-4.4F, 8.0F, 4.4F, 8.0F);
				}
				case BUG -> {
					circleOutline(0, 1.0F, 5.2F);
					circleOutline(0, -5.4F, 2.2F);
					line(-4.4F, -2.4F, -8.2F, -4.2F);
					line(4.4F, -2.4F, 8.2F, -4.2F);
					line(-4.6F, 1.0F, -8.6F, 1.0F);
					line(4.6F, 1.0F, 8.6F, 1.0F);
					line(-4.2F, 4.4F, -7.4F, 6.6F);
					line(4.2F, 4.4F, 7.4F, 6.6F);
				}
				case SLIDERS -> {
					line(-8, -4.8F, 8, -4.8F);
					line(-8, 0, 8, 0);
					line(-8, 4.8F, 8, 4.8F);
					circleFilled(-2.4F, -4.8F, 2.4F);
					circleFilled(3.2F, 0, 2.4F);
					circleFilled(-4.0F, 4.8F, 2.4F);
				}
				case SPARKLE -> {
					polyline(0, -8, 1.8F, -1.8F, 8, 0, 1.8F, 1.8F, 0, 8, -1.8F, 1.8F, -8, 0, -1.8F, -1.8F, 0, -8);
					circleFilled(5.6F, -5.4F, 1.3F);
				}
				case GLOBE -> {
					circleOutline(0, 0, 7.0F);
					line(-7, 0, 7, 0);
					ellipse(0, 0, 3.1F, 7.0F);
				}
				case SWORDS -> {
					line(-6.2F, 6.2F, 5.4F, -5.4F);
					line(6.2F, 6.2F, -5.4F, -5.4F);
					line(1.4F, -7.2F, 7.0F, -1.6F);
					line(-1.4F, -7.2F, -7.0F, -1.6F);
					line(-7.6F, 7.6F, -4.6F, 4.6F);
					line(7.6F, 7.6F, 4.6F, 4.6F);
				}
				case BOX -> {
					polyline(0, -7.6F, 7.2F, -3.8F, 0, 0, -7.2F, -3.8F, 0, -7.6F);
					line(0, 0, 0, 7.8F);
					polyline(-7.2F, -3.8F, -7.2F, 4.0F, 0, 7.8F, 7.2F, 4.0F, 7.2F, -3.8F);
				}
				case COPY -> {
					rectOutline(-7.4F, -6.6F, 9.8F, 11.8F, 2.2F);
					rectOutline(-2.0F, -1.2F, 9.8F, 11.8F, 2.2F);
				}
				case FILE -> {
					polyline(-5.4F, -7.4F, 1.8F, -7.4F, 5.6F, -3.4F, 5.6F, 7.4F, -5.4F, 7.4F, -5.4F, -7.4F);
					polyline(1.8F, -7.4F, 1.8F, -3.4F, 5.6F, -3.4F);
				}
				case INFO -> {
					circleOutline(0, 0, 7.0F);
					circleFilled(0, -3.8F, 1.1F);
					line(0, -0.8F, 0, 4.2F);
				}
				case ARROW_RIGHT -> {
					line(-6.5F, 0, 6.0F, 0);
					polyline(1.2F, -4.8F, 6.2F, 0, 1.2F, 4.8F);
				}
				case LINK -> {
					arc(-4.0F, 0, 3.9F, 50, 310);
					arc(4.0F, 0, 3.9F, 230, 490);
					line(-2.0F, 0, 2.0F, 0);
				}
				case BRAND -> {
					circleOutline(0, 0, 6.8F);
					circleFilled(0, 0, 3.0F);
					circleOutline(0, 0, 9.8F);
				}
				default -> {
				}
			}
		}
	}
}
