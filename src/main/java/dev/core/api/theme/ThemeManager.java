package dev.core.api.theme;

import java.util.List;
import java.util.function.Consumer;

/**
 * Owns the active theme, the built-in presets and the glass finish.
 *
 * <p>Every change persists to {@code config/corelib/theme.json} and re-renders
 * all Core Lib screens immediately.
 */
public interface ThemeManager {
	/** @return the active theme */
	Theme current();

	/** @return every built-in preset, in menu order */
	List<Theme> presets();

	/** @return the active glass finish (Light, Dark, Gray or White) */
	GlassStyle glass();

	/**
	 * Sets the glass finish (Light, Dark, Gray or White) and saves. Light and
	 * White use the light color variant of the active preset; Dark and Gray use
	 * the dark variant.
	 *
	 * @param style the glass finish
	 */
	void setGlassStyle(GlassStyle style);

	/**
	 * Applies a preset, including its corner radius and animation speed, and
	 * keeps the current UI scale and font scale.
	 *
	 * @param id the preset id
	 * @return true when it was found
	 */
	boolean applyPreset(String id);

	/** Sets the accent color (ARGB) on the active theme and saves. */
	void setAccent(int argb);

	/** Removes a custom accent color so the active preset and glass variant accent applies again, and saves. */
	void clearAccentOverride();

	/** Switches between the dark and light variant of the active theme. */
	void setLight(boolean light);

	/** Sets the corner radius in GUI pixels (0 to 24). */
	void setCornerRadius(float radius);

	/** Sets the UI scale (0.75 to 1.25). */
	void setUiScale(float scale);

	/** Sets the animation speed (0.25 to 2.5). */
	void setAnimationSpeed(float speed);

	/** Sets the font scale (0.75 to 1.25). */
	void setFontScale(float scale);

	/** Saves now. */
	void save();

	/** Adds a listener that runs after a theme change. */
	void addListener(Consumer<Theme> listener);

	/** Removes a listener. */
	void removeListener(Consumer<Theme> listener);
}
