package dev.core.api.theme;

/**
 * The glass finish used by every Core Lib screen.
 *
 * <p>Light and White glass use the light color variant of the active theme,
 * Dark and Gray glass use the dark variant. The choice persists in
 * {@code config/corelib/theme.json} and applies to all Core Lib screens.
 */
public enum GlassStyle {
	LIGHT("light", "Light Glass", true),
	DARK("dark", "Dark Glass", false),
	GRAY("gray", "Gray Glass", false),
	WHITE("white", "White Glass", true);

	private final String id;
	private final String label;
	private final boolean light;

	GlassStyle(String id, String label, boolean light) {
		this.id = id;
		this.label = label;
		this.light = light;
	}

	/** @return the id stored in theme.json */
	public String id() {
		return id;
	}

	/** @return the name shown in the interface */
	public String label() {
		return label;
	}

	/** @return true when this glass uses the light color variant */
	public boolean usesLightColors() {
		return light;
	}

	/** @return the glass style with this id, or null when it is unknown */
	public static GlassStyle fromId(String id) {
		if (id == null) {
			return null;
		}

		for (GlassStyle style : values()) {
			if (style.id.equalsIgnoreCase(id)) {
				return style;
			}
		}

		return null;
	}
}
