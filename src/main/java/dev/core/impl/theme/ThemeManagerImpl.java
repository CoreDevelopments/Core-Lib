package dev.core.impl.theme;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import com.google.gson.JsonObject;

import dev.core.api.theme.GlassStyle;
import dev.core.api.theme.Theme;
import dev.core.api.theme.ThemeManager;
import dev.core.impl.util.Io;

/**
 * Owns the active theme, the built-in presets, the glass finish and
 * {@code theme.json}.
 *
 * <p>Schema 3 adds the glass finish ({@code light}, {@code dark}, {@code gray}
 * or {@code white}). The default is Midnight, a deep blue slate glass theme.
 * Files written by the old dark UI (schema 1) and by the old Snow default
 * (schema 2) migrate to the new defaults and keep the scale values.
 */
public final class ThemeManagerImpl implements ThemeManager {
	private static final int SCHEMA = 3;
	private static final String DEFAULT_PRESET = "midnight";
	private static final float DEFAULT_RADIUS = 18.0F;

	private final List<Consumer<Theme>> listeners = new CopyOnWriteArrayList<>();
	private final Map<String, Preset> presets = new LinkedHashMap<>();
	private final Path file = Io.baseDir().resolve("theme.json");
	private String activePreset = DEFAULT_PRESET;
	private GlassStyle glass = GlassStyle.DARK;
	private int accentOverride;
	private boolean hasAccentOverride;
	private float cornerRadius = DEFAULT_RADIUS;
	private float uiScale = 1.0F;
	private float animationSpeed = 1.0F;
	private float fontScale = 1.0F;
	private Theme current;
	private ScheduledFuture<?> pendingSave;

	public ThemeManagerImpl() {
		// Midnight: deep blue slate glass with a clear blue accent. The default.
		presets.put("midnight", new Preset(
			new Theme("midnight", "Midnight", false, 0xFF4F8DFF, 0xFF0A0F1E, 0xFF111A2E, 0xFF182338, 0xFFF0F4FC, 0xFF93A1BD, 0xFF26334D, 0xFF4CD98A, 0xFFF5C451, 0xFFFF6070, 18.0F, 1.0F, 1.0F, 1.0F),
			new Theme("midnight", "Midnight", true, 0xFF2F6FE0, 0xFFDCE5F2, 0xFFEEF3FA, 0xFFF7FAFE, 0xFF16203A, 0xFF56627C, 0xFFFFFFFF, 0xFF219653, 0xFFB37D0B, 0xFFD64545, 18.0F, 1.0F, 1.0F, 1.0F)
		));
		// Slate: neutral grey glass, soft blue accent.
		presets.put("slate", new Preset(
			new Theme("slate", "Slate", false, 0xFF7DA2FF, 0xFF101216, 0xFF191C22, 0xFF22262F, 0xFFECEEF3, 0xFF9AA3B2, 0xFF303645, 0xFF66C98F, 0xFFE2B85C, 0xFFE86A6A, 12.0F, 1.0F, 1.0F, 1.0F),
			new Theme("slate", "Slate", true, 0xFF4E6FD8, 0xFFE6E9EF, 0xFFF7F8FA, 0xFFFFFFFF, 0xFF1B1F23, 0xFF5D6670, 0xFFFFFFFF, 0xFF2F8F55, 0xFF9A7415, 0xFFC44747, 12.0F, 1.0F, 1.0F, 1.0F)
		));
		// Snow: light lavender glass with a clear blue accent.
		presets.put("snow", new Preset(
			new Theme("snow", "Snow", false, 0xFF8FA6FF, 0xFF141426, 0xFF1E1F38, 0xFF272A47, 0xFFF4F3FF, 0xFFAEADD0, 0xFF3A3D63, 0xFF56D491, 0xFFF2C65C, 0xFFFF6E7E, 20.0F, 1.0F, 1.0F, 1.0F),
			new Theme("snow", "Snow", true, 0xFF2F8BFF, 0xFFB7A5EC, 0xFFEDE9FA, 0xFFF8F5FE, 0xFF1D1B2E, 0xFF5E5A7A, 0xFFFFFFFF, 0xFF2FAE62, 0xFFD39516, 0xFFE1485B, 20.0F, 1.0F, 1.0F, 1.0F)
		));
		// Neon: dark violet glass, magenta accent, tighter corners.
		presets.put("neon", new Preset(
			new Theme("neon", "Neon", false, 0xFFB45BFF, 0xFF0A0812, 0xFF161226, 0xFF1F1935, 0xFFF5EFFF, 0xFFA99CC4, 0xFF352C52, 0xFF39FF9E, 0xFFFFD166, 0xFFFF4D8D, 10.0F, 1.0F, 1.3F, 1.0F),
			new Theme("neon", "Neon", true, 0xFF8A2BE2, 0xFFEDE5FF, 0xFFFAF6FF, 0xFFFFFFFF, 0xFF211632, 0xFF6C5C85, 0xFFFFFFFF, 0xFF0F9E62, 0xFFA87900, 0xFFD02F6C, 10.0F, 1.0F, 1.3F, 1.0F)
		));
		// Ember: warm dark glass, orange accent.
		presets.put("ember", new Preset(
			new Theme("ember", "Ember", false, 0xFFFF8A3D, 0xFF140D0A, 0xFF201611, 0xFF2B1E17, 0xFFFFF3E8, 0xFFC0A596, 0xFF3B2A22, 0xFF7DCE7D, 0xFFF5B942, 0xFFFF6B4A, 16.0F, 1.0F, 1.0F, 1.0F),
			new Theme("ember", "Ember", true, 0xFFD95A0F, 0xFFF7E7DA, 0xFFFEF8F3, 0xFFFFFFFF, 0xFF2B1A12, 0xFF7A6255, 0xFFFFFFFF, 0xFF3A8A3A, 0xFFA86B00, 0xFFCC3B20, 16.0F, 1.0F, 1.0F, 1.0F)
		));
		// Ocean: deep teal glass, cyan accent.
		presets.put("ocean", new Preset(
			new Theme("ocean", "Ocean", false, 0xFF2EC4B6, 0xFF06141A, 0xFF0C1E26, 0xFF132A33, 0xFFEEF8F8, 0xFF8FAEB3, 0xFF1F3B45, 0xFF4CD98A, 0xFFF5C451, 0xFFFF6B7A, 16.0F, 1.0F, 1.0F, 1.0F),
			new Theme("ocean", "Ocean", true, 0xFF0E8C86, 0xFFD8ECEF, 0xFFECF7F8, 0xFFF6FCFC, 0xFF0F2A2E, 0xFF4F6E73, 0xFFFFFFFF, 0xFF1E8F5B, 0xFFA87A12, 0xFFCC4453, 16.0F, 1.0F, 1.0F, 1.0F)
		));
		// Forest: deep green glass, leaf accent.
		presets.put("forest", new Preset(
			new Theme("forest", "Forest", false, 0xFF4FBF7A, 0xFF08130D, 0xFF0F1F16, 0xFF162A1F, 0xFFF0F8F2, 0xFF94B09E, 0xFF233B2C, 0xFF58D68D, 0xFFE8C15A, 0xFFF06A6A, 16.0F, 1.0F, 1.0F, 1.0F),
			new Theme("forest", "Forest", true, 0xFF1F8F52, 0xFFDCEBDD, 0xFFEEF7EF, 0xFFF7FCF8, 0xFF12261A, 0xFF526B5C, 0xFFFFFFFF, 0xFF1F8F52, 0xFF9A7415, 0xFFC44747, 16.0F, 1.0F, 1.0F, 1.0F)
		));
		// Rose: soft pink glass, rose accent.
		presets.put("rose", new Preset(
			new Theme("rose", "Rose", false, 0xFFFF6FA5, 0xFF150A10, 0xFF21121B, 0xFF2C1824, 0xFFFBEEF4, 0xFFC2A3B4, 0xFF402534, 0xFF63D68F, 0xFFF2C15C, 0xFFFF6070, 18.0F, 1.0F, 1.0F, 1.0F),
			new Theme("rose", "Rose", true, 0xFFD63F7E, 0xFFF3DDE6, 0xFFFBEFF5, 0xFFFEF7FA, 0xFF2E1420, 0xFF7A5668, 0xFFFFFFFF, 0xFF2F9E62, 0xFFB37D0B, 0xFFD64545, 18.0F, 1.0F, 1.0F, 1.0F)
		));
		// Amber: warm golden glass, gold accent.
		presets.put("amber", new Preset(
			new Theme("amber", "Amber", false, 0xFFF0B429, 0xFF140F06, 0xFF20190C, 0xFF2C2211, 0xFFFDF6E7, 0xFFC4B28D, 0xFF40351D, 0xFF5FD68D, 0xFFF5C451, 0xFFFF6B5E, 16.0F, 1.0F, 1.0F, 1.0F),
			new Theme("amber", "Amber", true, 0xFFB7791F, 0xFFF0E6D2, 0xFFFAF3E5, 0xFFFEFAF2, 0xFF2B210F, 0xFF77664A, 0xFFFFFFFF, 0xFF2F8F55, 0xFF9A7415, 0xFFC44747, 16.0F, 1.0F, 1.0F, 1.0F)
		));
		// Ice: cool icy blue glass.
		presets.put("ice", new Preset(
			new Theme("ice", "Ice", false, 0xFF6FD6FF, 0xFF081018, 0xFF0F1B26, 0xFF162534, 0xFFF0F7FD, 0xFF93AAC0, 0xFF24394D, 0xFF56D9A5, 0xFFF2CE6B, 0xFFFF7080, 18.0F, 1.0F, 1.0F, 1.0F),
			new Theme("ice", "Ice", true, 0xFF1E8FD6, 0xFFD9E9F5, 0xFFECF5FB, 0xFFF6FBFE, 0xFF0F2233, 0xFF516B80, 0xFFFFFFFF, 0xFF1F9A6B, 0xFFA87A12, 0xFFCC4655, 18.0F, 1.0F, 1.0F, 1.0F)
		));
		// Graphite: neutral monochrome glass, silver accent.
		presets.put("graphite", new Preset(
			new Theme("graphite", "Graphite", false, 0xFF9AA6B8, 0xFF0C0D10, 0xFF15171B, 0xFF1D2026, 0xFFF2F3F5, 0xFF9AA0AA, 0xFF2D323B, 0xFF62D18D, 0xFFE6BE5A, 0xFFF06670, 14.0F, 1.0F, 1.0F, 1.0F),
			new Theme("graphite", "Graphite", true, 0xFF4A5568, 0xFFE3E5E8, 0xFFF3F4F6, 0xFFFAFAFB, 0xFF16181C, 0xFF5D6470, 0xFFFFFFFF, 0xFF2F8F55, 0xFF9A7415, 0xFFC44747, 14.0F, 1.0F, 1.0F, 1.0F)
		));

		load();
		rebuild();
	}

	private void load() {
		JsonObject json = Io.readObject(file);

		if (json == null) {
			return;
		}

		int schema = json.has("schema") ? json.get("schema").getAsInt() : 0;

		// Schema 1 was the old dark GuiGraphics UI. Its palette does not fit the
		// glass look, so keep only the scale preferences and start from Midnight.
		if (schema < 2) {
			uiScale = json.has("ui_scale") ? json.get("ui_scale").getAsFloat() : 1.0F;
			fontScale = json.has("font_scale") ? json.get("font_scale").getAsFloat() : 1.0F;
			return;
		}

		activePreset = json.has("preset") ? json.get("preset").getAsString() : DEFAULT_PRESET;

		if (!presets.containsKey(activePreset)) {
			activePreset = DEFAULT_PRESET;
		}

		GlassStyle storedGlass = GlassStyle.fromId(json.has("glass") ? json.get("glass").getAsString() : null);
		boolean oldLight = !json.has("light") || json.get("light").getAsBoolean();

		if (storedGlass != null) {
			glass = storedGlass;
		} else {
			glass = oldLight ? GlassStyle.LIGHT : GlassStyle.DARK;
		}

		cornerRadius = json.has("radius") ? json.get("radius").getAsFloat() : DEFAULT_RADIUS;
		uiScale = json.has("ui_scale") ? json.get("ui_scale").getAsFloat() : 1.0F;
		animationSpeed = json.has("animation_speed") ? json.get("animation_speed").getAsFloat() : 1.0F;
		fontScale = json.has("font_scale") ? json.get("font_scale").getAsFloat() : 1.0F;

		if (json.has("accent") && json.has("accent_override") && json.get("accent_override").getAsBoolean()) {
			accentOverride = json.get("accent").getAsInt();
			hasAccentOverride = true;
		}

		// Schema 2 files written with the old Snow default move to the new
		// Midnight default. A theme the player picked on purpose stays, and a
		// custom corner radius is kept (only the old Snow default of 20 moves).
		if (schema < SCHEMA && storedGlass == null && "snow".equals(activePreset) && !hasAccentOverride && oldLight) {
			activePreset = DEFAULT_PRESET;
			glass = GlassStyle.DARK;

			if (Math.abs(cornerRadius - 20.0F) < 0.01F) {
				cornerRadius = DEFAULT_RADIUS;
			}
		}
	}

	private boolean lightVariant() {
		return glass.usesLightColors();
	}

	private void rebuild() {
		Preset preset = presets.getOrDefault(activePreset, presets.get(DEFAULT_PRESET));
		Theme base = preset.variant(lightVariant());
		int accent = hasAccentOverride ? accentOverride : base.accent();
		Theme next = new Theme(
			base.id(),
			base.name(),
			base.light(),
			accent,
			base.background(),
			base.panel(),
			base.panelAlt(),
			base.text(),
			base.textDim(),
			base.border(),
			base.success(),
			base.warning(),
			base.error(),
			Math.max(0.0F, Math.min(24.0F, cornerRadius)),
			Math.max(0.75F, Math.min(1.25F, uiScale)),
			Math.max(0.25F, Math.min(2.5F, animationSpeed)),
			Math.max(0.75F, Math.min(1.25F, fontScale))
		);
		Theme previous = current;
		current = next;

		if (previous != null) {
			for (Consumer<Theme> listener : listeners) {
				listener.accept(next);
			}
		}
	}

	private void saveLater() {
		if (pendingSave != null) {
			pendingSave.cancel(false);
		}

		pendingSave = Io.executor().schedule(this::save, 250L, TimeUnit.MILLISECONDS);
	}

	@Override
	public Theme current() {
		return current;
	}

	@Override
	public List<Theme> presets() {
		List<Theme> list = new ArrayList<>();

		for (Preset preset : presets.values()) {
			list.add(preset.variant(lightVariant()));
		}

		return list;
	}

	@Override
	public GlassStyle glass() {
		return glass;
	}

	@Override
	public void setGlassStyle(GlassStyle style) {
		if (style == null || style == glass) {
			return;
		}

		glass = style;
		rebuild();
		saveLater();
	}

	@Override
	public boolean applyPreset(String id) {
		Preset preset = presets.get(id);

		if (preset == null) {
			return false;
		}

		activePreset = id;
		hasAccentOverride = false;
		Theme base = preset.variant(lightVariant());
		cornerRadius = Math.max(0.0F, base.cornerRadius());
		animationSpeed = Math.max(0.25F, Math.min(2.5F, base.animationSpeed()));
		rebuild();
		saveLater();
		return true;
	}

	@Override
	public void setAccent(int argb) {
		accentOverride = argb;
		hasAccentOverride = true;
		rebuild();
		saveLater();
	}

	@Override
	public void clearAccentOverride() {
		if (!hasAccentOverride) {
			return;
		}

		hasAccentOverride = false;
		accentOverride = 0;
		rebuild();
		saveLater();
	}

	@Override
	public void setLight(boolean isLight) {
		GlassStyle next = isLight ? GlassStyle.LIGHT : GlassStyle.DARK;

		if (glass == next) {
			return;
		}

		glass = next;
		rebuild();
		saveLater();
	}

	@Override
	public void setCornerRadius(float radius) {
		cornerRadius = Math.max(0.0F, Math.min(24.0F, radius));
		rebuild();
		saveLater();
	}

	@Override
	public void setUiScale(float scale) {
		uiScale = Math.max(0.75F, Math.min(1.25F, scale));
		rebuild();
		saveLater();
	}

	@Override
	public void setAnimationSpeed(float speed) {
		animationSpeed = Math.max(0.25F, Math.min(2.5F, speed));
		rebuild();
		saveLater();
	}

	@Override
	public void setFontScale(float scale) {
		fontScale = Math.max(0.75F, Math.min(1.25F, scale));
		rebuild();
		saveLater();
	}

	@Override
	public void save() {
		JsonObject json = new JsonObject();
		json.addProperty("schema", SCHEMA);
		json.addProperty("preset", activePreset);
		json.addProperty("glass", glass.id());
		json.addProperty("light", current.light());
		json.addProperty("radius", cornerRadius);
		json.addProperty("ui_scale", uiScale);
		json.addProperty("animation_speed", animationSpeed);
		json.addProperty("font_scale", fontScale);
		json.addProperty("accent", current.accent());
		json.addProperty("accent_override", hasAccentOverride);
		Io.writeAsync(file, json);
	}

	@Override
	public void addListener(Consumer<Theme> listener) {
		listeners.add(listener);
	}

	@Override
	public void removeListener(Consumer<Theme> listener) {
		listeners.remove(listener);
	}

	private record Preset(Theme dark, Theme light) {
		private Theme variant(boolean useLight) {
			return useLight ? light : dark;
		}
	}
}
