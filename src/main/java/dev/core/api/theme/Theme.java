package dev.core.api.theme;

/**
 * An immutable theme snapshot used by every Core Lib screen.
 *
 * <p>Modules can read {@link dev.core.api.CoreLib#themes()} to match the
 * accent color in their own UI.
 */
public record Theme(
	String id,
	String name,
	boolean light,
	int accent,
	int background,
	int panel,
	int panelAlt,
	int text,
	int textDim,
	int border,
	int success,
	int warning,
	int error,
	float cornerRadius,
	float uiScale,
	float animationSpeed,
	float fontScale
) {
	/** @return the accent color with a custom alpha */
	public int accent(float alpha) {
		int a = Math.max(0, Math.min(255, Math.round(alpha * 255.0F)));
		return (a << 24) | (accent & 0x00FFFFFF);
	}

	/** @return a panel color with a custom alpha */
	public int panel(float alpha) {
		int a = Math.max(0, Math.min(255, Math.round(alpha * 255.0F)));
		return (a << 24) | (panel & 0x00FFFFFF);
	}

	/** @return the color for a config setting state */
	public int forState(boolean on) {
		return on ? success : textDim;
	}

	/** @return the color for a module badge */
	public int forBadge(String badge, boolean on) {
		return switch (badge) {
			case "Error" -> error;
			case "Reload needed" -> warning;
			case "Enabled" -> success;
			default -> on ? success : textDim;
		};
	}

	/** @return the accent mixed into a surface, for selected rows */
	public int selectedSurface() {
		return blend(panel, accent, light ? 0.16F : 0.22F);
	}

	/** @return a color mixed towards the theme surface */
	public int blend(int color, int other, float amount) {
		float t = Math.max(0.0F, Math.min(1.0F, amount));
		int aa = Math.round(((color >>> 24) & 0xFF) * (1.0F - t) + ((other >>> 24) & 0xFF) * t);
		int rr = Math.round(((color >> 16) & 0xFF) * (1.0F - t) + ((other >> 16) & 0xFF) * t);
		int gg = Math.round(((color >> 8) & 0xFF) * (1.0F - t) + ((other >> 8) & 0xFF) * t);
		int bb = Math.round((color & 0xFF) * (1.0F - t) + (other & 0xFF) * t);
		return (aa << 24) | (rr << 16) | (gg << 8) | bb;
	}

	/** @return the default Midnight theme, used before the theme manager is ready */
	public static Theme fallback() {
		return new Theme(
			"midnight", "Midnight", false,
			0xFF4F8DFF, 0xFF0A0F1E, 0xFF111A2E, 0xFF182338, 0xFFF0F4FC, 0xFF93A1BD, 0xFF26334D,
			0xFF4CD98A, 0xFFF5C451, 0xFFFF6070,
			18.0F, 1.0F, 1.0F, 1.0F
		);
	}

	/** Internal helper so screens can copy a theme with a font scale. */
	public Theme withFontScale(float scale) {
		return new Theme(id, name, light, accent, background, panel, panelAlt, text, textDim, border, success, warning, error, cornerRadius, uiScale, animationSpeed, scale);
	}

	/** Internal helper so screens can copy a theme with a UI scale. */
	public Theme withUiScale(float scale) {
		return new Theme(id, name, light, accent, background, panel, panelAlt, text, textDim, border, success, warning, error, cornerRadius, scale, animationSpeed, fontScale);
	}

}
