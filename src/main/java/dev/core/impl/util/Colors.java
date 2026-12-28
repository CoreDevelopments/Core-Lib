package dev.core.impl.util;

/** Small color helpers that avoid allocating. */
public final class Colors {
	private Colors() {
	}

	/** @return the ARGB color with a new alpha */
	public static int alpha(int argb, int alpha) {
		int a = Math.max(0, Math.min(255, alpha));
		return (a << 24) | (argb & 0x00FFFFFF);
	}

	/** @return a color from 0xAARRGGBB */
	public static int argb(int alpha, int red, int green, int blue) {
		return (clamp(alpha) << 24) | (clamp(red) << 16) | (clamp(green) << 8) | clamp(blue);
	}

	/** @return the alpha channel */
	public static int a(int argb) {
		return (argb >>> 24) & 0xFF;
	}

	/** @return the red channel */
	public static int r(int argb) {
		return (argb >> 16) & 0xFF;
	}

	/** @return the green channel */
	public static int g(int argb) {
		return (argb >> 8) & 0xFF;
	}

	/** @return the blue channel */
	public static int b(int argb) {
		return argb & 0xFF;
	}

	/** @return a mix of two colors, t in [0,1] */
	public static int lerp(int from, int to, float t) {
		float f = Math.max(0.0F, Math.min(1.0F, t));
		int aa = Math.round(a(from) * (1.0F - f) + a(to) * f);
		int rr = Math.round(r(from) * (1.0F - f) + r(to) * f);
		int gg = Math.round(g(from) * (1.0F - f) + g(to) * f);
		int bb = Math.round(b(from) * (1.0F - f) + b(to) * f);
		return argb(aa, rr, gg, bb);
	}

	/** @return the color with a multiplier on the alpha channel */
	public static int fade(int argb, float factor) {
		return alpha(argb, Math.round(a(argb) * Math.max(0.0F, Math.min(1.0F, factor))));
	}

	/** @return a full HSV to ARGB conversion */
	public static int hsv(float hue, float saturation, float value, int alpha) {
		float h = (hue % 360.0F + 360.0F) % 360.0F;
		float s = Math.max(0.0F, Math.min(1.0F, saturation));
		float v = Math.max(0.0F, Math.min(1.0F, value));
		float c = v * s;
		float x = c * (1.0F - Math.abs((h / 60.0F) % 2.0F - 1.0F));
		float m = v - c;
		float rr;
		float gg;
		float bb;

		if (h < 60.0F) {
			rr = c; gg = x; bb = 0.0F;
		} else if (h < 120.0F) {
			rr = x; gg = c; bb = 0.0F;
		} else if (h < 180.0F) {
			rr = 0.0F; gg = c; bb = x;
		} else if (h < 240.0F) {
			rr = 0.0F; gg = x; bb = c;
		} else if (h < 300.0F) {
			rr = x; gg = 0.0F; bb = c;
		} else {
			rr = c; gg = 0.0F; bb = x;
		}

		return argb(alpha, Math.round((rr + m) * 255.0F), Math.round((gg + m) * 255.0F), Math.round((bb + m) * 255.0F));
	}

	/** @return the hue of a color, in degrees */
	public static float hue(int argb) {
		float rr = r(argb) / 255.0F;
		float gg = g(argb) / 255.0F;
		float bb = b(argb) / 255.0F;
		float max = Math.max(rr, Math.max(gg, bb));
		float min = Math.min(rr, Math.min(gg, bb));
		float delta = max - min;

		if (delta < 0.0001F) {
			return 0.0F;
		}

		float hue;

		if (max == rr) {
			hue = 60.0F * (((gg - bb) / delta) % 6.0F);
		} else if (max == gg) {
			hue = 60.0F * (((bb - rr) / delta) + 2.0F);
		} else {
			hue = 60.0F * (((rr - gg) / delta) + 4.0F);
		}

		return (hue % 360.0F + 360.0F) % 360.0F;
	}

	/** @return the saturation of a color */
	public static float saturation(int argb) {
		float max = Math.max(r(argb), Math.max(g(argb), b(argb))) / 255.0F;
		float min = Math.min(r(argb), Math.min(g(argb), b(argb))) / 255.0F;
		return max <= 0.0F ? 0.0F : (max - min) / max;
	}

	/** @return the brightness of a color */
	public static float brightness(int argb) {
		return Math.max(r(argb), Math.max(g(argb), b(argb))) / 255.0F;
	}

	/** @return the color as {@code #AARRGGBB} */
	public static String hex(int argb) {
		return String.format("#%08X", argb);
	}

	/** @return the color as {@code AARRGGBB}, without the hash */
	public static String hexRaw(int argb) {
		return String.format("%08X", argb);
	}

	/**
	 * Parses a hex color.
	 *
	 * @param text the text, with or without a leading #
	 * @return the color, or {@code null}
	 */
	public static Integer parseHex(String text) {
		if (text == null) {
			return null;
		}

		String cleaned = text.trim().replace("#", "").replace(" ", "");

		try {
			if (cleaned.length() == 6) {
				return 0xFF000000 | Integer.parseUnsignedInt(cleaned, 16);
			}

			if (cleaned.length() == 8) {
				return (int) Long.parseLong(cleaned, 16);
			}
		} catch (NumberFormatException ignored) {
		}

		return null;
	}

	private static int clamp(int value) {
		return Math.max(0, Math.min(255, value));
	}
}
